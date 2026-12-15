package net.minecraftforge.gradle;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.fail;

public class AtomicCacheFileTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void readersSeePreviousOutputUntilPublication() throws Exception {
        File target = temporary.newFile("mcp-srg.srg");
        byte[] old = {1, 2, 3};
        byte[] updated = {4, 5, 6};
        Files.write(target.toPath(), old);
        try (AtomicCacheFile staged = new AtomicCacheFile(target)) {
            Files.write(staged.getPath(), updated);
            assertArrayEquals(old, Files.readAllBytes(target.toPath()));
        }
        assertArrayEquals(old, Files.readAllBytes(target.toPath()));
        try (AtomicCacheFile staged = new AtomicCacheFile(target)) {
            Files.write(staged.getPath(), updated);
            staged.commit();
            assertFalse(Files.exists(staged.getPath()));
        }
        assertArrayEquals(updated, Files.readAllBytes(target.toPath()));
    }

    @Test
    public void doesNotPublishCorruptAsset() throws Exception {
        File target = temporary.newFile("asset");
        byte[] expected = {97, 98, 99};
        String sha1 = "a9993e364706816aba3e25717850c26c9cd0d89d";
        AtomicCacheFile.copySha1(target, new ByteArrayInputStream(expected), expected.length, sha1);

        try {
            AtomicCacheFile.copySha1(target, new ByteArrayInputStream(new byte[]{1, 2, 3}), expected.length, sha1);
            fail("Should reject a replacement with an incorrect checksum");
        } catch (IOException expectedFailure) {
            assertArrayEquals(expected, Files.readAllBytes(target.toPath()));
        }
    }
}
