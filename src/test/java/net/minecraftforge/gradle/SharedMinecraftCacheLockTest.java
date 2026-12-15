package net.minecraftforge.gradle;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.StandardOpenOption;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class SharedMinecraftCacheLockTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void remainsHeldUntilCloseAndSurvivesCacheCleanup() throws Exception {
        File home = temporary.newFolder();
        File cache = new File(home, "caches/minecraft");
        assertTrue(cache.mkdirs());
        try (SharedMinecraftCacheLock owner = new SharedMinecraftCacheLock()) {
            owner.acquire(home);
            owner.acquire(home);
            assertTrue(cache.delete());
            File lockFile = new File(home, "caches/forgegradle-minecraft.lock");
            assertTrue(lockFile.isFile());
            try (FileChannel contender = FileChannel.open(lockFile.toPath(), StandardOpenOption.WRITE)) {
                try {
                    contender.tryLock();
                    fail("Cache lock was not held");
                } catch (OverlappingFileLockException expected) {
                    // Same JVM; a different process would get a null result.
                }
            }
        }
        try (FileChannel contender = FileChannel.open(
                new File(home, "caches/forgegradle-minecraft.lock").toPath(), StandardOpenOption.WRITE)) {
            assertNotNull(contender.tryLock());
        }
    }
}
