package net.minecraftforge.gradle;

import org.gradle.api.Project;
import org.gradle.api.Task;
import org.gradle.api.artifacts.repositories.FlatDirectoryArtifactRepository;
import org.gradle.api.artifacts.repositories.MavenArtifactRepository;
import org.gradle.api.tasks.JavaExec;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.bundling.Zip;
import org.gradle.jvm.toolchain.JavaLanguageVersion;
import org.gradle.jvm.toolchain.JavaToolchainService;
import org.gradle.testfixtures.ProjectBuilder;

import java.io.File;
import java.util.Collections;
import java.util.function.BooleanSupplier;

/** Shared Gradle integration; backend-specific task registration stays in each engine. */
public final class ForgeProjectSupport {
    private ForgeProjectSupport() {}

    public static void addMinecraftRepositories(Project project, String forgeUrl, String librariesUrl) {
        project.allprojects(child -> {
            // Some artifacts in the Forge repository are published without a POM.
            addMavenRepo(child, "forge", forgeUrl, false);
            child.getRepositories().mavenCentral();
            addMavenRepo(child, "minecraft", librariesUrl, true);
        });
    }

    public static MavenArtifactRepository addMavenRepo(Project project, String name, String url, boolean usePom) {
        return project.getRepositories().maven(repo -> {
            repo.setName(name);
            repo.setUrl(url);
            if (!usePom) {
                GradleVersionUtils.ifAfter("4.5", () -> repo.metadataSources(MavenArtifactRepository.MetadataSources::artifact));
            }
        });
    }

    public static FlatDirectoryArtifactRepository addFlatRepo(Project project, String name, Object... dirs) {
        return project.getRepositories().flatDir(repo -> {
            repo.setName(name);
            repo.dirs(dirs);
        });
    }

    public static <T extends Task> T createTask(Project project, String name, Class<T> type) {
        // Keep eager creation: legacy build scripts configure these tasks during apply.
        return project.getTasks().create(name, type);
    }

    public static Project buildProject(File buildFile, Project parent) {
        ProjectBuilder builder = ProjectBuilder.builder();
        if (buildFile == null) {
            builder.withProjectDir(new File("."));
        } else {
            File dir = buildFile.getParentFile();
            builder.withProjectDir(dir).withName(dir.getName());
        }
        if (parent != null) {
            builder.withParent(parent);
        }
        Project project = builder.build();
        if (buildFile != null) {
            project.apply(Collections.singletonMap("from", buildFile.getAbsolutePath()));
        }
        return project;
    }

    public static void applyExternalPlugin(Project project, String id) {
        project.apply(Collections.singletonMap("plugin", id));
    }

    public static void configureDevJar(Project project, BooleanSupplier makeDevJar) {
        SourceSet main = JavaExtensionHelper.getSourceSet(project).getByName(SourceSet.MAIN_SOURCE_SET_NAME);
        // Package the original class outputs, not the JAR that reobf rewrites.
        // Zip with a .jar extension avoids even an implicit manifest.
        Zip devJar = createTask(project, "devJar", Zip.class);
        devJar.setGroup("build");
        devJar.setDescription("Packages the compiled mod classes with development (MCP) names.");
        devJar.setIncludeEmptyDirs(false);
        devJar.from(main.getOutput().getClassesDirs());
        devJar.include("**/*.class");
        ArchiveTaskHelper.setClassifier(devJar, "dev");
        ArchiveTaskHelper.setExtension(devJar, "jar");

        project.afterEvaluate(ignored -> {
            Zip jar = (Zip) project.getTasks().getByName("jar");
            ArchiveTaskHelper.setBaseName(devJar, ArchiveTaskHelper.getBaseName(jar));
            ArchiveTaskHelper.setVersion(devJar, ArchiveTaskHelper.getVersion(jar));
            ArchiveTaskHelper.setAppendix(devJar, ArchiveTaskHelper.getAppendix(jar));
            ArchiveTaskHelper.setDestinationDir(devJar, ArchiveTaskHelper.getDestinationDir(jar));
            if (makeDevJar.getAsBoolean()) {
                project.getTasks().getByName("assemble").dependsOn(devJar);
            }
        });
    }

    public static void configureGameRun(Project project, JavaExec exec, String mainClass, boolean server) {
        try {
            JavaToolchainService toolchains = project.getExtensions().getByType(JavaToolchainService.class);
            exec.getJavaLauncher().set(
                    toolchains.launcherFor(spec -> spec.getLanguageVersion().set(JavaLanguageVersion.of(8))));
        } catch (Exception | LinkageError e) {
            project.getLogger().error("Could not configure the Java 8 launcher on Gradle {}", project.getGradle().getGradleVersion(), e);
        }
        JavaExecSpecHelper.setMainClass(exec, mainClass);
        exec.setStandardOutput(System.out);
        exec.setErrorOutput(System.err);
        if (server) {
            exec.setStandardInput(System.in);
        }
        exec.setGroup("ForgeGradle");
        exec.setDescription("Runs the Minecraft " + (server ? "server" : "client"));
        exec.dependsOn("makeStart");
    }
}
