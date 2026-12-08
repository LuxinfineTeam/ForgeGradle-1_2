/*
 * This file is part of MixinGradle, licensed under the MIT License (MIT).
 *
 * Copyright (c) SpongePowered <https://www.spongepowered.org>
 * Copyright (c) contributors
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
 * THE SOFTWARE.
 */
package team.luxinfine.forge.mixin;

import net.minecraftforge.gradle.tasks.GenSrgTask;
import net.minecraftforge.gradle.tasks.user.reobf.ObfArtifact;
import net.minecraftforge.gradle.tasks.user.reobf.ReobfTask;
import org.gradle.api.InvalidUserDataException;
import org.gradle.api.Project;
import org.gradle.api.Task;
import org.gradle.api.file.FileCollection;
import org.gradle.jvm.tasks.Jar;
import team.luxinfine.forge.mc1_12.tasks.GenSrgs;
import team.luxinfine.forge.mc1_12.user.ReobfTaskFactory.ReobfTaskWrapper;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/** Adapts the two ForgeGradle backends to the same Mixin compilation pipeline. */
final class MixinReobfuscation {
    enum Mapping {
        SEARGE, NOTCH;

        boolean matches(Object value) {
            return value != null && name().equalsIgnoreCase(value.toString());
        }
    }

    static final class Target {
        final Task task;
        final Jar jar;
        final Object mapping;
        final Consumer<FileCollection> addMappings;

        Target(Task task, Jar jar, Object mapping, Consumer<FileCollection> addMappings) {
            this.task = task;
            this.jar = jar;
            this.mapping = mapping;
            this.addMappings = addMappings;
        }
    }

    private MixinReobfuscation() {}

    static boolean isSupported(Project project) {
        return project.getExtensions().findByName("reobf") instanceof Iterable<?>
                || project.getTasks().findByName("reobf") instanceof ReobfTask;
    }

    static List<Target> targets(Project project) {
        List<Target> targets = new ArrayList<>();
        Object container = project.getExtensions().findByName("reobf");
        if (container instanceof Iterable<?>) {
            for (Object candidate : (Iterable<?>) container) {
                if (!(candidate instanceof ReobfTaskWrapper)) {
                    throw new InvalidUserDataException("Unsupported reobfuscation target in " + project + ": " + candidate);
                }
                ReobfTaskWrapper wrapper = (ReobfTaskWrapper) candidate;
                Task archive = project.getTasks().findByName(wrapper.getName());
                if (!(archive instanceof Jar)) {
                    throw new InvalidUserDataException("Reobfuscation target '" + wrapper.getName()
                            + "' in " + project + " is not a Jar task.");
                }
                targets.add(new Target(wrapper.getTask(), (Jar) archive, wrapper.getMappingType(),
                        files -> wrapper.extraFiles((Object) files)));
            }
            return targets;
        }

        Task task = project.getTasks().findByName("reobf");
        if (!(task instanceof ReobfTask)) {
            return targets;
        }
        ReobfTask legacy = (ReobfTask) task;
        // Only archives registered for reobfuscation get a refmap, not sources/dev jars.
        Set<File> inputs = new HashSet<>();
        for (ObfArtifact artifact : legacy.getObfOutput()) {
            File input = artifact.getToObf();
            if (input != null) {
                inputs.add(canonical(input));
            }
        }
        if (inputs.isEmpty()) {
            return targets;
        }
        File primary = legacy.getSrg();
        Mapping mapping = null;
        if (primary != null) {
            File path = canonical(primary);
            if (path.equals(canonical(inputMapping(project, Mapping.NOTCH)))) {
                mapping = Mapping.NOTCH;
            } else if (path.equals(canonical(inputMapping(project, Mapping.SEARGE)))) {
                mapping = Mapping.SEARGE;
            }
        }
        for (Jar jar : project.getTasks().withType(Jar.class)) {
            if (inputs.contains(canonical(jar.getArchiveFile().get().getAsFile()))) {
                targets.add(new Target(legacy, jar, mapping, legacy::addExtraSrgFile));
            }
        }
        return targets;
    }

    static File inputMapping(Project project, Mapping mapping) {
        Task gen = project.getTasks().named("genSrgs").get();
        if (gen instanceof GenSrgTask) {
            GenSrgTask legacy = (GenSrgTask) gen;
            return mapping == Mapping.NOTCH ? legacy.getMcpToNotch() : legacy.getMcpToSrg();
        }
        if (gen instanceof GenSrgs) {
            GenSrgs modern = (GenSrgs) gen;
            return mapping == Mapping.NOTCH ? modern.getMcpToNotch() : modern.getMcpToSrg();
        }
        throw new InvalidUserDataException("Unsupported 'genSrgs' task in " + project + ": " + gen);
    }

    static File canonical(File file) {
        try {
            return file.getCanonicalFile();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot resolve " + file, e);
        }
    }
}
