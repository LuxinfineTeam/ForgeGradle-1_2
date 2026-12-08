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
import org.gradle.api.Project;
import org.gradle.api.Task;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.artifacts.ProjectDependency;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.FileCollection;
import org.gradle.api.plugins.ExtensionAware;
import org.gradle.api.plugins.ExtraPropertiesExtension;
import org.gradle.api.tasks.JavaExec;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.SourceSetContainer;
import org.gradle.api.tasks.bundling.AbstractArchiveTask;
import org.gradle.api.tasks.compile.JavaCompile;
import org.gradle.jvm.tasks.Jar;
import team.luxinfine.forge.mixin.MixinReobfuscation.Mapping;
import team.luxinfine.forge.mixin.MixinReobfuscation.Target;

import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.StringJoiner;
import java.util.concurrent.Callable;

/** Configures the Mixin annotation processor, generated refmaps and reobfuscation mappings. */
public class MixinExtension {
    private static final String MIXIN_TWEAKER = "org.spongepowered.asm.launch.MixinTweaker";
    private static final String REF_MAP = "refMap";
    private static final String REF_MAPS = "refMaps";

    private final Project project;
    private final SourceSetContainer sourceSets;
    private final Set<SourceSet> configured = new HashSet<>();
    private final Map<String, String> refMapOwners = new LinkedHashMap<>();
    private final Map<String, String> tokens = new LinkedHashMap<>();
    private final List<Object> extraSrgFiles = new ArrayList<>();
    private final List<Object> extraNotchFiles = new ArrayList<>();
    private final Set<Object> importConfigs = new LinkedHashSet<>();
    private final Set<Object> importLibs = new LinkedHashSet<>();
    private final List<Target> targets = new ArrayList<>();
    private boolean disableRefMapWarning;
    private boolean disableTargetValidator;
    private boolean disableTargetExport;
    private boolean disableOverwriteChecker;
    private Object overwriteErrorLevel;
    private Object defaultObfuscationEnv;
    private Object reobfSrgFile;
    private Object reobfNotchSrgFile;

    public MixinExtension(Project project) {
        this.project = project;
        this.sourceSets = project.getExtensions().getByType(SourceSetContainer.class);
        // Declare these DSL properties without modifying Gradle's global Groovy metaclasses.
        sourceSets.configureEach(set -> {
            ExtraPropertiesExtension extra = extras((ExtensionAware) set);
            if (!extra.has(REF_MAP)) {
                extra.set(REF_MAP, null);
            }
        });
        project.getTasks().withType(AbstractArchiveTask.class).configureEach(archive -> refMaps(archive));
        project.getGradle().projectsEvaluated(gradle -> configureProject());
    }

    private void configureProject() {
        // FG 1.2 registers its main archive in afterEvaluate; MultiJava can also add archives there.
        targets.addAll(MixinReobfuscation.targets(project));
        for (Project consumer : project.getRootProject().getAllprojects()) {
            if (consumer != project && dependsOn(consumer, project)) {
                targets.addAll(MixinReobfuscation.targets(consumer));
            }
        }

        boolean explicit = false;
        for (SourceSet set : sourceSets) {
            if (extras((ExtensionAware) set).get(REF_MAP) != null) {
                configure(set);
                explicit = true;
            }
        }
        if (!explicit) {
            project.getLogger().info("No sourceSets added for mixin processing, applying defaults");
            disableRefMapWarning = true;
            for (SourceSet set : sourceSets) {
                add(set, "mixin.refmap.json");
                configure(set);
            }
        }

        project.getTasks().withType(JavaExec.class).matching(task ->
                "runClient".equals(task.getName()) || "runServer".equals(task.getName())
        ).configureEach(run -> run.doFirst(task -> {
            if (usesMixinTweaker(run.getArgs())) {
                // GradleStart supplies SRG-to-MCP mappings; expose loose resource configs too.
                File resources = sourceSets.getByName(SourceSet.MAIN_SOURCE_SET_NAME).getOutput().getResourcesDir();
                if (resources != null) {
                    run.classpath(project.files(resources));
                }
            }
        }));
    }

