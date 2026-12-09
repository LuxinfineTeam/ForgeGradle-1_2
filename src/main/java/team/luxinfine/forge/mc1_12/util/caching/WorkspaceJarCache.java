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
package team.luxinfine.forge.mc1_12.util.caching;

import com.google.common.hash.Hasher;
import com.google.common.hash.Hashing;
import com.google.gson.Gson;
import net.md_5.specialsource.JarRemapper;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.gradle.api.Task;
import org.gradle.api.file.FileCollection;
import org.objectweb.asm.ClassReader;
import team.luxinfine.forge.mc1_12.tasks.fernflower.FernFlowerInvoker;

/** Shares expensive Forge setup products without sharing mutable files in a mod workspace. */
public final class WorkspaceJarCache
{
    // Bump only the affected schema when ForgeGradle changes outputs for the same inputs.
    private static final String BASE_SCHEMA = "forge-1.12.2-layered-base-v2";
    private static final String DECOMPILE_SCHEMA = "forge-1.12.2-workspace-v2";
    private static final String OVERLAY_SCHEMA = "forge-1.12.2-access-transformers-v1";

    private final File cacheRoot;
    private final FileCollection workspaceInputs;
    private final FileCollection accessTransformers;

    public WorkspaceJarCache(File cacheRoot, FileCollection workspaceInputs, FileCollection accessTransformers)
    {
        this.cacheRoot = cacheRoot;
        this.workspaceInputs = workspaceInputs;
        this.accessTransformers = accessTransformers;
    }

    @FunctionalInterface
    public interface Work
    {
        void run() throws IOException;
    }

    public void run(Task task, File input, File resources, Iterable<File> classpath,
                    File output, Work work) throws IOException
    {
        if (task.getProject().getGradle().getStartParameter().isRerunTasks())
        {
            work.run();
            return;
        }

        Path cached;
        try
        {
            cached = cacheRoot.toPath().resolve(task.getName())
                    .resolve(fingerprint(task.getName(), input, resources, classpath) + ".jar");
        }
        catch (IOException | java.net.URISyntaxException e)
        {
            task.getLogger().warn("ForgeGradle workspace cache unavailable: {}", e.getMessage());
            work.run();
            return;
        }

        try
        {
            if (validJar(cached))
            {
                copyAtomically(cached, output.toPath());
                task.getLogger().lifecycle("ForgeGradle workspace cache hit: {} ({})", task.getName(), cached.getFileName());
                return;
            }
        }
        catch (IOException e)
        {
            task.getLogger().warn("Could not restore ForgeGradle workspace cache: {}", e.getMessage());
        }

        task.getLogger().lifecycle("ForgeGradle workspace cache miss: {} ({})", task.getName(), cached.getFileName());
        work.run();
        try
        {
            if (validJar(output.toPath())) copyAtomically(output.toPath(), cached);
        }
        catch (IOException e)
        {
            task.getLogger().warn("Could not save ForgeGradle workspace cache: {}", e.getMessage());
        }
    }

    String baseFingerprint(Iterable<File> gameFiles, Iterable<File> classpath)
            throws IOException, java.net.URISyntaxException
    {
        Hasher key = Hashing.sha256().newHasher();
        addString(key, BASE_SCHEMA);
        addString(key, System.getProperty("os.name"));
        addString(key, System.getProperty("os.arch"));
        addFiles(key, gameFiles);
        addFiles(key, workspaceInputs);
        File invoker = codeLocation(FernFlowerInvoker.class);
        addClasspath(key, classpath, invoker);
        addClasspath(key, Arrays.asList(codeLocation(JarRemapper.class), codeLocation(ClassReader.class),
                codeLocation(Gson.class)), invoker);
        return key.hash().toString();
    }

    static String overlayFingerprint(Iterable<File> accessTransformers) throws IOException
    {
        Hasher key = Hashing.sha256().newHasher();
        addString(key, OVERLAY_SCHEMA);
        boolean any = false;
        for (File file : accessTransformers)
        {
            any = true;
            key.putBytes(com.google.common.io.Files.asByteSource(file).hash(Hashing.sha256()).asBytes());
        }
        // Keep rule-file order: in particular, +f/-f can be order-dependent.
        return any ? key.hash().toString() : null;
    }

    String fingerprint(String stage, File input, File resources, Iterable<File> classpath)
            throws IOException, java.net.URISyntaxException
    {
        Hasher key = Hashing.sha256().newHasher();
        addString(key, DECOMPILE_SCHEMA);
        addString(key, stage);
        addString(key, System.getProperty("os.name"));
        addString(key, System.getProperty("os.arch"));
        addJar(key, input);
        key.putBoolean(resources != null);
        if (resources != null) addJar(key, resources);
        addFiles(key, workspaceInputs);
        for (File at : accessTransformers)
        {
            key.putBoolean(true);
            // The project or dependency holding a transformer isn't part of its identity.
            key.putBytes(com.google.common.io.Files.asByteSource(at).hash(Hashing.sha256()).asBytes());
        }
        key.putBoolean(false);
        addClasspath(key, classpath, codeLocation(FernFlowerInvoker.class));
        return key.hash().toString();
    }

