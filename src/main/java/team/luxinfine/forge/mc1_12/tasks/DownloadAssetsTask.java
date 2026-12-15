/*
 * A Gradle plugin for the creation of Minecraft mods and MinecraftForge plugins.
 * Copyright (C) 2013-2019 Minecraft Forge
 * Copyright (C) 2020-2023 anatawa12 and other contributors
 *
 * This library is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public
 * License as published by the Free Software Foundation; either
 * version 2.1 of the License, or (at your option) any later version.
 *
 * This library is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public
 * License along with this library; if not, write to the Free Software
 * Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301
 * USA
 */
package team.luxinfine.forge.mc1_12.tasks;

import net.minecraftforge.gradle.AtomicCacheFile;

import groovy.lang.Closure;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Map.Entry;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import team.luxinfine.forge.mc1_12.common.Constants;
import team.luxinfine.forge.mc1_12.util.delayed.DelayedFile;
import team.luxinfine.forge.mc1_12.util.json.JsonFactory;
import team.luxinfine.forge.mc1_12.util.json.version.AssetIndex;
import team.luxinfine.forge.mc1_12.util.json.version.AssetIndex.AssetEntry;

import org.gradle.api.DefaultTask;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.google.common.io.Files;

@DisableCachingByDefault(because = "Downloads external assets dynamically")
public class DownloadAssetsTask extends DefaultTask
{
    DelayedFile           assetsDir;

    Closure<File>         assetIndex;

    private File          virtualRoot  = null;
    private final File    minecraftDir = new File(Constants.getMinecraftDirectory(), "assets/objects");

    private static final int MAX_TRIES = 5;

    @TaskAction
    public void doTask() throws IOException, InterruptedException
    {
        File outDir = new File(getAssetsDir(), "objects");
        if (!outDir.exists() || !outDir.isDirectory())
        {
            outDir.mkdirs();
        }

        File indexFile = getAssetsIndex();
        AssetIndex index = JsonFactory.loadAssetsIndex(indexFile);

        // check virtual
        if (index.virtual)
        {
            virtualRoot = new File(getAssetsDir(), "virtual/" + Files.getNameWithoutExtension(indexFile.getName()));
            virtualRoot.mkdirs();
        }

        ThreadPoolExecutor executor = (ThreadPoolExecutor) Executors.newFixedThreadPool(
                Math.min(8, Runtime.getRuntime().availableProcessors() * 2));
        List<Future<Boolean>> jobs = new ArrayList<>();
        try
        {
            for (Entry<String, AssetEntry> e : index.objects.entrySet())
            {
                Asset asset = new Asset(e.getKey(), e.getValue().hash, e.getValue().size);
                jobs.add(executor.submit(new GetAssetTask(asset, outDir, minecraftDir, virtualRoot)));
            }
            executor.shutdown();

            while (!executor.awaitTermination(1, TimeUnit.SECONDS))
            {
                getLogger().lifecycle("Current status: {}/{}", executor.getCompletedTaskCount(), jobs.size());
            }
            int failures = 0;
            for (Future<Boolean> job : jobs)
            {
                if (!job.get()) failures++;
            }
            if (failures != 0) throw new IOException("Failed to download " + failures + " Minecraft assets");
        }
        catch (ExecutionException e)
        {
            throw new IOException("Could not download Minecraft assets", e.getCause());
        }
        finally
        {
            // Do not allow workers to keep writing after the task releases the cache.
            if (!executor.isTerminated())
            {
                executor.shutdownNow();
                boolean interrupted = Thread.interrupted();
                while (!executor.isTerminated())
                {
                    try
                    {
                        executor.awaitTermination(1, TimeUnit.SECONDS);
                    }
                    catch (InterruptedException e)
                    {
                        interrupted = true;
                    }
                }
                if (interrupted) Thread.currentThread().interrupt();
            }
        }
    }

    @OutputDirectory
    public File getAssetsDir()
    {
        return assetsDir.call();
    }

    public void setAssetsDir(DelayedFile assetsDir)
    {
        this.assetsDir = assetsDir;
    }

    @InputFile
    @PathSensitive(PathSensitivity.NONE)
    public File getAssetsIndex()
    {
        return assetIndex.call();
    }

    public void setAssetsIndex(Closure<File> index)
    {
        this.assetIndex = index;
    }

    private static class Asset
    {
        public final String name;
        public final String path;
        public final String hash;
        public final long   size;

        Asset(String name, String hash, long size)
        {
            this.name = name;
            this.path = hash.substring(0, 2) + "/" + hash;
            this.hash = hash.toLowerCase();
            this.size = size;
        }
    }
    private static boolean checkFileCorrupt(File file, long size, String expectedHash)
    {
        if (!file.exists())
            return true;

        if (file.length() != size)
            return true;

        if (!expectedHash.equalsIgnoreCase(Constants.hash(file, "SHA1")))
            return true;

        return false;
    }

    private static InputStream openAsset(Asset asset) throws IOException
    {
        java.net.URLConnection connection = new URL(Constants.URL_ASSETS + "/" + asset.path).openConnection();
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(30000);
        return connection.getInputStream();
    }

    private static class GetAssetTask implements Callable<Boolean>
    {
        private static final Logger LOGGER = LoggerFactory.getLogger(GetAssetTask.class);
        private final Asset asset;
        private final File assetDir, minecraftDir, virtualRoot;

        private GetAssetTask(Asset asset, File assetDir, File minecraftDir, File virtualRoot)
        {
            this.asset = asset;
            this.assetDir = assetDir;
            this.minecraftDir = minecraftDir;
            this.virtualRoot = virtualRoot;
        }

        @Override
        public Boolean call()
        {
            for (int tryNum = 1; tryNum <= MAX_TRIES && !Thread.currentThread().isInterrupted(); tryNum++)
            {
                try
                {
                    File file = new File(assetDir, asset.path);

                    if (checkFileCorrupt(file, asset.size, asset.hash))
                    {
                        File local = new File(minecraftDir, asset.path);
                        try (InputStream input = checkFileCorrupt(local, asset.size, asset.hash)
                                ? openAsset(asset) : java.nio.file.Files.newInputStream(local.toPath()))
                        {
                            AtomicCacheFile.copySha1(file, input, asset.size, asset.hash);
                        }
                    }

                    if (virtualRoot != null)
                    {
                        File virtual = new File(virtualRoot, asset.name);

                        if (checkFileCorrupt(virtual, asset.size, asset.hash))
                        {
                            try (InputStream input = java.nio.file.Files.newInputStream(file.toPath()))
                            {
                                AtomicCacheFile.copy(virtual, input);
                            }
                        }
                    }

                    return true; // Retry failures only, not already verified assets.
                }
                catch (Exception e)
                {
                    LOGGER.error("Error downloading asset (try {}) : {}", tryNum, asset.name);
                    e.printStackTrace();
                }
            }

            return false;
        }
    }
}
