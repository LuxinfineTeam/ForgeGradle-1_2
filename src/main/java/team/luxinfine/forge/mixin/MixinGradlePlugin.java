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

import org.gradle.api.InvalidUserDataException;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import team.luxinfine.forge.MinecraftDsl;

public class MixinGradlePlugin implements Plugin<Project> {
    @Override
    public void apply(Project project) {
        if (MinecraftDsl.isPending(project)) {
            project.afterEvaluate(ignored -> {
                if (project.getState().getFailure() == null) {
                    validateForge(project);
                }
            });
        } else {
            validateForge(project);
        }
        project.getExtensions().create("mixin", MixinExtension.class, project);
    }

    private static void validateForge(Project project) {
        if (!project.getTasks().getNames().contains("genSrgs")) {
            throw new InvalidUserDataException("Could not find task 'genSrgs' on " + project
                    + ", ensure ForgeGradle is applied.");
        }
        if (!MixinReobfuscation.isSupported(project)) {
            throw new InvalidUserDataException("Could not find a supported ForgeGradle 'reobf' task or extension on "
                    + project + ".");
        }
    }
}
