package net.minecraftforge.gradle;

import com.google.common.hash.Hashing;
import com.google.common.hash.HashingInputStream;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** Stages an output beside its destination so an interrupted writer cannot truncate it. */
public final class AtomicCacheFile implements Closeable {
    private final Path target;
    private final Path temporary;

    public AtomicCacheFile(File target) throws IOException {
        this.target = target.toPath().toAbsolutePath();
        Path parent = this.target.getParent();
        Files.createDirectories(parent);
        temporary = Files.createTempFile(parent, "." + target.getName() + "-", ".tmp");
    }

    public static void write(File target, byte[] bytes) throws IOException {
        try (AtomicCacheFile output = new AtomicCacheFile(target)) {
            Files.write(output.getPath(), bytes);
            output.commit();
        }
    }

    public static void copy(File target, InputStream input) throws IOException {
        try (AtomicCacheFile output = new AtomicCacheFile(target)) {
            Files.copy(input, output.getPath(), StandardCopyOption.REPLACE_EXISTING);
            output.commit();
        }
    }

    /** Publish assets only after their advertised content hash and size are verified. */
    @SuppressWarnings("deprecation")
    public static void copySha1(File target, InputStream input, long size, String expected) throws IOException {
        try (AtomicCacheFile output = new AtomicCacheFile(target)) {
            HashingInputStream hashing = new HashingInputStream(Hashing.sha1(), input);
            long bytes = Files.copy(hashing, output.getPath(), StandardCopyOption.REPLACE_EXISTING);
            if (bytes != size || !expected.equalsIgnoreCase(hashing.hash().toString())) {
                throw new IOException("Incomplete or corrupt asset " + target.getName());
            }
            output.commit();
        }
    }

    public Path getPath() {
        return temporary;
    }

    public void commit() throws IOException {
        try {
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException ignored) {
            // Still publish only a closed file; ForgeGradle readers also hold the cache lock.
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    @Override
    public void close() throws IOException {
        Files.deleteIfExists(temporary);
    }
}
