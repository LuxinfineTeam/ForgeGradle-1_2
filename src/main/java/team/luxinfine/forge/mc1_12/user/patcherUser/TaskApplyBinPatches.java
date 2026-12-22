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
package team.luxinfine.forge.mc1_12.user.patcherUser;

import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.TreeSet;
import java.util.jar.JarEntry;
import java.util.jar.JarInputStream;
import java.util.jar.JarOutputStream;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import org.glavo.pack200.Pack200;
import org.gradle.api.file.FileVisitDetails;
import org.gradle.api.file.FileVisitor;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;

import com.google.common.base.Joiner;
import com.google.common.collect.Maps;
import com.google.common.io.ByteStreams;
import net.minecraftforge.gradle.AtomicCacheFile;
import net.minecraftforge.gradle.tasks.user.BinaryPatchData;
import com.nothome.delta.GDiffPatcher;

import lzma.sdk.lzma.Decoder;
import lzma.streams.LzmaInputStream;
import team.luxinfine.forge.mc1_12.util.caching.Cached;
import team.luxinfine.forge.mc1_12.util.caching.CachedTask;
import org.gradle.work.DisableCachingByDefault;

@DisableCachingByDefault(because = "CachedTask handles caching internally")
public class TaskApplyBinPatches extends CachedTask
{
    //@formatter:off
    @InputFile
    @Classpath
    Object inJar;
    Object classesJar;
    Object resourcesJar;
    @InputFile
    @PathSensitive(PathSensitivity.NONE)
    Object patches;
    //@formatter:on

    @OutputFile
    @Cached
    Object                              outJar;

    private HashMap<String, ClassPatch> patchlist = Maps.newHashMap();
    private GDiffPatcher                patcher   = new GDiffPatcher();

    @Input
    public int getJarDirectoryEntriesVersion() { return 1; }

    @TaskAction
    public void doTask() throws IOException
    {
        setup();

        try (AtomicCacheFile output = new AtomicCacheFile(getOutJar()))
        {
            applyPatches(output.getPath().toFile());
            output.commit();
        }
    }

