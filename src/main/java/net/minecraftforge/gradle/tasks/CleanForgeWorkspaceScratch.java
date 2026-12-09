package net.minecraftforge.gradle.tasks;

import net.minecraftforge.gradle.TemporaryFiles;
import org.gradle.api.DefaultTask;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.regex.Pattern;

@DisableCachingByDefault(because = "Removes disposable project-local ZIP cache entries")
public class CleanForgeWorkspaceScratch extends DefaultTask {
    private static final Pattern ZIP_CACHE_ENTRY = Pattern.compile("zip_[0-9a-f]{32}");

    private boolean legacyScratch;

    @Input
    public boolean isLegacyScratch() {
        return legacyScratch;
    }

    public void setLegacyScratch(boolean legacyScratch) {
        this.legacyScratch = legacyScratch;
    }

    @TaskAction
    public void cleanArchives() {
        Path buildDir = getProject().getLayout().getBuildDirectory().get().getAsFile().toPath();
        try {
            if (Files.isDirectory(buildDir, LinkOption.NOFOLLOW_LINKS)
                    && buildDir.toRealPath().startsWith(getProject().getProjectDir().toPath().toRealPath())) {
                cleanBuildDirectory(buildDir, legacyScratch);
            }
        } catch (IOException e) {
            getLogger().warn("Could not remove temporary Forge workspace files: {}", e.getMessage());
        }
    }

    static void cleanBuildDirectory(Path buildDir, boolean legacyScratch) throws IOException {
        Path tmp = buildDir.resolve("tmp");
        clean(tmp);
        if (Files.isDirectory(tmp, LinkOption.NOFOLLOW_LINKS)) {
            TemporaryFiles.pruneEmptyDirectory(tmp.resolve(".cache").toFile());
        }
        if (legacyScratch) {
            cleanLegacy(tmp);
            TemporaryFiles.pruneEmptyDirectory(buildDir.resolve("dirtyArtifacts").toFile());
        }
    }

    static void clean(Path tmp) throws IOException {
        Path cache = tmp.resolve(".cache");
        Path expanded = cache.resolve("expanded");
        for (Path dir : new Path[] {tmp, cache, expanded}) {
            if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) {
                return;
            }
        }

        try (DirectoryStream<Path> entries = Files.newDirectoryStream(expanded)) {
            for (Path entry : entries) {
                if (ZIP_CACHE_ENTRY.matcher(entry.getFileName().toString()).matches()
                        && Files.isDirectory(entry, LinkOption.NOFOLLOW_LINKS)) {
                    deleteTree(entry);
                }
            }
        }

        // Do not touch other Gradle cache entries or a different plugin's files.
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(expanded)) {
            if (entries.iterator().hasNext()) {
                return;
            }
        }
        Files.deleteIfExists(expanded);
    }

    static void cleanLegacy(Path tmp) throws IOException {
        if (!Files.isDirectory(tmp, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        for (String task : new String[] {"deobfuscateJar", "deobfBinJar"}) {
            Path dir = tmp.resolve(task);
            if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) {
                continue;
            }
            for (String scratch : new String[] {"deobfed.jar", "excpeted.jar", "transformed.json"}) {
                Path file = dir.resolve(scratch);
                if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                    Files.delete(file);
                }
            }
            TemporaryFiles.pruneEmptyDirectory(dir.toFile());
        }

        // Gradle stages these manifests while writing the JAR. The archive's
        // META-INF/MANIFEST.MF is independent and is not touched here.
        for (String task : new String[] {"jar", "jarJava25", "repackMinecraft", "devJar"}) {
            Path dir = tmp.resolve(task);
            if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) {
                continue;
            }
            Path manifest = dir.resolve("MANIFEST.MF");
            if (Files.isRegularFile(manifest, LinkOption.NOFOLLOW_LINKS)) {
                Files.delete(manifest);
            }
            TemporaryFiles.pruneEmptyDirectory(dir.toFile());
        }

        Path makeStart = tmp.resolve("makeStart");
        if (Files.isDirectory(makeStart, LinkOption.NOFOLLOW_LINKS)) {
            Path extracted = makeStart.resolve("extracted");
            if (Files.isDirectory(extracted, LinkOption.NOFOLLOW_LINKS)) {
                deleteTree(extracted);
            }
            TemporaryFiles.pruneEmptyDirectory(makeStart.toFile());
        }
    }

    private static void deleteTree(Path root) throws IOException {
        Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException error) throws IOException {
                if (error != null) {
                    throw error;
                }
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
