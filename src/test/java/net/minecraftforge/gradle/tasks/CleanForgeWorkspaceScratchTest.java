package net.minecraftforge.gradle.tasks;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeNoException;

public class CleanForgeWorkspaceScratchTest {
    private static final String ZIP_CACHE_ENTRY = "zip_0123456789abcdef0123456789abcdef";

    @Rule
    public TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void removesOnlyArchiveExpansionsAndPrunesEmptyExpandedDirectory() throws IOException {
        Path tmp = temporary.getRoot().toPath();
        Path expanded = tmp.resolve(".cache/expanded");
        Path archive = Files.createDirectories(expanded.resolve(ZIP_CACHE_ENTRY).resolve("nested"));
        Files.createFile(archive.resolve("class.bin"));
        Path unrelated = Files.createFile(expanded.resolve("other-cache-entry"));
        Path sibling = Files.createFile(tmp.resolve(".cache/not-expanded"));

        CleanForgeWorkspaceScratch.clean(tmp);

        assertFalse(Files.exists(expanded.resolve(ZIP_CACHE_ENTRY)));
        assertTrue(Files.exists(unrelated));
        assertTrue(Files.exists(sibling));

        Files.delete(unrelated);
        CleanForgeWorkspaceScratch.clean(tmp);
        assertFalse(Files.exists(expanded));
        assertTrue(Files.exists(sibling));
    }

    @Test
    public void doesNotFollowSymlinksOutOfExpandedDirectory() throws IOException {
        Path tmp = temporary.getRoot().toPath();
        Path external = Files.createDirectory(tmp.resolve("outside"));
        Path realArchive = Files.createDirectories(external.resolve(ZIP_CACHE_ENTRY));
        Path data = Files.createFile(realArchive.resolve("keep"));
        Path link = Files.createDirectories(tmp.resolve(".cache")).resolve("expanded");
        try {
            Files.createSymbolicLink(link, external);
        } catch (IOException | UnsupportedOperationException e) {
            assumeNoException(e);
        }

        CleanForgeWorkspaceScratch.clean(tmp);

        assertTrue(Files.isSymbolicLink(link));
        assertTrue(Files.exists(data));
    }

    @Test
    public void removesOnlyKnownLegacyScratch() throws IOException {
        Path tmp = temporary.getRoot().toPath();
        Path jarWork = Files.createDirectories(tmp.resolve("deobfuscateJar"));
        Path jar = Files.createFile(jarWork.resolve("deobfed.jar"));
        Path json = Files.createFile(jarWork.resolve("transformed.json"));
        Path log = Files.createFile(jarWork.resolve("exceptor.log"));
        Path extracted = Files.createDirectories(tmp.resolve("makeStart/extracted"));
        Files.createFile(extracted.resolve("GradleStart.java"));
        Path jarManifest = Files.createFile(Files.createDirectory(tmp.resolve("jar")).resolve("MANIFEST.MF"));
        Path jar25 = Files.createDirectory(tmp.resolve("jarJava25"));
        Path jar25Manifest = Files.createFile(jar25.resolve("MANIFEST.MF"));
        Path unrelated = Files.createFile(jar25.resolve("keep"));
        Path incremental = Files.createFile(Files.createDirectory(tmp.resolve("recompMinecraft"))
                .resolve("previous-compilation-data.bin"));

        CleanForgeWorkspaceScratch.cleanLegacy(tmp);

        assertFalse(Files.exists(jar));
        assertFalse(Files.exists(json));
        assertFalse(Files.exists(extracted));
        assertTrue(Files.exists(log));
        assertFalse(Files.exists(jarManifest.getParent()));
        assertFalse(Files.exists(jar25Manifest));
        assertTrue(Files.exists(unrelated));
        assertTrue(Files.exists(incremental));
    }

    @Test
    public void prunesOnlyEmptyParentCacheAndLegacyArtifactsDirectories() throws IOException {
        Path build = temporary.getRoot().toPath();
        Path cache = Files.createDirectories(build.resolve("tmp/.cache"));
        Path dirty = Files.createDirectory(build.resolve("dirtyArtifacts"));
        Path requiredCache = Files.createFile(cache.resolve("other-cache"));
        Path requiredArtifact = Files.createFile(dirty.resolve("keep.jar"));

        CleanForgeWorkspaceScratch.cleanBuildDirectory(build, true);
        assertTrue(Files.exists(requiredCache));
        assertTrue(Files.exists(requiredArtifact));

        Files.delete(requiredCache);
        Files.delete(requiredArtifact);
        CleanForgeWorkspaceScratch.cleanBuildDirectory(build, false);
        assertFalse(Files.exists(cache));
        assertTrue(Files.exists(dirty));

        CleanForgeWorkspaceScratch.cleanBuildDirectory(build, true);
        assertFalse(Files.exists(dirty));
    }
}
