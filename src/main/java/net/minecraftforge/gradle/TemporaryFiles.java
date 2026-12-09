package net.minecraftforge.gradle;

import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Owns only the scratch files created for one task action. */
public final class TemporaryFiles implements Closeable {
    private final Path directory;
    private final boolean removeEmptyDirectory;
    private final List<Path> files = new ArrayList<>();

    public TemporaryFiles(File directory) {
        this(directory, false);
    }

    public TemporaryFiles(File directory, boolean removeEmptyDirectory) {
        this.directory = directory.toPath();
        this.removeEmptyDirectory = removeEmptyDirectory;
    }

    /** Do not touch nonempty directories or follow a replaced temporary directory symlink. */
    public static void pruneEmptyDirectory(File directory) throws IOException {
        Path path = directory.toPath();
        if (!Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)) return;
        try {
            Files.deleteIfExists(path);
        } catch (DirectoryNotEmptyException ignored) {
            // Other files were not created by this invocation.
        }
    }

    public File create(String prefix, String suffix) throws IOException {
        Path path = Files.createTempFile(directory, prefix, suffix);
        files.add(path);
        return path.toFile();
    }

    @Override
    public void close() throws IOException {
        IOException failure = null;
        for (Path path : files) {
            try {
                Files.deleteIfExists(path);
            } catch (IOException e) {
                if (failure == null) failure = e;
                else failure.addSuppressed(e);
            }
        }
        if (failure != null) throw failure;
        if (removeEmptyDirectory) pruneEmptyDirectory(directory.toFile());
    }
}
