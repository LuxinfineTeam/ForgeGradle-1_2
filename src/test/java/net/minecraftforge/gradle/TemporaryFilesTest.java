package net.minecraftforge.gradle;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class TemporaryFilesTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void cleansOnlyOwnedFilesWhenTheActionFails() throws IOException {
        File dir = temporary.newFolder();
        File untouched = new File(dir, "unrelated.srg");
        assertTrue(untouched.createNewFile());

        try (TemporaryFiles scratch = new TemporaryFiles(dir)) {
            assertTrue(scratch.create("reobf-default", ".srg").isFile());
            assertTrue(scratch.create("input", ".jar").isFile());
            throw new IOException("test task failure");
        } catch (IOException e) {
            assertEquals("test task failure", e.getMessage());
            assertEquals(0, e.getSuppressed().length);
        }
        assertArrayEquals(new String[]{"unrelated.srg"}, dir.list());

        try (TemporaryFiles scratch = new TemporaryFiles(dir)) {
            assertTrue(scratch.create("reobf-default", ".srg").isFile());
        }
        assertArrayEquals(new String[]{"unrelated.srg"}, dir.list());
    }

    @Test
    public void prunesOnlyOptedInEmptyDirectories() throws IOException {
        File dir = temporary.newFolder();
        try (TemporaryFiles scratch = new TemporaryFiles(dir, true)) {
            assertTrue(scratch.create("output", ".jar").isFile());
        }
        assertFalse(dir.exists());
        TemporaryFiles.pruneEmptyDirectory(dir); // Repeating cleanup is harmless.

        File occupied = temporary.newFolder();
        File unrelated = new File(occupied, "keep.log");
        assertTrue(unrelated.createNewFile());
        try (TemporaryFiles scratch = new TemporaryFiles(occupied, true)) {
            assertTrue(scratch.create("output", ".jar").isFile());
        }
        assertArrayEquals(new String[]{"keep.log"}, occupied.list());
    }
}
