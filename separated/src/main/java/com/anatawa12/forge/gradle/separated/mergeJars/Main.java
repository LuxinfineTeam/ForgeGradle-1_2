package com.anatawa12.forge.gradle.separated.mergeJars;

import com.anatawa12.forge.gradle.separated.ArgsParser;
import net.minecraftforge.gradle.tasks.LegacyJarMerger;

import java.io.IOException;

/** Entry point kept for older published ForgeGradle versions. */
public final class Main {
    private Main() {}

    public static void main(String[] args) throws IOException {
        ArgsParser parser = new ArgsParser(args);
        new LegacyJarMerger(parser.nextFile(), parser.nextFile(), parser.nextFile(),
                parser.nextString(), parser.nextFile()).merge();
    }
}
