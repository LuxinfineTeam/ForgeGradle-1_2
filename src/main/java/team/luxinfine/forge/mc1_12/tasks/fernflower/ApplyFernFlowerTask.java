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
package team.luxinfine.forge.mc1_12.tasks.fernflower;

import com.google.common.collect.ImmutableList;
import team.luxinfine.forge.mc1_12.common.Constants;
import net.minecraftforge.gradle.JavaExecSpecHelper;
import net.minecraftforge.gradle.ExecHelper;
import team.luxinfine.forge.mc1_12.util.caching.Cached;
import team.luxinfine.forge.mc1_12.util.caching.CachedTask;
import team.luxinfine.forge.mc1_12.util.caching.WorkspaceJarCache;
import org.gradle.api.Action;
import org.gradle.api.file.FileCollection;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;
import org.gradle.process.ExecResult;
import org.gradle.process.JavaExecSpec;
import org.gradle.jvm.toolchain.JavaLanguageVersion;
import org.gradle.jvm.toolchain.JavaLauncher;
import org.gradle.jvm.toolchain.JavaToolchainService;
import org.jetbrains.java.decompiler.main.DecompilerContext;
import org.jetbrains.java.decompiler.main.extern.IFernflowerPreferences;

import java.io.File;
import java.io.IOException;
import java.io.FileOutputStream;
import java.io.ObjectOutputStream;
import java.util.HashMap;
import java.util.Map;

@DisableCachingByDefault(because = "CachedTask handles caching internally")
public class ApplyFernFlowerTask extends CachedTask {

    @InputFile
    @PathSensitive(PathSensitivity.RELATIVE)
    Object inJar;

    @Cached
    @OutputFile
    Object outJar;

    private FileCollection classpath;
    private FileCollection forkedClasspath;
    private WorkspaceJarCache workspaceCache;

    public void setWorkspaceCache(WorkspaceJarCache cache)
    {
        this.workspaceCache = cache;
        setDoesCache(false);
    }

    @TaskAction
    public void applyFernFlower() throws IOException
    {
        JavaToolchainService toolchains = getProject().getExtensions().getByType(JavaToolchainService.class);
        JavaLauncher launcher = toolchains.launcherFor(spec -> spec.getLanguageVersion().set(JavaLanguageVersion.of(8))).get();
        File executable = launcher.getExecutablePath().getAsFile();
        if (workspaceCache != null)
        {
            workspaceCache.run(this, getInJar(), null,
                    getProject().files(classpath, forkedClasspath), launcher.getMetadata().getInstallationPath().getAsFile(),
                    getOutJar(), () -> decompile(executable));
        }
        else decompile(executable);
    }

    private void decompile(File executable) throws IOException
    {
        final File in = getInJar();
        final File out = getOutJar();

        final File tempDir = this.getTemporaryDir();
        final File tempJar = new File(this.getTemporaryDir(), in.getName());

        Map<String, Object> mapOptions = new HashMap<String, Object>();
        mapOptions.put(IFernflowerPreferences.DECOMPILE_INNER, "1");
        mapOptions.put(IFernflowerPreferences.DECOMPILE_GENERIC_SIGNATURES, "1");
        mapOptions.put(IFernflowerPreferences.ASCII_STRING_CHARACTERS, "1");
        mapOptions.put(IFernflowerPreferences.INCLUDE_ENTIRE_CLASSPATH, "0");
        mapOptions.put(IFernflowerPreferences.REMOVE_SYNTHETIC, "1");
        mapOptions.put(IFernflowerPreferences.REMOVE_BRIDGE, "1");
        mapOptions.put(IFernflowerPreferences.LITERALS_AS_IS, "0");
        mapOptions.put(IFernflowerPreferences.UNIT_TEST_MODE, "0");
        mapOptions.put(IFernflowerPreferences.MAX_PROCESSING_METHOD, "0");
        mapOptions.put(DecompilerContext.RENAMER_FACTORY, AdvancedJadRenamerFactory.class.getName());

        FernFlowerSettings settings = new FernFlowerSettings(tempDir, in, tempJar, Constants.getTaskLogFile(getProject(), getName() + ".log"), classpath.getFiles(), mapOptions);

        try
        {
            runFernFlower(settings, executable);
            Constants.copyFile(tempJar, out);
        }
        finally
        {
            java.nio.file.Files.deleteIfExists(tempJar.toPath());
        }
    }

    private void runFernFlower(FernFlowerSettings settings, File executable) throws IOException
    {
        //К сожалению, версия fernflower из зависимостей не совместима с jdk17+, а обновить декомпилятор нельзя,
        //это приводит к ошибкам при применении MCP патчей, т.к. те жестко привязаны к результатам декомпиляции именно этой версии fernflower.
        //Потому просто запускаем подпроцессом с JDK8
        final File data = File.createTempFile("fg-fernflowersettings", ".ser");
        try {
            writeSettings(settings, data);
            runForkedFernFlower(data, executable);
        } finally {
            data.delete();
        }
    }

    private void writeSettings(final FernFlowerSettings settings, File data) throws IOException
    {
        try (ObjectOutputStream out = new ObjectOutputStream(new FileOutputStream(data)))
        {
            out.writeObject(settings);
        }
    }

    private void runForkedFernFlower(final File data, File executable)
    {
        ExecResult result = ExecHelper.javaexec(getProject(), new Action<JavaExecSpec>() {

            @Override
            public void execute(JavaExecSpec exec)
            {
                exec.setExecutable(executable.getAbsolutePath());
                exec.classpath(forkedClasspath);
                JavaExecSpecHelper.setMainClass(exec, FernFlowerInvoker.class.getName());
                exec.setJvmArgs(ImmutableList.of("-Xmx3G"));
                // pass the temporary file
                exec.args(data);

                // Forward std streams
                exec.setStandardOutput(System.out);
                exec.setErrorOutput(System.err);
            }
        });
        result.rethrowFailure();
        result.assertNormalExitValue();
    }

    public File getInJar()
    {
        return getProject().file(inJar);
    }

    public void setInJar(Object inJar)
    {
        this.inJar = inJar;
    }

    public File getOutJar()
    {
        return getProject().file(outJar);
    }

    public void setOutJar(Object outJar)
    {
        this.outJar = outJar;
    }

    @InputFiles
    @Classpath
    public FileCollection getClasspath()
    {
        return classpath;
    }

    public void setClasspath(FileCollection classpath)
    {
        this.classpath = classpath;
    }

    @InputFiles
    @Classpath
    public FileCollection getForkedClasspath()
    {
        return forkedClasspath;
    }

    public void setForkedClasspath(FileCollection forkedClasspath)
    {
        this.forkedClasspath = forkedClasspath;
    }

}