    private static boolean dependsOn(Project consumer, Project library) {
        for (String name : Arrays.asList("compile", "implementation", "api")) {
            Configuration config = consumer.getConfigurations().findByName(name);
            if (config != null) {
                for (ProjectDependency dep : config.getAllDependencies().withType(ProjectDependency.class)) {
                    if (dep.getPath().equals(library.getPath())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean usesMixinTweaker(List<String> args) {
        if (args == null) {
            return false;
        }
        for (int i = 0; i < args.size(); i++) {
            if (("--tweakClass=" + MIXIN_TWEAKER).equals(args.get(i))
                    || ("--tweakClass".equals(args.get(i)) && i + 1 < args.size()
                    && MIXIN_TWEAKER.equals(args.get(i + 1)))) {
                return true;
            }
        }
        return false;
    }

    private static ExtraPropertiesExtension extras(ExtensionAware object) {
        return object.getExtensions().getExtraProperties();
    }

    private static ConfigurableFileCollection refMaps(AbstractArchiveTask archive) {
        ExtraPropertiesExtension extra = extras(archive);
        if (!extra.has(REF_MAPS)) {
            extra.set(REF_MAPS, archive.getProject().files());
        }
        return (ConfigurableFileCollection) extra.get(REF_MAPS);
    }

    public boolean getDisableRefMapWarning() { return disableRefMapWarning; }
    public void setDisableRefMapWarning(boolean value) { disableRefMapWarning = value; }
    public void disableRefMapWarning() { setDisableRefMapWarning(true); }

    public boolean getDisableTargetValidator() { return disableTargetValidator; }
    public void setDisableTargetValidator(boolean value) { disableTargetValidator = value; }
    public void disableTargetValidator() { setDisableTargetValidator(true); }

    public boolean getDisableTargetExport() { return disableTargetExport; }
    public void setDisableTargetExport(boolean value) { disableTargetExport = value; }
    public void disableTargetExport() { setDisableTargetExport(true); }

    public boolean getDisableOverwriteChecker() { return disableOverwriteChecker; }
    public void setDisableOverwriteChecker(boolean value) { disableOverwriteChecker = value; }
    public void disableOverwriteChecker() { setDisableOverwriteChecker(true); }

    public Object getOverwriteErrorLevel() { return overwriteErrorLevel; }
    public void setOverwriteErrorLevel(Object value) { overwriteErrorLevel = value; }
    public void overwriteErrorLevel(Object value) { setOverwriteErrorLevel(value); }

    public Object getDefaultObfuscationEnv() { return defaultObfuscationEnv; }
    public void setDefaultObfuscationEnv(Object value) { defaultObfuscationEnv = value; }

    public String getNotch() { return Mapping.NOTCH.name(); }
    public String getSearge() { return Mapping.SEARGE.name(); }
    public String getSrg() { return getSearge(); }

    public File getReobfSrgFile() {
        return reobfSrgFile == null ? MixinReobfuscation.inputMapping(project, Mapping.SEARGE) : project.file(reobfSrgFile);
    }

    public void setReobfSrgFile(Object value) { reobfSrgFile = value; }

    public File getReobfNotchSrgFile() {
        return reobfNotchSrgFile == null ? MixinReobfuscation.inputMapping(project, Mapping.NOTCH) : project.file(reobfNotchSrgFile);
    }

    public void setReobfNotchSrgFile(Object value) { reobfNotchSrgFile = value; }

    public void extraSrgFile(String type, Object file) {
        if (Mapping.SEARGE.matches(type)) {
            extraSrgFiles.add(file);
        } else if (Mapping.NOTCH.matches(type)) {
            extraNotchFiles.add(file);
        } else {
            throw new InvalidUserDataException("Invalid obfuscation type '" + type + "' specified for extraSrgFile");
        }
    }

    public void token(Object name) {
        token(name, true);
    }

    public void token(Object name, Object value) {
        tokens.put(name.toString().trim(), value.toString().trim());
    }

    public MixinExtension tokens(Map<String, ?> values) {
        values.forEach(this::token);
        return this;
    }

    public Map<String, String> getTokens() {
        return Collections.unmodifiableMap(tokens);
    }

    public void importConfig(Object config) {
        if (config == null) {
            throw new InvalidUserDataException("Cannot import from null config");
        }
        importConfigs.add(config);
    }

    public void importLibrary(Object lib) {
        if (lib == null) {
            throw new InvalidUserDataException("Cannot import null library");
        }
        importLibs.add(lib);
    }

    public void add(String set) {
        add(sourceSets.getByName(set));
    }

    public void add(SourceSet set) {
        if (extras((ExtensionAware) set).get(REF_MAP) == null) {
            throw new InvalidUserDataException("No 'refMap' defined on " + set);
        }
    }

    public void add(String set, Object refMapName) {
        add(sourceSets.getByName(set), refMapName);
    }

    public void add(SourceSet set, Object refMapName) {
        extras((ExtensionAware) set).set(REF_MAP, refMapName.toString());
    }

    private void configure(SourceSet set) {
        if (!configured.add(set)) {
            return;
        }
        Task task = project.getTasks().getByName(set.getCompileJavaTaskName());
        if (!(task instanceof JavaCompile)) {
            throw new InvalidUserDataException("Cannot add non-Java " + set + " to mixin processor");
        }
        JavaCompile compile = (JavaCompile) task;
        String refMapName = Objects.toString(extras((ExtensionAware) set).get(REF_MAP));
        File output = project.getLayout().getBuildDirectory().dir("generated/mixin/" + compile.getName()).get().getAsFile();
        File refMap = new File(output, "generated-refmap.json");
        File srg = new File(output, "mcp-srg.srg");
        File notch = new File(output, "mcp-notch.srg");
        File packagedDir = new File(output, "refmaps");
        File packagedRefMap = new File(packagedDir, refMapName);
        if (refMapName.isEmpty() || new File(refMapName).isAbsolute()
                || !MixinReobfuscation.canonical(packagedRefMap).toPath()
                .startsWith(MixinReobfuscation.canonical(packagedDir).toPath())
                || MixinReobfuscation.canonical(packagedRefMap).equals(MixinReobfuscation.canonical(packagedDir))) {
            throw new InvalidUserDataException("Invalid Mixin refmap path '" + refMapName + "' for " + set);
        }

        extras(compile).set("outSrgFile", srg);
        extras(compile).set("outNotchFile", notch);
        extras(compile).set("refMapFile", refMap);
        extras(compile).set(REF_MAP, refMapName);
        extras((ExtensionAware) set).set("refMapFile", refMap);

        compile.dependsOn(project.getTasks().named("genSrgs"));
        compile.getInputs().files(project.files((Callable<List<File>>) () ->
                Arrays.asList(getReobfSrgFile(), getReobfNotchSrgFile())));
        compile.getInputs().property("mixinRefMap", refMapName);
        compile.getOutputs().dir(output);
        compile.doFirst(ignored -> {
            String owner = refMapOwners.putIfAbsent(refMapName, set.getName());
            if (!disableRefMapWarning && owner != null && !owner.equals(set.getName())) {
                project.getLogger().warn("Potential refmap conflict: {} specified for both {} and {}",
                        refMapName, set.getName(), owner);
            }
            project.delete(output);
            try {
                Files.createDirectories(output.toPath());
            } catch (IOException e) {
                throw new UncheckedIOException("Cannot create " + output, e);
            }
            applyCompilerArgs(compile, srg, notch, refMap);
        });
        compile.doLast(ignored -> {
            if (refMap.isFile()) {
                try {
                    Files.createDirectories(packagedRefMap.getParentFile().toPath());
                    Files.copy(refMap.toPath(), packagedRefMap.toPath(), StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException e) {
                    throw new UncheckedIOException("Cannot package Mixin refmap " + refMapName, e);
                }
            }
        });

        Set<Task> wiredTasks = new HashSet<>();
        Set<Jar> wiredJars = new HashSet<>();
        for (Target target : targets) {
            if (wiredTasks.add(target.task)) {
                Object mapping = target.mapping != null ? target.mapping : defaultObfuscationEnv;
                File mappings = Mapping.NOTCH.matches(mapping) ? notch : srg;
                target.task.dependsOn(compile);
                // Present before Gradle fingerprints inputs; empty when the AP emits no mappings.
                FileCollection tree = project.fileTree(output, spec -> spec.include(mappings.getName()));
                target.addMappings.accept(tree);
            }
            if (wiredJars.add(target.jar)) {
                target.jar.dependsOn(compile);
                refMaps(target.jar).from(packagedRefMap);
                target.jar.from(packagedDir);
            }
        }
    }

    private void applyCompilerArgs(JavaCompile compile, File srg, File notch, File refMap) {
        List<String> args = compile.getOptions().getCompilerArgs();
        args.add("-AreobfSrgFile=" + MixinReobfuscation.canonical(getReobfSrgFile()));
        args.add("-AreobfNotchSrgFile=" + MixinReobfuscation.canonical(getReobfNotchSrgFile()));
        args.add("-AoutSrgFile=" + MixinReobfuscation.canonical(srg));
        args.add("-AoutNotchSrgFile=" + MixinReobfuscation.canonical(notch));
        args.add("-AoutRefMapFile=" + MixinReobfuscation.canonical(refMap));

        if (disableTargetValidator) args.add("-AdisableTargetValidator=true");
        if (disableTargetExport) args.add("-AdisableTargetExport=true");
        if (disableOverwriteChecker) args.add("-AdisableOverwriteChecker=true");
        if (overwriteErrorLevel != null) args.add("-AoverwriteErrorLevel=" + overwriteErrorLevel.toString().trim());
        if (defaultObfuscationEnv != null) {
            args.add("-AdefaultObfuscationEnv=" + defaultObfuscationEnv.toString().toLowerCase(Locale.ROOT));
        }
        if (!tokens.isEmpty()) {
            StringJoiner joined = new StringJoiner(";", "-Atokens=", "");
            tokens.forEach((key, value) -> {
                if (value.contains(";")) {
                    throw new InvalidUserDataException("Invalid token value '" + value + "' for token '" + key + "'");
                }
                joined.add(key + "=" + value);
            });
            args.add(joined.toString());
        }
        addExtraArgs(args, "reobfSrgFiles", extraSrgFiles);
        addExtraArgs(args, "reobfNotchSrgFiles", extraNotchFiles);
        File imports = generateImportsFile(compile);
        if (imports != null) {
            args.add("-AdependencyTargetsFile=" + MixinReobfuscation.canonical(imports));
        }
    }

    private void addExtraArgs(List<String> args, String name, List<Object> paths) {
        if (!paths.isEmpty()) {
            StringJoiner joined = new StringJoiner(";", "-A" + name + "=", "");
            paths.forEach(path -> joined.add(project.file(path).toString()));
            args.add(joined.toString());
        }
    }

    private File generateImportsFile(JavaCompile compile) {
        Set<File> libraries = new LinkedHashSet<>();
        for (Object value : importConfigs) {
            Configuration config = value instanceof Configuration ? (Configuration) value
                    : project.getConfigurations().findByName(value.toString());
            if (config != null) {
                libraries.addAll(config.getFiles());
            }
        }
        importLibs.forEach(value -> libraries.add(project.file(value)));
        File imports = new File(compile.getTemporaryDir(), "mixin.imports.json");
        try {
            if (libraries.isEmpty()) {
                Files.deleteIfExists(imports.toPath());
                return null;
            }
            try (BufferedWriter writer = Files.newBufferedWriter(imports.toPath())) {
                for (File jar : libraries) {
                    MixinTargetScanner.appendTargets(jar, writer);
                }
            }
            return imports;
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot generate Mixin dependency targets: " + imports, e);
        }
    }
}
