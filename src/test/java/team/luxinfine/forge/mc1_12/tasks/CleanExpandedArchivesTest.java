package team.luxinfine.forge.mc1_12.tasks;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeNoException;

public class CleanExpandedArchivesTest {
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

        CleanExpandedArchives.clean(tmp);

        assertFalse(Files.exists(expanded.resolve(ZIP_CACHE_ENTRY)));
        assertTrue(Files.exists(unrelated));
        assertTrue(Files.exists(sibling));

        Files.delete(unrelated);
        CleanExpandedArchives.clean(tmp);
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

        CleanExpandedArchives.clean(tmp);

        assertTrue(Files.isSymbolicLink(link));
        assertTrue(Files.exists(data));
    }
}
