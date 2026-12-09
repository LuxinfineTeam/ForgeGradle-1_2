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
package team.luxinfine.forge.mc1_12.user;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Set;
import java.util.jar.JarOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import team.luxinfine.forge.mc1_12.tasks.CreateStartTask;
import team.luxinfine.forge.mc1_12.util.caching.Cached;
import team.luxinfine.forge.mc1_12.util.caching.CachedTask;
import team.luxinfine.forge.mc1_12.util.caching.MavenForgeWorkspace;

import org.gradle.api.AntBuilder;
import org.gradle.api.file.FileCollection;
import org.gradle.api.file.FileVisitDetails;
import org.gradle.api.file.FileVisitor;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;
import org.gradle.jvm.toolchain.JavaCompiler;
import org.gradle.jvm.toolchain.JavaLanguageVersion;
import org.gradle.jvm.toolchain.JavaToolchainService;

import com.google.common.collect.ImmutableMap;
import com.google.common.collect.Sets;
import com.google.common.io.Files;

@DisableCachingByDefault(because = "Recompilation task with complex dependencies")
public class TaskRecompileMc extends CachedTask
{
    @InputFile
    @PathSensitive(PathSensitivity.NONE)
    private Object inSources;

    @Optional
    @InputFile
    @PathSensitive(PathSensitivity.NONE)
    private Object inResources;

    @Input
    private String classpath;

    @Cached
    @OutputFile
    private Object outJar;
    private MavenForgeWorkspace workspaceCache;

    public void setWorkspaceCache(MavenForgeWorkspace cache)
    {
        this.workspaceCache = cache;
        setDoesCache(false);
        // Maven artifacts live outside this task's local output and may have been removed.
        getOutputs().upToDateWhen(task -> findPublishedVersion() != null);
    }

    public String findPublishedVersion()
    {
        if (workspaceCache == null || !getInSources().isFile()) return null;
        JavaCompiler compiler = getJava8Compiler();
        if (compiler == null) return null;
        return workspaceCache.findVersion(this, getInSources(), getInResources(),
                getProject().getConfigurations().getByName(classpath),
                compiler.getMetadata().getInstallationPath().getAsFile());
    }

    @TaskAction
    public void doStuff() throws IOException
    {
        JavaCompiler compiler = getJava8Compiler();
        FileCollection compileClasspath = getProject().getConfigurations().getByName(classpath);
        if (workspaceCache != null && compiler != null)
        {
            workspaceCache.recompile(this, getInSources(), getInResources(), compileClasspath,
                    compiler.getMetadata().getInstallationPath().getAsFile(), getOutJar(),
                    () -> recompile(compiler, compileClasspath));
        }
        else recompile(compiler, compileClasspath);
    }

    private void recompile(JavaCompiler compiler, FileCollection compileClasspath) throws IOException
    {
        File inJar = getInSources();
        File tempSrc = new File(getTemporaryDir(), "sources");
        File tempCls = new File(getTemporaryDir(), "compiled");
        File outJar = getOutJar();

        // delete and recreate dirs
        getProject().delete(tempSrc, tempCls);
        tempSrc.mkdirs();
        tempCls.mkdirs();

        // extract sources
        extractSources(tempSrc, inJar);

        AntBuilder ant = CreateStartTask.setupAnt(this);
        getExtPath();
        // recompile
        ImmutableMap.Builder<String, Object> javacArgs = ImmutableMap.builder();
        javacArgs
            .put("srcDir", tempSrc.getCanonicalPath())
            .put("destDir", tempCls.getCanonicalPath())
            .put("failonerror", true)
            .put("includeantruntime", false)
            .put("classpath", compileClasspath.getAsPath())
            .put("encoding", "utf-8")
            .put("source", "1.8")
            .put("target", "1.8")
            .put("debug", "true");

        //Увы, эта тулза не совместима с jdk17+, потому ищем jdk8 и запускаем через нее
        if (compiler != null) {
            javacArgs
                .put("fork", true)
                .put("executable", compiler.getExecutablePath().getAsFile().getAbsolutePath());
        } else {
            getLogger().warn("Java 8 toolchain is unavailable; falling back to the current javac for recompileMc.");
        }

        ant.invokeMethod("javac", javacArgs.build());

        outJar.getParentFile().mkdirs();
        createOutput(outJar, inJar, tempCls, getInResources());
    }

