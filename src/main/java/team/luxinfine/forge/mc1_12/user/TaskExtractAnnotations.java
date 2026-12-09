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

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.Date;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import org.gradle.api.DefaultTask;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;
import com.google.common.base.Charsets;
import com.google.common.collect.Maps;
import com.google.common.io.ByteStreams;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import net.minecraftforge.gradle.TemporaryFiles;
import team.luxinfine.forge.mc1_12.common.Constants;
import team.luxinfine.forge.mc1_12.util.AnnotationUtils;
import team.luxinfine.forge.mc1_12.util.AnnotationUtils.ASMInfo;
import team.luxinfine.forge.mc1_12.util.AnnotationUtils.Annotation;

@DisableCachingByDefault(because = "Legacy annotation extraction task")
public class TaskExtractAnnotations extends DefaultTask
{
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private Object jar;

    public TaskExtractAnnotations()
    {
        this.getOutputs().upToDateWhen(Constants.CALL_FALSE);
    }

    @TaskAction
    public void doTask()
    {
        try (TemporaryFiles scratch = new TemporaryFiles(getTemporaryDir(), true))
        {
            File jar = getJar();
            File output = scratch.create("output", ".jar");
            // processJar closes the original before we replace it; no copy of the input is needed.
            processJar(jar, output);
            Constants.copyFile(output, jar);
        }
        catch (IOException e)
        {
            getLogger().error("Error while building FML annotations cache: " + e.getMessage(), e);
        }
    }

    private void processJar(File input, File output) throws IOException
    {
        Map<String, ASMInfo> asm_info = Maps.newTreeMap(); //Tree map because I like sorted outputs.
        Map<String, Integer> class_versions = Maps.newTreeMap();

        try (ZipFile in = new ZipFile(input);
             ZipOutputStream out = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(output))))
        {
            for (ZipEntry e : Collections.list(in.entries()))
            {
                if (e.isDirectory())
                {
                    out.putNextEntry(e);
                    continue;
                }

                ZipEntry n = new ZipEntry(e.getName());
                n.setTime(e.getTime());
                out.putNextEntry(n);

                byte[] data;
                try (InputStream entry = in.getInputStream(e))
                {
                    data = ByteStreams.toByteArray(entry);
                }
                out.write(data);

                // correct source name
                if (e.getName().endsWith(".class"))
                {
                    ASMInfo info = AnnotationUtils.processClass(data);
                    if (info != null)
                    {
                        String name = e.getName().substring(0, e.getName().length() - 6);
                        class_versions.put(name, info.version);
                        info.version = null;
                        if (info.annotations != null)
                        {
                            for (Annotation anno : info.annotations)
                            {
                                if (anno.values != null && anno.values.size() == 1 && anno.values.containsKey("value"))
                                {
                                    anno.value = anno.values.get("value");
                                    anno.values = null;
                                }
                            }
                        }
                        if (info.annotations != null || info.interfaces != null)
                            asm_info.put(name, info);
                    }
                }
            }

            if (!asm_info.isEmpty())
            {
                String data = GSON.toJson(asm_info);
                ZipEntry cache = new ZipEntry("META-INF/fml_cache_annotation.json");
                cache.setTime(new Date().getTime());
                out.putNextEntry(cache);
                out.write(data.getBytes(Charsets.UTF_8));

                data = GSON.toJson(class_versions);
                cache = new ZipEntry("META-INF/fml_cache_class_versions.json");
                cache.setTime(new Date().getTime());
                out.putNextEntry(cache);
                out.write(data.getBytes(Charsets.UTF_8));
            }
        }
    }

    @Internal
    public File getJar()
    {
        return getProject().file(jar);
    }

    public void setJar(Object jar)
    {
        this.jar = jar;
    }
}
