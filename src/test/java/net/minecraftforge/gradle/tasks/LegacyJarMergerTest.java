package net.minecraftforge.gradle.tasks;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class LegacyJarMergerTest {
    private static final String CLIENT_CLASS = "fixture/ClientOnly";

    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void mergeRulesDoNotLeakBetweenProjectsInOneDaemon() throws Exception {
        File client = folder.newFile("client.jar");
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, CLIENT_CLASS, null, "java/lang/Object", null);
        writer.visitEnd();
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(client.toPath()))) {
            zip.putNextEntry(new ZipEntry(CLIENT_CLASS + ".class"));
            zip.write(writer.toByteArray());
            zip.closeEntry();
        }
        File server = folder.newFile("server.jar");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(server.toPath()))) {
            zip.finish();
        }
        File filtered = folder.newFile("filtered.cfg");
        Files.write(filtered.toPath(), "^fixture/\n".getBytes(StandardCharsets.UTF_8));
        File first = folder.newFile("first.jar");
        new LegacyJarMerger(filtered, client, server, "1.7.10", first).merge();
        try (ZipFile jar = new ZipFile(first)) {
            assertNull(jar.getEntry(CLIENT_CLASS + ".class"));
        }

        File second = folder.newFile("second.jar");
        new LegacyJarMerger(folder.newFile("empty.cfg"), client, server, "1.7.10", second).merge();
        try (ZipFile jar = new ZipFile(second)) {
            assertNotNull(jar.getEntry(CLIENT_CLASS + ".class"));
        }
    }
}
