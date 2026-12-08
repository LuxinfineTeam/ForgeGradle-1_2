package team.luxinfine.forge.mixin;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;

import java.io.BufferedWriter;
import java.io.File;
import java.io.StringWriter;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;

public class MixinTargetScannerTest {
    @Rule public final TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void scansBothMixinTargetFormatsAndIgnoresUnannotatedClasses() throws Exception {
        File jar = folder.newFile("mixins.jar");
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, "test/ExampleMixin", null, "java/lang/Object", null);
        AnnotationVisitor annotation = writer.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
        AnnotationVisitor classes = annotation.visitArray("value");
        classes.visit(null, Type.getObjectType("test/PublicTarget"));
        classes.visitEnd();
        AnnotationVisitor strings = annotation.visitArray("targets");
        strings.visit(null, "test.PackagePrivateTarget");
        strings.visitEnd();
        annotation.visitEnd();
        writer.visitEnd();

        ClassWriter plain = new ClassWriter(0);
        plain.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, "test/Plain", null, "java/lang/Object", null);
        plain.visitEnd();

        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(jar.toPath()))) {
            zip.putNextEntry(new ZipEntry("test/ExampleMixin.class"));
            zip.write(writer.toByteArray());
            zip.closeEntry();
            zip.putNextEntry(new ZipEntry("test/Plain.class"));
            zip.write(plain.toByteArray());
            zip.closeEntry();
        }

        StringWriter result = new StringWriter();
        try (BufferedWriter output = new BufferedWriter(result)) {
            MixinTargetScanner.appendTargets(jar, output);
        }
        assertEquals("test/ExampleMixin\ttest/PublicTarget" + System.lineSeparator()
                + "test/ExampleMixin\ttest/PackagePrivateTarget" + System.lineSeparator(), result.toString());
    }
}
