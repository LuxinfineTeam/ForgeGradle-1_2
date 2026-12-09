package team.luxinfine.forge.mc1_12.util.caching;

import com.google.common.hash.Hasher;
import com.google.common.hash.Hashing;
import org.gradle.api.Project;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class MavenForgeWorkspaceTest
{
    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void publishesMatchingBinaryAndSourcesAndRecognizesMissingClassifier() throws Exception
    {
        Path repository = folder.newFolder("m2").toPath();
        Path binary = jar("binary.jar", "net/minecraft/World.class");
        Path sources = jar("sources.jar", "net/minecraft/World.java");
        char[] digest = new char[64];
        Arrays.fill(digest, '0');
        String hash = new String(digest);
        MavenForgeWorkspace.Entry first = new MavenForgeWorkspace.Entry(repository, "1.12.2-14.23.5.2847-fg" + hash);
        MavenForgeWorkspace.Entry legacy = new MavenForgeWorkspace.Entry(repository, "1.7.10-10.13.4.1614-fg" + hash);

        assertTrue(first.version.matches(MavenForgeWorkspace.VERSION_PATTERN));
        assertFalse(legacy.version.matches(MavenForgeWorkspace.VERSION_PATTERN));
        assertFalse(first.isComplete());
        first.publish(binary, sources);
        assertTrue(first.isComplete());
        assertFalse(legacy.isComplete());
        assertArrayEquals(Files.readAllBytes(binary), Files.readAllBytes(first.classes));
        assertArrayEquals(Files.readAllBytes(sources), Files.readAllBytes(first.sources));
        String pom = new String(Files.readAllBytes(first.pom), StandardCharsets.UTF_8);
        assertTrue(pom.contains("<artifactId>forgeSrc</artifactId>"));
        assertTrue(pom.contains("<version>" + first.version + "</version>"));

        Files.delete(first.sources);
        assertFalse(first.isComplete());
        first.publish(binary, sources);
        assertTrue(first.isComplete());
    }

    @Test
    public void replacingAndRemovingTheFirstSetupAliasDoesNotChangeTheMavenArtifact() throws Exception
    {
        Path first = jar("first.jar", "First.class");
        Path second = jar("second.jar", "Second.class");
        Path alias = folder.newFolder("project").toPath().resolve("workspace.jar");
        byte[] original = Files.readAllBytes(first);

        WorkspaceJarCache.linkOrCopyAtomically(first, alias);
        assertArrayEquals(original, Files.readAllBytes(alias));
        WorkspaceJarCache.linkOrCopyAtomically(second, alias);
        assertArrayEquals(Files.readAllBytes(second), Files.readAllBytes(alias));

        Files.delete(alias);
        assertArrayEquals(original, Files.readAllBytes(first));
        assertTrue(Files.exists(second));
    }

    @Test
    public void changingThePluginFileDoesNotChangeTheClasspathFingerprint() throws Exception
    {
        Path original = jar("ForgeGradle-original.jar", "FernFlowerInvoker.class");
        Path update = jar("ForgeGradle-update.jar", "DifferentImplementation.class");
        Path dependency = jar("fernflower.jar", "Decompiler.class");

        assertEquals(classpathKey(original, dependency), classpathKey(update, dependency));

        String before = classpathKey(update, dependency);
        Files.write(dependency, new byte[] {1});
        assertNotEquals(before, classpathKey(update, dependency));
    }

    @Test
    public void overlayFingerprintUsesRuleContentsInOrderAndNotTheirFilenames() throws Exception
    {
        Path first = Files.write(folder.newFile("first.cfg").toPath(), "public+f Example field".getBytes(StandardCharsets.UTF_8));
        Path second = Files.write(folder.newFile("second.cfg").toPath(), "public-f Example field".getBytes(StandardCharsets.UTF_8));
        Path renamed = Files.copy(first, folder.getRoot().toPath().resolve("renamed.cfg"));
        assertNull(WorkspaceJarCache.overlayFingerprint(Collections.emptyList()));
        String forward = WorkspaceJarCache.overlayFingerprint(Arrays.asList(first.toFile(), second.toFile()));
        assertEquals(forward, WorkspaceJarCache.overlayFingerprint(Arrays.asList(renamed.toFile(), second.toFile())));
        assertNotEquals(forward, WorkspaceJarCache.overlayFingerprint(Arrays.asList(second.toFile(), first.toFile())));
    }

    @Test
    public void baseAndDecompileFingerprintsDistinguishPlatformsButNotGradleJava() throws Exception
    {
        Project project = ProjectBuilder.builder().withProjectDir(folder.newFolder("project")).build();
        WorkspaceJarCache cache = new WorkspaceJarCache(folder.newFolder("cache"), project.files(), project.files());
        Path game = jar("game.jar", "Minecraft.class");

        String java = System.getProperty("java.runtime.version");
        String os = System.getProperty("os.name");
        String arch = System.getProperty("os.arch");
        try {
            String[] original = workspaceKeys(cache, game);
            System.setProperty("java.runtime.version", java + "-different");
            assertArrayEquals(original, workspaceKeys(cache, game));

            System.setProperty("os.name", os + "-different");
            String[] differentOs = workspaceKeys(cache, game);
            assertNotEquals(original[0], differentOs[0]);
            assertNotEquals(original[1], differentOs[1]);

            System.setProperty("os.name", os);
            System.setProperty("os.arch", arch + "-different");
            String[] differentArch = workspaceKeys(cache, game);
            assertNotEquals(original[0], differentArch[0]);
            assertNotEquals(original[1], differentArch[1]);
        } finally {
            System.setProperty("java.runtime.version", java);
            System.setProperty("os.name", os);
            System.setProperty("os.arch", arch);
        }
    }

    private static String[] workspaceKeys(WorkspaceJarCache cache, Path game) throws Exception
    {
        return new String[] {
                cache.baseFingerprint(Collections.singletonList(game.toFile()), Collections.emptyList()),
                cache.fingerprint("decompileMc", game.toFile(), null, Collections.emptyList())
        };
    }

    private static String classpathKey(Path plugin, Path dependency) throws Exception
    {
        Hasher key = Hashing.sha256().newHasher();
        WorkspaceJarCache.addClasspath(key, Arrays.asList(plugin.toFile(), dependency.toFile()), plugin.toFile());
        return key.hash().toString();
    }

    private Path jar(String file, String entry) throws Exception
    {
        Path output = folder.newFile(file).toPath();
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(output)))
        {
            zip.putNextEntry(new ZipEntry(entry));
            zip.write(entry.getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return output;
    }
}
