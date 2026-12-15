package net.minecraftforge.gradle.tasks;

import net.minecraftforge.gradle.AtomicCacheFile;

import groovy.lang.Closure;
import net.minecraftforge.gradle.common.Constants;
import net.minecraftforge.gradle.delayed.DelayedFile;
import net.minecraftforge.gradle.delayed.DelayedString;
import net.minecraftforge.gradle.json.version.AssetIndex;
import net.minecraftforge.gradle.json.version.AssetIndex.AssetEntry;
import org.gradle.api.DefaultTask;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;
import org.xml.sax.SAXException;

import javax.xml.parsers.ParserConfigurationException;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map.Entry;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

@DisableCachingByDefault(because = "Downloads assets from remote server")
public class DownloadAssetsTask extends DefaultTask {
    DelayedFile assetsDir;

    Supplier<AssetIndex> index;

    @Input
    DelayedString indexName;

    private boolean errored = false;
    private File virtualRoot = null;
    private final List<Asset> assetsToDownload = new ArrayList<>();
    private final File minecraftDir = new File(Constants.getMinecraftDirectory(), "assets/objects");

    private static final int MAX_THREADS = Math.min(Runtime.getRuntime().availableProcessors(), 8);
    private static final int MAX_TRIES = 5;

    @TaskAction
    public void doTask() throws ParserConfigurationException, SAXException, IOException, InterruptedException {
        File out = new File(getAssetsDir(), "objects");
        out.mkdirs();

        AssetIndex index = getIndex();

        // check virtual
        if (index.virtual) {
            virtualRoot = new File(getAssetsDir(), "virtual/" + getIndexName());
            virtualRoot.mkdirs();
        }

        for (Entry<String, AssetEntry> e : index.objects.entrySet()) {
            Asset asset = new Asset(e.getKey(), e.getValue().hash, e.getValue().size);
            File file_hashed = new File(out, asset.path);
            File file_virtual = new File(virtualRoot, asset.name);

            if (!file_hashed.isFile() || file_hashed.length() != asset.size
                    || index.virtual && !matches(file_virtual, asset)) {
                assetsToDownload.add(asset);
            }
        }

        getLogger().debug("Finished parsing JSON");
        int total = assetsToDownload.size();
        getLogger().debug("Files Missing: " + total + "/" + index.objects.size());

        if (total == 0) {
            getLogger().lifecycle("All assets are up to date");
            return;
        }

        AtomicInteger completed = new AtomicInteger(0);
        AtomicInteger errors = new AtomicInteger(0);

        try (ExecutorService executor = Executors.newFixedThreadPool(MAX_THREADS)) {
            List<Future<?>> futures = new ArrayList<>();

            for (Asset asset : assetsToDownload) {
                futures.add(executor.submit(() -> {
                    try {
                        downloadAsset(asset);
                        int done = completed.incrementAndGet();
                        if (done % 10 == 0 || done == total) {
                            getLogger().lifecycle("Progress: " + done + "/" + total + " (" + (done * 100 / total) + "%)");
                        }
                    } catch (Exception e) {
                        errors.incrementAndGet();
                        getLogger().error("Failed to download asset: " + asset.name, e);
                    }
                }));
            }

            // Ожидание завершения всех задач
            for (Future<?> future : futures) {
                try {
                    future.get();
                } catch (ExecutionException e) {
                    getLogger().error("Error during asset download", e.getCause());
                }
            }
        }

        if (errors.get() > 0) {
            getLogger().error("Failed to download " + errors.get() + " assets!");
            this.setDidWork(false);
            errored = true;
        } else {
            getLogger().lifecycle("Successfully downloaded all " + total + " assets");
        }
    }

    private static boolean matches(File file, Asset asset) {
        return file.isFile() && file.length() == asset.size
                && asset.hash.equalsIgnoreCase(Constants.hash(file, "SHA"));
    }

    private void downloadAsset(Asset asset) throws Exception {
        Exception lastException = null;
        for (int attempt = 1; attempt <= MAX_TRIES && !Thread.currentThread().isInterrupted(); attempt++) {
            try {
                File file = new File(getAssetsDir(), "objects/" + asset.path);
                if (!matches(file, asset)) {
                    File local = new File(minecraftDir, asset.path);
                    try (InputStream input = matches(local, asset)
                            ? Files.newInputStream(local.toPath()) : openAsset(asset)) {
                        AtomicCacheFile.copySha1(file, input, asset.size, asset.hash);
                    }
                }
                if (virtualRoot != null) {
                    File virtual = new File(virtualRoot, asset.name);
                    if (!matches(virtual, asset)) {
                        try (InputStream input = Files.newInputStream(file.toPath())) {
                            AtomicCacheFile.copy(virtual, input);
                        }
                    }
                }
                return;
            } catch (Exception e) {
                lastException = e;
                if (attempt < MAX_TRIES) {
                    getLogger().warn("Download attempt " + attempt + " failed for " + asset.name + ": " + e.getMessage());
                }
            }
        }
        throw new IOException("Failed to download asset " + asset.name, lastException);
    }

    private static InputStream openAsset(Asset asset) throws IOException {
        java.net.URLConnection connection = new URL(Constants.ASSETS_URL + "/" + asset.path).openConnection();
        connection.setConnectTimeout(15000);
        connection.setReadTimeout(30000);
        return connection.getInputStream();
    }

    @OutputDirectory
    public File getAssetsDir() {
        return assetsDir.call();
    }

    public void setAssetsDir(DelayedFile assetsDir) {
        this.assetsDir = assetsDir;
    }

    @Input
    public AssetIndex getIndex() {
        return index.get();
    }

    /**
     * @deprecated use {@link #setIndex(Supplier)} variant
     */
    @Deprecated
    public void setIndex(@Deprecated Closure<AssetIndex> index) {
        this.index = index::call;
    }

    public void setIndex(Supplier<AssetIndex> index) {
        this.index = index;
    }

    public String getIndexName() {
        return indexName.call();
    }

    public void setIndexName(DelayedString indexName) {
        this.indexName = indexName;
    }

    private static class Asset {
        public final String name;
        public final String path;
        public final String hash;
        public final long size;

        Asset(String name, String hash, long size) {
            this.name = name;
            this.path = hash.substring(0, 2) + "/" + hash;
            this.hash = hash.toLowerCase();
            this.size = size;
        }
    }
}
