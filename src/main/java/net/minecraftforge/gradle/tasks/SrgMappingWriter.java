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
package net.minecraftforge.gradle.tasks;

import net.minecraftforge.gradle.AtomicCacheFile;

import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Map;
import java.util.function.Function;

/** Writes the five SRG views without depending on either version of Srg2Source. */
public final class SrgMappingWriter {
    private SrgMappingWriter() {}

    public static <M> void write(Map<String, String> packages, Map<String, String> classes,
                                 Map<String, String> fields, Map<M, M> methods,
                                 Function<M, String> methodName, Map<String, String> fieldNames,
                                 Map<String, String> methodNames, File notchToSrgFile, File notchToMcpFile,
                                 File srgToMcpFile, File mcpToSrgFile, File mcpToNotchFile) throws IOException {
        try (AtomicCacheFile notchToSrgOutput = new AtomicCacheFile(notchToSrgFile);
             AtomicCacheFile notchToMcpOutput = new AtomicCacheFile(notchToMcpFile);
             AtomicCacheFile srgToMcpOutput = new AtomicCacheFile(srgToMcpFile);
             AtomicCacheFile mcpToSrgOutput = new AtomicCacheFile(mcpToSrgFile);
             AtomicCacheFile mcpToNotchOutput = new AtomicCacheFile(mcpToNotchFile)) {
            try (BufferedWriter notchToSrg = Files.newBufferedWriter(notchToSrgOutput.getPath());
                 BufferedWriter notchToMcp = Files.newBufferedWriter(notchToMcpOutput.getPath());
                 BufferedWriter srgToMcp = Files.newBufferedWriter(srgToMcpOutput.getPath());
                 BufferedWriter mcpToSrg = Files.newBufferedWriter(mcpToSrgOutput.getPath());
                 BufferedWriter mcpToNotch = Files.newBufferedWriter(mcpToNotchOutput.getPath())) {
                for (Map.Entry<String, String> entry : packages.entrySet()) {
                    line(notchToSrg, "PK: ", entry.getKey(), entry.getValue());
                    line(notchToMcp, "PK: ", entry.getKey(), entry.getValue());
                    line(mcpToNotch, "PK: ", entry.getValue(), entry.getKey());
                }
                for (Map.Entry<String, String> entry : classes.entrySet()) {
                    mappings("CL: ", entry.getKey(), entry.getValue(), entry.getValue(),
                            notchToSrg, notchToMcp, srgToMcp, mcpToSrg, mcpToNotch);
                }
                for (Map.Entry<String, String> entry : fields.entrySet()) {
                    String srg = entry.getValue();
                    mappings("FD: ", entry.getKey(), srg, rename(srg, srg, fieldNames),
                            notchToSrg, notchToMcp, srgToMcp, mcpToSrg, mcpToNotch);
                }
                for (Map.Entry<M, M> entry : methods.entrySet()) {
                    String srg = entry.getValue().toString();
                    mappings("MD: ", entry.getKey().toString(), srg, rename(srg, methodName.apply(entry.getValue()), methodNames),
                            notchToSrg, notchToMcp, srgToMcp, mcpToSrg, mcpToNotch);
                }
            }
            notchToSrgOutput.commit();
            notchToMcpOutput.commit();
            srgToMcpOutput.commit();
            mcpToSrgOutput.commit();
            mcpToNotchOutput.commit();
        }
    }

    private static String rename(String mapping, String qualifiedName, Map<String, String> names) {
        String name = qualifiedName.substring(qualifiedName.lastIndexOf('/') + 1);
        // Keep the historical replacement, including any occurrence in the descriptor.
        return names.containsKey(name) ? mapping.replace(name, names.get(name)) : mapping;
    }

    private static void mappings(String prefix, String notch, String srg, String mcp,
                                 BufferedWriter notchToSrg, BufferedWriter notchToMcp, BufferedWriter srgToMcp,
                                 BufferedWriter mcpToSrg, BufferedWriter mcpToNotch) throws IOException {
        line(notchToSrg, prefix, notch, srg);
        line(notchToMcp, prefix, notch, mcp);
        line(srgToMcp, prefix, srg, mcp);
        line(mcpToSrg, prefix, mcp, srg);
        line(mcpToNotch, prefix, mcp, notch);
    }

    private static void line(BufferedWriter writer, String prefix, String from, String to) throws IOException {
        writer.write(prefix + from + " " + to);
        writer.newLine();
    }
}
