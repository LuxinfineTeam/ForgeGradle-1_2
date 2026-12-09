package team.luxinfine.forge.mc1_12.tasks;

import org.gradle.api.Project;
import org.gradle.api.file.FileTreeElement;
import org.gradle.api.specs.Spec;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class ArchiveCacheInputTest {
    @Rule
    public TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void normalFiltersUseArchiveInputsAndCustomFiltersRetainEntrySnapshots() throws IOException {
        File projectDir = temporary.getRoot();
        Project project = ProjectBuilder.builder().withProjectDir(projectDir).build();
        File archive = new File(projectDir, "input.zip");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(archive.toPath()))) {
            zip.putNextEntry(new ZipEntry("some.txt"));
            zip.write(1);
            zip.closeEntry();
        }

        project.getConfigurations().create("inputArchive");
        project.getDependencies().add("inputArchive", project.files(archive));
        ExtractConfigTask extract = project.getTasks().create("extract", ExtractConfigTask.class);
        extract.setConfig("inputArchive");
        SplitJarTask split = project.getTasks().create("split", SplitJarTask.class);
        split.setInJar(archive);
        assertEquals(archive, extract.getConfigFiles().getSingleFile());
        assertEquals(archive, split.getInJar());

        String extractFilters = extract.getArchiveFilterKey();
        String splitFilters = split.getArchiveFilterKey();
        extract.exclude("META-INF/**");
        split.exclude("META-INF/**");
        assertNotEquals(extractFilters, extract.getArchiveFilterKey());
        assertNotEquals(splitFilters, split.getArchiveFilterKey());
        assertTrue(extract.getInputFiles().get().isEmpty());
        assertTrue(split.getInputFiles().get().isEmpty());

        Spec<FileTreeElement> customFilter = entry -> entry.getName().endsWith(".txt");
        extract.include(customFilter);
        split.include(customFilter);
        assertEquals("some.txt", extract.getInputFiles().get().getSingleFile().getName());
        assertEquals("some.txt", split.getInputFiles().get().getSingleFile().getName());
    }
}
