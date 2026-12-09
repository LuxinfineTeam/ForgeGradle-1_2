package net.minecraftforge.gradle.tasks.user;

import net.minecraftforge.gradle.delayed.DelayedFile;
import org.gradle.api.tasks.UntrackedTask;

import java.io.File;

@UntrackedTask(because = "Copies and processes source files")
public class SourceCopyTask extends AbstractSourceCopyTask {
    private DelayedFile output;

    @Override
    public File getOutput() {
        return output.call();
    }

    public void setOutput(DelayedFile output) {
        this.output = output;
    }
}
