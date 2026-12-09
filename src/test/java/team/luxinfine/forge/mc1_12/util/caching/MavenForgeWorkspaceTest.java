package team.luxinfine.forge.mc1_12.util.caching;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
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
