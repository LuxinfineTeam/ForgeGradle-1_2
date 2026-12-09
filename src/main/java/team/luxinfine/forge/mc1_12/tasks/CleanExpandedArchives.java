package team.luxinfine.forge.mc1_12.tasks;

import org.gradle.api.DefaultTask;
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
public class CleanExpandedArchives extends DefaultTask {
    private static final Pattern ZIP_CACHE_ENTRY = Pattern.compile("zip_[0-9a-f]{32}");

    @TaskAction
    public void cleanArchives() {
        Path buildDir = getProject().getLayout().getBuildDirectory().get().getAsFile().toPath();
        try {
            if (Files.isDirectory(buildDir, LinkOption.NOFOLLOW_LINKS)
                    && buildDir.toRealPath().startsWith(getProject().getProjectDir().toPath().toRealPath())) {
                clean(buildDir.resolve("tmp"));
            }
        } catch (IOException e) {
            getLogger().warn("Could not remove temporary Forge ZIP expansions: {}", e.getMessage());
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
                    Files.walkFileTree(entry, new SimpleFileVisitor<Path>() {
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
        }

        // Do not touch other Gradle cache entries or a different plugin's files.
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(expanded)) {
            if (entries.iterator().hasNext()) {
                return;
            }
        }
        Files.deleteIfExists(expanded);
    }
}