    private void applyPatches(File output) throws IOException
    {
        final HashSet<String> entries = new HashSet<String>();

        try (ZipFile in = new ZipFile(getInJar());
             ZipInputStream classesIn = new ZipInputStream(new FileInputStream(getClassJar()));
             ZipOutputStream out = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(output))))
        {
            // DO PATCHES
            log("Patching Class:");
            for (ZipEntry e : Collections.list(in.entries()))
            {
                if (e.getName().contains("META-INF"))
                    continue;

                if (e.isDirectory())
                {
                    out.putNextEntry(e);
                }
                else
                {
                    ZipEntry n = new ZipEntry(e.getName());
                    n.setTime(e.getTime());
                    out.putNextEntry(n);

                    byte[] data = ByteStreams.toByteArray(in.getInputStream(e));
                    ClassPatch patch = patchlist.get(e.getName().replace('\\', '/'));

                    if (patch != null)
                    {
                        log("\t%s (%s) (input size %d)", patch.targetClassName, patch.sourceClassName, data.length);
                        int inputChecksum = BinaryPatchData.checksum(data);
                        if (patch.inputChecksum != inputChecksum)
                        {
                            throw new RuntimeException(String.format("There is a binary discrepency between the expected input class %s (%s) and the actual class. Checksum on disk is %x, in patch %x. Things are probably about to go very wrong. Did you put something into the jar file?", patch.targetClassName, patch.sourceClassName, inputChecksum, patch.inputChecksum));
                        }
                        synchronized (patcher)
                        {
                            data = patcher.patch(data, patch.patch);
                        }
                    }

                    out.write(data);
                }

                // add the names to the hashset
                entries.add(e.getName());
            }

            // COPY DATA
            ZipEntry entry = null;
            while ((entry = classesIn.getNextEntry()) != null)
            {
                if (entries.contains(entry.getName()))
                    continue;

                out.putNextEntry(entry);
                out.write(ByteStreams.toByteArray(classesIn));
                entries.add(entry.getName());
            }

            getProject().zipTree(getResourceJar()).visit(new FileVisitor()
            {
                @Override
                public void visitDir(FileVisitDetails dirDetails)
                {
                }

                @Override
                public void visitFile(FileVisitDetails file)
                {
                    try
                    {
                        String name = file.getRelativePath().toString().replace('\\', '/');
                        if (!entries.contains(name))
                        {
                            ZipEntry n = new ZipEntry(name);
                            n.setTime(file.getLastModified());
                            out.putNextEntry(n);
                            ByteStreams.copy(file.open(), out);
                            entries.add(name);
                        }
                    }
                    catch (IOException e)
                    {
                        throw new RuntimeException(e);
                    }
                }

            });

            //todo daniorio: Keep real package directories for Log4j plugin discovery.
            // SpecialSource and MCInjector preserve them, so no extra archive rewrite is needed.
            TreeSet<String> directories = new TreeSet<>();
            for (String name : entries) {
                for (int i = name.indexOf('/'); i >= 0; i = name.indexOf('/', i + 1))
                    directories.add(name.substring(0, i + 1));
            }
            directories.removeAll(entries);
            for (String directory : directories) {
                ZipEntry entryDir = new ZipEntry(directory);
                entryDir.setTime(0L);
                out.putNextEntry(entryDir);
                out.closeEntry();
            }
        }
    }

    public void setup()
    {
        Pattern matcher = Pattern.compile("binpatch/merged/.*.binpatch");

        byte[] bytes;
        try (ByteArrayOutputStream jarBytes = new ByteArrayOutputStream())
        {
            try (LzmaInputStream binpatchesDecompressed = new LzmaInputStream(new FileInputStream(getPatches()), new Decoder());
                 JarOutputStream jos = new JarOutputStream(jarBytes))
            {
                Pack200.newUnpacker().unpack(binpatchesDecompressed, jos);
            }
            bytes = jarBytes.toByteArray();
        }
        catch (IOException e)
        {
            throw new RuntimeException(e);
        }

        log("Reading Patches:");
        try (JarInputStream jis = new JarInputStream(new ByteArrayInputStream(bytes)))
        {
            do
            {
                JarEntry entry = jis.getNextJarEntry();
                if (entry == null)
                {
                    break;
                }

                if (matcher.matcher(entry.getName()).matches())
                {
                    ClassPatch cp = readPatch(entry, jis);
                    patchlist.put(cp.sourceClassName.replace('.', '/') + ".class", cp);
                }
                jis.closeEntry();
            } while (true);
        }
        catch (IOException e)
        {
            throw new RuntimeException(e);
        }
        log("Read %d binary patches", patchlist.size());
        log("Patch list :\n\t%s", Joiner.on("\n\t").join(patchlist.entrySet()));
    }

    private ClassPatch readPatch(JarEntry patchEntry, JarInputStream jis) throws IOException
    {
        log("\t%s", patchEntry.getName());
        return BinaryPatchData.read(jis, ClassPatch::new);
    }

    private void log(String format, Object... args)
    {
        getLogger().debug(String.format(format, args));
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

    public File getPatches()
    {
        return getProject().file(patches);
    }

    public void setPatches(Object patchesJar)
    {
        this.patches = patchesJar;
    }

    @InputFile
    @Classpath
    public File getClassJar()
    {
        return getProject().file(classesJar);
    }

    public void setClassJar(Object extraJar)
    {
        this.classesJar = extraJar;
    }

    @InputFile
    @PathSensitive(PathSensitivity.RELATIVE)
    public File getResourceJar()
    {
        return getProject().file(resourcesJar);
    }

    public void setResourceJar(Object resources)
    {
        this.resourcesJar = resources;
    }

    public static class ClassPatch
    {
        public final String  name;
        public final String  sourceClassName;
        public final String  targetClassName;
        public final boolean existsAtTarget;
        public final byte[]  patch;
        public final int     inputChecksum;

        public ClassPatch(String name, String sourceClassName, String targetClassName, boolean existsAtTarget, int inputChecksum, byte[] patch)
        {
            this.name = name;
            this.sourceClassName = sourceClassName;
            this.targetClassName = targetClassName;
            this.existsAtTarget = existsAtTarget;
            this.inputChecksum = inputChecksum;
            this.patch = patch;
        }

        @Override
        public String toString()
        {
            return String.format("%s : %s => %s (%b) size %d", name, sourceClassName, targetClassName, existsAtTarget, patch.length);
        }
    }
}