    private static File codeLocation(Class<?> type) throws java.net.URISyntaxException
    {
        return new File(type.getProtectionDomain().getCodeSource().getLocation().toURI());
    }

    // The forked classpath includes ForgeGradle itself for FernFlowerInvoker.
    // Keep it on the runtime classpath, but never fingerprint its name or contents.
    static void addClasspath(Hasher key, Iterable<File> files, File ownCode) throws IOException
    {
        File own = ownCode.getCanonicalFile();
        for (File file : files)
        {
            if (own.equals(file.getCanonicalFile()) || Files.isSameFile(own.toPath(), file.toPath())) continue;
            key.putBoolean(true);
            addFile(key, file);
        }
        key.putBoolean(false);
    }

    private static void addFiles(Hasher key, Iterable<File> files) throws IOException
    {
        for (File file : files)
        {
            key.putBoolean(true);
            addFile(key, file);
        }
        key.putBoolean(false);
    }

    private static void addFile(Hasher key, File file) throws IOException
    {
        addString(key, file.getName());
        key.putBoolean(file.isDirectory());
        if (file.isDirectory())
        {
            Path root = file.toPath();
            try (java.util.stream.Stream<Path> paths = Files.walk(root))
            {
                for (Path child : (Iterable<Path>) paths.filter(Files::isRegularFile).sorted()::iterator)
                {
                    key.putBoolean(true);
                    addString(key, root.relativize(child).toString());
                    key.putBytes(com.google.common.io.Files.asByteSource(child.toFile()).hash(Hashing.sha256()).asBytes());
                }
            }
            key.putBoolean(false);
        }
        else key.putBytes(com.google.common.io.Files.asByteSource(file).hash(Hashing.sha256()).asBytes());
    }

    // Repacking the same classes/sources changes zip timestamps, but not the input to
    // either decompiler or compiler. Ignore metadata, preserve order between duplicate names.
    private static void addJar(Hasher key, File file) throws IOException
    {
        try (ZipFile zip = new ZipFile(file))
        {
            List<? extends ZipEntry> entries = Collections.list(zip.entries());
            entries.sort(Comparator.comparing(ZipEntry::getName));
            byte[] buffer = new byte[32768];
            for (ZipEntry entry : entries)
            {
                if (entry.isDirectory()) continue;
                key.putBoolean(true);
                addString(key, entry.getName());
                Hasher content = Hashing.sha256().newHasher();
                try (InputStream stream = zip.getInputStream(entry))
                {
                    int count;
                    while ((count = stream.read(buffer)) != -1) content.putBytes(buffer, 0, count);
                }
                key.putBytes(content.hash().asBytes());
            }
        }
        key.putBoolean(false);
    }

    private static void addString(Hasher key, String value)
    {
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        key.putInt(bytes.length).putBytes(bytes);
    }

    static boolean validJar(Path jar)
    {
        if (!Files.isRegularFile(jar)) return false;
        try (ZipFile zip = new ZipFile(jar.toFile()))
        {
            byte[] buffer = new byte[32768];
            for (ZipEntry entry : Collections.list(zip.entries()))
            {
                if (entry.isDirectory()) continue;
                CRC32 crc = new CRC32();
                try (InputStream stream = zip.getInputStream(entry))
                {
                    int count;
                    while ((count = stream.read(buffer)) != -1) crc.update(buffer, 0, count);
                }
                if (crc.getValue() != entry.getCrc()) return false;
            }
            return zip.size() > 0;
        }
        catch (IOException e)
        {
            return false;
        }
    }

    public static void copyAtomically(Path source, Path target) throws IOException
    {
        Files.createDirectories(target.getParent());
        Path temporary = Files.createTempFile(target.getParent(), ".fg-", ".tmp");
        try
        {
            Files.copy(source, temporary, StandardCopyOption.REPLACE_EXISTING);
            moveIntoPlace(temporary, target);
        }
        finally
        {
            Files.deleteIfExists(temporary);
        }
    }
    /** A project-local alias for an immutable Maven artifact, needed by the first setup graph. */
    public static void linkOrCopyAtomically(Path source, Path target) throws IOException
    {
        if (Files.exists(target) && Files.isSameFile(source, target)) return;
        Files.createDirectories(target.getParent());
        Path temporary = Files.createTempFile(target.getParent(), ".fg-link-", ".tmp");
        try
        {
            Files.delete(temporary);
            try
            {
                Files.createLink(temporary, source);
            }
            catch (IOException | UnsupportedOperationException unsupported)
            {
                // A custom Maven local repository can be on another filesystem.
                copyAtomically(source, target);
                return;
            }
            moveIntoPlace(temporary, target);
        }
        finally
        {
            Files.deleteIfExists(temporary);
        }
    }

    static void moveIntoPlace(Path temporary, Path target) throws IOException
    {
        try
        {
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        }
        catch (java.nio.file.AtomicMoveNotSupportedException ignored)
        {
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

}
