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

import org.jetbrains.java.decompiler.main.decompiler.BaseDecompiler;
import org.jetbrains.java.decompiler.main.decompiler.PrintStreamLogger;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.PrintStream;
import java.util.regex.Pattern;

public class FernFlowerInvoker {
    
    public static void main(String[] args) throws Exception {
        // Data file is the first argument
        File data = new File(args[0]);
        if (!data.exists()) {
            throw new IllegalStateException("missing data file");
        }
        FernFlowerSettings settings = readSettings(data);
        runFernFlower(settings);
    }
    
    private static FernFlowerSettings readSettings(File data) throws IOException, ClassNotFoundException
    {
        try (ObjectInputStream in = new ObjectInputStream(new FileInputStream(data)))
        {
            return (FernFlowerSettings) in.readObject();
        }
    }

    public static void runFernFlower(FernFlowerSettings settings) throws IOException {
        try (PrintStream log = new PrintStream(settings.getTaskLogFile()))
        {
            BaseDecompiler decompiler = new BaseDecompiler(new ByteCodeProvider(),
                    new ArtifactSaver(settings.getCacheDirectory()), settings.getMapOptions(), new PrintStreamLogger(log));

            // Keep the Java 8 boot libraries, but do not scan the process classpath for game types.
            for (String entry : System.getProperty("sun.boot.class.path", "").split(Pattern.quote(File.pathSeparator)))
            {
                File library = new File(entry);
                if (library.isFile() && library.getName().endsWith(".jar"))
                    decompiler.addSpace(library, false);
            }
            decompiler.addSpace(settings.getJarFrom(), true);
            for (File library : settings.getClasspath())
                decompiler.addSpace(library, false);

            decompiler.decompileContext();
        }
    }
}
