package team.luxinfine.forge.mc1_12.tasks;

import org.junit.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

import static org.junit.Assert.assertEquals;

public class WorkspaceAccessProcessorTest implements Opcodes {
    @Test
    public void widenedMethodUsesVirtualDispatchButConstructorStillUsesSpecial() {
        ClassNode result = new ClassNode();
        new ClassReader(WorkspaceAccessProcessor.updateCalls(new ClassReader(fixture(ACC_PRIVATE)),
                fixture(ACC_PUBLIC))).accept(result, 0);
        result.methods.forEach(method -> method.instructions.forEach(insn -> {
            if (!(insn instanceof MethodInsnNode)) return;
            MethodInsnNode call = (MethodInsnNode) insn;
            assertEquals("<init>".equals(call.name) ? INVOKESPECIAL : INVOKEVIRTUAL, call.getOpcode());
        }));
    }

    private static byte[] fixture(int access) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(V1_8, ACC_PUBLIC, "foo/Example", null, "java/lang/Object", null);
        MethodVisitor ctor = writer.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(ALOAD, 0);
        ctor.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        ctor.visitInsn(RETURN);
        ctor.visitMaxs(1, 1);
        ctor.visitEnd();
        MethodVisitor test = writer.visitMethod(ACC_PUBLIC, "test", "()V", null, null);
        test.visitCode();
        test.visitVarInsn(ALOAD, 0);
        test.visitMethodInsn(INVOKESPECIAL, "foo/Example", "helper", "()V", false);
        test.visitInsn(RETURN);
        test.visitMaxs(1, 1);
        test.visitEnd();
        MethodVisitor helper = writer.visitMethod(access, "helper", "()V", null, null);
        helper.visitCode();
        helper.visitInsn(RETURN);
        helper.visitMaxs(0, 1);
        helper.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }
}
