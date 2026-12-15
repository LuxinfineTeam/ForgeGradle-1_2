package net.minecraftforge.gradle;

import org.gradle.api.GradleException;
import org.gradle.api.logging.Logger;
import org.gradle.api.logging.Logging;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

final class SharedMinecraftCacheLock implements Closeable {
    private static final Logger LOGGER = Logging.getLogger(SharedMinecraftCacheLock.class);

    private FileChannel channel;
    private FileLock lock;

    synchronized void acquire(File gradleUserHome) {
        if (lock != null) return;

        // cleanCache can remove caches/minecraft, but must never unlink the lock.
        Path path = new File(gradleUserHome, "caches/forgegradle-minecraft.lock").toPath();
        try {
            Files.createDirectories(path.getParent());
            FileChannel candidate = FileChannel.open(path, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            boolean waiting = false;
            try {
                for (;;) {
                    try {
                        lock = candidate.tryLock();
                    } catch (OverlappingFileLockException ignored) {
                        // Another build in this JVM may be using the same Gradle user home.
                    }
                    if (lock != null) {
                        channel = candidate;
                        LOGGER.info("Acquired ForgeGradle Minecraft cache lock");
                        return;
                    }
                    if (!waiting) {
                        LOGGER.lifecycle("Waiting for another build to release the ForgeGradle Minecraft cache");
                        waiting = true;
                    }
                    Thread.sleep(100);
                }
            } finally {
                if (channel != candidate) candidate.close();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new GradleException("Interrupted waiting for the ForgeGradle Minecraft cache", e);
        } catch (IOException e) {
            throw new GradleException("Could not lock the ForgeGradle Minecraft cache: " + path, e);
        }
    }

    @Override
    public synchronized void close() throws IOException {
        if (channel == null) return;
        try (FileChannel held = channel) {
            lock.release();
        } finally {
            lock = null;
            channel = null;
        }
    }
}
