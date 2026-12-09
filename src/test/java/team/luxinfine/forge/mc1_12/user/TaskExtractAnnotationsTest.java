package team.luxinfine.forge.mc1_12.user;

import com.google.common.io.ByteStreams;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;

import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;

public class TaskExtractAnnotationsTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void preservesEntriesAndAddsAnnotationCachesWithoutLeavingScratch() throws Exception {
        File projectDir = temporary.newFolder();
        File jar = new File(projectDir, "mod.jar");
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, "Example", null, "java/lang/Object", null);
        writer.visitAnnotation("Lexample/Marker;", true).visitEnd();
        writer.visitEnd();
        byte[] sourceClass = writer.toByteArray();
        byte[] resource = "keep this".getBytes(StandardCharsets.UTF_8);
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar.toPath()))) {
            zip.putNextEntry(new ZipEntry("Example.class"));
            zip.write(sourceClass);
            zip.putNextEntry(new ZipEntry("resource.txt"));
            zip.write(resource);
        }

        TaskExtractAnnotations task = newTask(projectDir, jar);
        File scratch = task.getTemporaryDir();
        task.doTask();
        assertFalse(scratch.exists());

        try (ZipFile zip = new ZipFile(jar)) {
            assertArrayEquals(sourceClass, read(zip, "Example.class"));
            assertArrayEquals(resource, read(zip, "resource.txt"));
            assertNotNull(zip.getEntry("META-INF/fml_cache_annotation.json"));
            assertNotNull(zip.getEntry("META-INF/fml_cache_class_versions.json"));
        }
    }

    @Test
    public void leavesOriginalUntouchedAndCleansScratchOnInvalidZip() throws Exception {
        File projectDir = temporary.newFolder();
        File jar = new File(projectDir, "broken.jar");
        byte[] original = {1, 2, 3};
        Files.write(jar.toPath(), original);

        TaskExtractAnnotations task = newTask(projectDir, jar);
        File scratch = task.getTemporaryDir();
        task.doTask();
        assertFalse(scratch.exists());
        assertArrayEquals(original, Files.readAllBytes(jar.toPath()));
    }

    private static TaskExtractAnnotations newTask(File projectDir, File jar) {
        TaskExtractAnnotations task = ProjectBuilder.builder().withProjectDir(projectDir).build()
                .getTasks().create("extractAnnotationsJar", TaskExtractAnnotations.class);
        task.setJar(jar);
        return task;
    }

    private static byte[] read(ZipFile zip, String entry) throws Exception {
        try (InputStream input = zip.getInputStream(zip.getEntry(entry))) {
            return ByteStreams.toByteArray(input);
        }
    }
}
