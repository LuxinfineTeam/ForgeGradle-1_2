/*
 * A Gradle plugin for the creation of Minecraft mods and MinecraftForge plugins.
 * Copyright (C) 2013-2019 Minecraft Forge
 * Copyright (C) 2020-2023 anatawa12 and other contributors
 *
 * This library is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public
 * License as published by the Free Software Foundation; either
 * version 2.1 of the License, or (at your option) any later version.
 *
 * This library is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public
 * License along with this library; if not, write to the Free Software
 * Foundation, Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301
 * USA
 */
package team.luxinfine.forge.mc1_12.tasks;

import net.md_5.specialsource.AccessMap;
import net.md_5.specialsource.RemapperProcessor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Handle;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.HashSet;
import java.util.Set;
import java.util.function.BooleanSupplier;

/** The clean classes were compiled when these calls were still to private methods. */
final class WorkspaceAccessProcessor extends RemapperProcessor {
    private final Runnable resetChanges;
    private final BooleanSupplier widenedPrivateAccess;

    WorkspaceAccessProcessor(AccessMap access, Runnable resetChanges, BooleanSupplier widenedPrivateAccess) {
        super(null, null, access);
        this.resetChanges = resetChanges;
        this.widenedPrivateAccess = widenedPrivateAccess;
    }

    @Override
    public byte[] process(ClassReader original) {
        resetChanges.run();
        byte[] transformed = super.process(original);
        return widenedPrivateAccess.getAsBoolean() ? updateCalls(original, transformed) : transformed;
    }

    static byte[] updateCalls(ClassReader original, byte[] transformed) {
        Set<String> wasPrivate = new HashSet<>();
        original.accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String desc, String signature, String[] exceptions) {
                if ((access & (Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC)) == Opcodes.ACC_PRIVATE && !name.startsWith("<"))
                    wasPrivate.add(name + desc);
                return null;
            }
        }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        if (wasPrivate.isEmpty()) return transformed;

        ClassNode node = new ClassNode();
        new ClassReader(transformed).accept(node, 0);
        Set<String> widened = new HashSet<>();
        for (MethodNode method : node.methods) {
            if ((method.access & Opcodes.ACC_PRIVATE) == 0 && wasPrivate.contains(method.name + method.desc))
                widened.add(method.name + method.desc);
        }
        if (widened.isEmpty()) return transformed;

        boolean changed = false;
        boolean itf = (node.access & Opcodes.ACC_INTERFACE) != 0;
        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn.getOpcode() == Opcodes.INVOKESPECIAL) {
                    MethodInsnNode call = (MethodInsnNode) insn;
                    if (node.name.equals(call.owner) && widened.contains(call.name + call.desc)) {
                        call.setOpcode(itf ? Opcodes.INVOKEINTERFACE : Opcodes.INVOKEVIRTUAL);
                        call.itf = itf;
                        changed = true;
                    }
                } else if (insn instanceof InvokeDynamicInsnNode) {
                    InvokeDynamicInsnNode call = (InvokeDynamicInsnNode) insn;
                    for (int i = 0; i < call.bsmArgs.length; i++) {
                        if (!(call.bsmArgs[i] instanceof Handle)) continue;
                        Handle target = (Handle) call.bsmArgs[i];
                        if (target.getTag() == Opcodes.H_INVOKESPECIAL && node.name.equals(target.getOwner())
                                && widened.contains(target.getName() + target.getDesc())) {
                            call.bsmArgs[i] = new Handle(itf ? Opcodes.H_INVOKEINTERFACE : Opcodes.H_INVOKEVIRTUAL,
                                    target.getOwner(), target.getName(), target.getDesc(), itf);
                            changed = true;
                        }
                    }
                }
            }
        }
        if (!changed) return transformed;
        ClassWriter writer = new ClassWriter(0);
        node.accept(writer);
        return writer.toByteArray();
    }
}
