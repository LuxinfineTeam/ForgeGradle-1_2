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

import java.io.File;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** The final Minecraft development library. The intermediate decompiler cache is not a Maven library. */
public final class MavenForgeWorkspace
{
    public static final String GROUP = "net.minecraftforge.generated";
    public static final String MODULE = "forgeSrc";
    public static final String VERSION_PATTERN = "1[.]12[.]2-.+-fg[0-9a-f]{64}(-at[0-9a-f]{64})?";

    private final Path repository;
    private final String forgeVersion;
    private final WorkspaceJarCache fingerprints;

    public MavenForgeWorkspace(File repository, String forgeVersion, WorkspaceJarCache fingerprints)
    {
        this.repository = repository.toPath();
        this.forgeVersion = forgeVersion;
        this.fingerprints = fingerprints;
    }

    public Entry base(Iterable<File> gameFiles, Iterable<File> classpath, File javaHome)
            throws IOException, URISyntaxException
    {
        return new Entry(repository, forgeVersion + "-fg" + fingerprints.baseFingerprint(gameFiles, classpath, javaHome));
    }

    public Entry overlay(Entry base, Iterable<File> accessTransformers) throws IOException
    {
        String hash = WorkspaceJarCache.overlayFingerprint(accessTransformers);
        return hash == null ? base : new Entry(repository, base.version + "-at" + hash);
    }

    public static final class Entry
    {
        public final String version;
        public final Path classes;
        public final Path sources;
        final Path pom;

        Entry(Path repository, String version)
        {
            this.version = version;
            Path dir = repository.resolve(GROUP.replace('.', '/')).resolve(MODULE).resolve(version);
            String base = MODULE + "-" + version;
            classes = dir.resolve(base + ".jar");
            sources = dir.resolve(base + "-sources.jar");
            pom = dir.resolve(base + ".pom");
        }

        public boolean isPresent()
        {
            return Files.isRegularFile(pom) && Files.isRegularFile(classes) && Files.isRegularFile(sources);
        }

        public boolean isComplete()
        {
            return isPresent() && WorkspaceJarCache.validJar(classes) && WorkspaceJarCache.validJar(sources);
        }

        public void publish(Path binary, Path sourceArchive) throws IOException
        {
            if (!WorkspaceJarCache.validJar(binary) || !WorkspaceJarCache.validJar(sourceArchive))
            {
                throw new IOException("Invalid Forge binary or source archive");
            }
            WorkspaceJarCache.copyAtomically(binary, classes);
            WorkspaceJarCache.copyAtomically(sourceArchive, sources);
            // The POM is the completion marker. Publish it only after both archives exist.
            Path temporary = Files.createTempFile(pom.getParent(), ".fg-", ".pom.tmp");
            try
            {
                String metadata = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                        + "<project xmlns=\"http://maven.apache.org/POM/4.0.0\">\n"
                        + "  <modelVersion>4.0.0</modelVersion>\n"
                        + "  <groupId>" + GROUP + "</groupId>\n"
                        + "  <artifactId>" + MODULE + "</artifactId>\n"
                        + "  <version>" + version + "</version>\n"
                        + "  <packaging>jar</packaging>\n"
                        + "</project>\n";
                Files.write(temporary, metadata.getBytes(StandardCharsets.UTF_8));
                WorkspaceJarCache.moveIntoPlace(temporary, pom);
            }
            finally
            {
                Files.deleteIfExists(temporary);
            }
        }
    }
}
