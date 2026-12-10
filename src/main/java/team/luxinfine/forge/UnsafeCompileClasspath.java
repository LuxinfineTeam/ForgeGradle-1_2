package team.luxinfine.forge;

import com.google.common.io.ByteStreams;

import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.file.FileCollection;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.TaskProvider;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

//Java9+ запрещает Unsafe класс в коде, javac не компилирует
//Но если подсунуть jar с этим классом в компилКласспаз - всё сработает. Именно это и делает этот таск
public abstract class UnsafeCompileClasspath extends DefaultTask {
    private static final String UNSAFE_CLASS = "sun/misc/Unsafe.class";

    public static void configure(Project project, SourceSet main) {
        if (findUnsafe() == null) {
            // On JDK 8 javac already sees Unsafe; custom modern images might omit it.
            return;
        }

        TaskProvider<UnsafeCompileClasspath> prepare = project.getTasks().register("prepareUnsafeCompileClasspath",
                UnsafeCompileClasspath.class, task -> task.getOutputJar().set(
                        project.getLayout().getBuildDirectory().file("compileOnly/jdk-unsafe.jar")));
        FileCollection compileOnlyJar = project.files(prepare);
        project.getDependencies().add(main.getCompileOnlyConfigurationName(), compileOnlyJar);
        // ForgeGradle 2.3 includes the entire compile classpath in main's runtime classpath.
        main.setRuntimeClasspath(main.getRuntimeClasspath().minus(compileOnlyJar));
    }

    private static URL findUnsafe() {
        URL resource = ClassLoader.getSystemResource(UNSAFE_CLASS);
        return resource != null && "jrt".equals(resource.getProtocol()) ? resource : null;
    }

    @Input
    public String getUnsafeBytecode() {
        URL resource = findUnsafe();
        if (resource == null) {
            throw new GradleException("Cannot find " + UNSAFE_CLASS + " in the Gradle JDK");
        }
        try (InputStream in = resource.openStream()) {
            return Base64.getEncoder().encodeToString(ByteStreams.toByteArray(in));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + UNSAFE_CLASS + " from the Gradle JDK", e);
        }
    }

    @OutputFile
    public abstract RegularFileProperty getOutputJar();

    @TaskAction
    public void extractUnsafe() throws IOException {
        Path output = getOutputJar().get().getAsFile().toPath();
        byte[] bytecode = Base64.getDecoder().decode(getUnsafeBytecode());
        Files.createDirectories(output.getParent());
        try (ZipOutputStream jar = new ZipOutputStream(Files.newOutputStream(output))) {
            ZipEntry entry = new ZipEntry(UNSAFE_CLASS);
            entry.setTime(0);
            jar.putNextEntry(entry);
            jar.write(bytecode);
            jar.closeEntry();
        }
    }
}