    private static String getExtPath()
    {
        // java.ext.dirs was removed in Java 9+, return empty string for modern Java
        String currentExtDirs = System.getProperty("java.ext.dirs");
        if (currentExtDirs == null) {
            return "";
        }
        String newExtDirs = "";
        String[] parts = currentExtDirs.split(File.pathSeparator);
        if (parts.length > 0) {
            String lastPart = parts[parts.length - 1];
            for (String part : parts) {
                if (!part.equals("/System/Library/Java/Extensions")) {
                    newExtDirs += part;
                    if (!part.equals(lastPart)) {
                        newExtDirs += File.pathSeparator;
                    }
                }
            }
        }
        if (currentExtDirs != null) {
            System.setProperty("java.ext.dirs", newExtDirs);
        }
        return newExtDirs;
    }

    private JavaCompiler getJava8Compiler()
    {
        try {
            JavaToolchainService toolchains = getProject().getExtensions().getByType(JavaToolchainService.class);
            return toolchains.compilerFor(spec -> spec.getLanguageVersion().set(JavaLanguageVersion.of(8))).get();
        } catch (Exception e) {
            return null;
        }
    }

    private static void extractSources(File tempDir, File inJar) throws IOException
    {
        try (ZipInputStream zin = new ZipInputStream(new FileInputStream(inJar)))
        {
            ZipEntry entry;

            while ((entry = zin.getNextEntry()) != null)
            {
                // we dont care about directories.. we can make em later when needed
                // we only want java files to compile too, can grab the other resources from the jar later
                if (entry.isDirectory() || !entry.getName().endsWith(".java"))
                    continue;

                File out = new File(tempDir, entry.getName());
                out.getParentFile().mkdirs();
                Files.asByteSink(out).writeFrom(zin);
            }
        }
    }

    private void createOutput(File outJar, File sourceJar, File classDir, File resourceJar) throws IOException
    {
        Set<String> elementsAdded = Sets.newHashSet();

        // make output
        JarOutputStream zout = new JarOutputStream(new FileOutputStream(outJar));

        Visitor visitor = new Visitor(zout, elementsAdded);

        // custom resources should override existing ones, so resources first.
        if (resourceJar != null)
        {
            getProject().zipTree(resourceJar).visit(visitor);
        }

        getProject().zipTree(sourceJar).visit(visitor); // then the ones from the the original sources
        getProject().fileTree(classDir).visit(visitor); // then the classes

        zout.close();
    }

    private static final class Visitor implements FileVisitor
    {
        private final ZipOutputStream zout;
        private final Set<String>     entries;

        public Visitor(ZipOutputStream zout, Set<String> entries)
        {
            this.zout = zout;
            this.entries = entries;
        }

        @Override
        public void visitDir(FileVisitDetails dir)
        {
            try
            {
                String name = dir.getRelativePath().toString().replace('\\', '/');
                if (!name.endsWith("/"))
                    name += "/";

                if (entries.contains(name))
                    return;

                entries.add(name);
                ZipEntry entry = new ZipEntry(name);
                zout.putNextEntry(entry);
            }
            catch (IOException e)
            {
                throw new RuntimeException(e);
            }
        }

        @Override
        public void visitFile(FileVisitDetails file)
        {
            try
            {
                String name = file.getRelativePath().toString().replace('\\', '/');

                if (entries.contains(name) || name.endsWith(".java"))
                    return;

                entries.add(name);
                zout.putNextEntry(new ZipEntry(name));

                file.copyTo(zout);
            }
            catch (IOException e)
            {
                throw new RuntimeException(e);
            }
        }
    }

    public File getInSources()
    {
        return getProject().file(inSources);
    }

    public void setInSources(Object inSources)
    {
        this.inSources = inSources;
    }

    public File getInResources()
    {
        if (inResources == null)
            return null;
        else
            return getProject().file(inResources);
    }

    public void setInResources(Object inResources)
    {
        this.inResources = inResources;
    }

    public String getClasspath()
    {
        return classpath;
    }

    public void setClasspath(String classpath)
    {
        this.classpath = classpath;
    }

    public File getOutJar()
    {
        return getProject().file(outJar);
    }

    public void setOutJar(Object outJar)
    {
        this.outJar = outJar;
    }
}
