package net.minecraftforge.gradle.tasks.user;

import net.minecraftforge.gradle.delayed.DelayedFile;
import org.gradle.api.file.DirectoryTree;
import org.gradle.api.file.FileCollection;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.util.PatternSet;
import org.gradle.work.DisableCachingByDefault;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@DisableCachingByDefault(because = "Tracks project-local source roots and replacement rules")
public class SourceCopyTask extends AbstractSourceCopyTask {
    private DelayedFile output;

    public SourceCopyTask() {
        // A closure or mutable object may change at execution time; preserve the old behavior.
        getOutputs().upToDateWhen(task -> replacements.values().stream().allMatch(SourceCopyTask::isFixedReplacement));
    }

    private static boolean isFixedReplacement(Object value) {
        return value == null || value instanceof String || value instanceof Boolean
                || value instanceof Integer || value instanceof Long;
    }

    @Input
    public List<String> getReplacementFingerprint() {
        List<String> values = new ArrayList<>();
        for (Map.Entry<String, Object> replacement : replacements.entrySet()) {
            if (replacement.getKey() != null && replacement.getValue() != null) {
                values.add(replacement.getKey());
                Object value = replacement.getValue();
                values.add(isFixedReplacement(value) ? value.toString() : "<dynamic>");
            }
        }
        return values;
    }

    @Input
    public List<String> getSourceRootOrder() {
        List<String> roots = new ArrayList<>();
        // Duplicate relative filenames are resolved in source-directory iteration order.
        for (DirectoryTree tree : source.getSrcDirTrees()) {
            roots.add(tree.getDir().getAbsolutePath());
        }
        return roots;
    }

    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    public FileCollection getCopyInputs() {
        PatternSet patterns = new PatternSet();
        patterns.setIncludes(source.getIncludes());
        patterns.setExcludes(source.getExcludes());
        return getProject().files(source.getSrcDirTrees().stream()
                .map(tree -> getProject().fileTree(tree.getDir()).matching(source.getFilter()).matching(patterns))
                .toArray()).builtBy(source.getBuildDependencies());
    }

    @Override @Internal
    public FileCollection getSource() {
        return super.getSource();
    }

    @Override @Internal
    public HashMap<String, Object> getReplacements() {
        return super.getReplacements();
    }

    @Override @Input
    public ArrayList<String> getIncludes() {
        return super.getIncludes();
    }

    @Override @OutputDirectory
    public File getOutput() {
        return output.call();
    }

    public void setOutput(DelayedFile output) {
        this.output = output;
    }
}
