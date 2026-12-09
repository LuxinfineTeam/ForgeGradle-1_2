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
package team.luxinfine.forge.mc1_12.user.patcherUser.forge;

import static team.luxinfine.forge.mc1_12.common.Constants.CONFIG_MAPPINGS;
import static team.luxinfine.forge.mc1_12.common.Constants.CONFIG_MCP_DATA;
import static team.luxinfine.forge.mc1_12.common.Constants.REPLACE_MC_VERSION;
import static team.luxinfine.forge.mc1_12.user.patcherUser.PatcherUserConstants.AT_USERDEV;
import static team.luxinfine.forge.mc1_12.user.patcherUser.PatcherUserConstants.CONFIG_USERDEV;
import static team.luxinfine.forge.mc1_12.user.patcherUser.PatcherUserConstants.JSON_USERDEV;
import static team.luxinfine.forge.mc1_12.user.patcherUser.PatcherUserConstants.TASK_PATCH;
import static team.luxinfine.forge.mc1_12.user.UserConstants.TASK_REOBF;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import org.gradle.api.Action;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.Task;
import org.gradle.api.artifacts.Configuration;
import org.gradle.api.artifacts.repositories.MavenArtifactRepository;
import org.gradle.api.file.FileCollection;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.SourceSetContainer;
import org.gradle.api.tasks.bundling.Jar;

import com.google.common.base.Strings;
import team.luxinfine.forge.mc1_12.common.Constants;
import team.luxinfine.forge.mc1_12.tasks.AbstractEditJarTask;
import team.luxinfine.forge.mc1_12.tasks.CreateStartTask;
import team.luxinfine.forge.mc1_12.tasks.DeobfuscateJar;
import team.luxinfine.forge.mc1_12.tasks.fernflower.ApplyFernFlowerTask;
import team.luxinfine.forge.mc1_12.user.ReobfMappingType;
import team.luxinfine.forge.mc1_12.user.ReobfTaskFactory.ReobfTaskWrapper;
import team.luxinfine.forge.mc1_12.user.TaskRecompileMc;
import team.luxinfine.forge.mc1_12.user.TaskSingleReobf;
import team.luxinfine.forge.mc1_12.user.UserConstants;
import team.luxinfine.forge.mc1_12.user.patcherUser.PatcherUserBasePlugin;
import net.minecraftforge.gradle.GradleConfigurationException;
import net.minecraftforge.gradle.TemporaryFiles;
import net.minecraftforge.gradle.tasks.ApplyAccessTransformersToSourcesTask;
import team.luxinfine.forge.mc1_12.util.caching.MavenForgeWorkspace;
import team.luxinfine.forge.mc1_12.util.caching.MavenForgeWorkspace.Entry;
import team.luxinfine.forge.mc1_12.util.caching.WorkspaceJarCache;
import team.luxinfine.forge.mc1_12.util.json.JsonFactory;
import team.luxinfine.forge.mc1_12.util.json.fgversion.FGVersion;
import team.luxinfine.forge.mc1_12.util.json.fgversion.FGVersionWrapper;

public class ForgePlugin extends PatcherUserBasePlugin<ForgeExtension>
{
    private Task publishWorkspace;
    private File localWorkspaceJar;
    private boolean sharedBaseExists;
    private String publishedVersion;

    @SuppressWarnings({ "unchecked", "rawtypes" })
    @Override
    protected void applyUserPlugin()
    {
        super.applyUserPlugin();

        // setup reobf
        {
            TaskSingleReobf reobf = (TaskSingleReobf) project.getTasks().getByName(TASK_REOBF);
            reobf.addPreTransformer(new McVersionTransformer(delayedString(REPLACE_MC_VERSION)));
        }

        // add coremod loading hack to gradle start
        {
            CreateStartTask makeStart = ((CreateStartTask)project.getTasks().getByName(UserConstants.TASK_MAKE_START));
            for (String res : Constants.GRADLE_START_FML_RES)
            {
                makeStart.addResource(res);
            }
            makeStart.addExtraLine("net.minecraftforge.gradle.GradleForgeHacks.searchCoremods(this);");
        }

        // configure eclipse task to do extra stuff.
        project.getTasks().getByName("eclipse").doLast(new Action() {

            @Override
            public void execute(Object arg0)
            {
                // find the file
                File f = new File("eclipse/.metadata/.plugins/org.eclipse.core.resources/.projects");

                if (!f.exists()) // folder doesnt exist
                {
                    return;
                }

                File[] files = f.listFiles();
                if (files.length < 1) // empty folder
                    return;

                f = new File(files[0], ".location");

                if (f.exists()) // if .location exists
                {
                    String projectDir = "URI//" + project.getProjectDir().toURI().toString();
                    try
                    {
                        byte[] LOCATION_BEFORE = new byte[] { 0x40, (byte) 0xB1, (byte) 0x8B, (byte) 0x81, 0x23, (byte) 0xBC, 0x00, 0x14, 0x1A, 0x25, (byte) 0x96, (byte) 0xE7, (byte) 0xA3, (byte) 0x93, (byte) 0xBE, 0x1E };
                        byte[] LOCATION_AFTER = new byte[] { 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, (byte) 0xC0, 0x58, (byte) 0xFB, (byte) 0xF3, 0x23, (byte) 0xBC, 0x00, 0x14, 0x1A, 0x51, (byte) 0xF3, (byte) 0x8C, 0x7B, (byte) 0xBB, 0x77, (byte) 0xC6 };

                        try (FileOutputStream fos = new FileOutputStream(f))
                        {
                            fos.write(LOCATION_BEFORE);//Unknown but w/e
                            fos.write((byte) ((projectDir.length() & 0xFF) >> 8));
                            fos.write((byte) ((projectDir.length() & 0xFF) >> 0));
                            fos.write(projectDir.getBytes());
                            fos.write(LOCATION_AFTER);//Unknown but w/e
                        }
                    }
                    catch (IOException e)
                    {
                        e.printStackTrace();
                    }
                }
            }
        });
    }

    @Override
    protected void setupReobf(ReobfTaskWrapper reobf)
    {
        super.setupReobf(reobf);
        reobf.setMappingType(ReobfMappingType.SEARGE);
    }

    @Override
    protected void afterEvaluate()
    {
        ForgeExtension ext = getExtension();
        if (Strings.isNullOrEmpty(ext.getForgeVersion()))
        {
            throw new GradleConfigurationException("You must set the Forge version!");
        }

        // Keep writes project-local, then share immutable, content-addressed artifacts.
        boolean shareWorkspace = "1.12.2".equals(ext.getVersion());
        if (shareWorkspace) useLocalCache = true;

        super.afterEvaluate();

        if (shareWorkspace) configureLayeredWorkspace(ext);

        // add manifest things
        {
            Jar jarTask = (Jar) project.getTasks().getByName("jar");

            if (!Strings.isNullOrEmpty(ext.getCoreMod()))
            {
                jarTask.getManifest().getAttributes().put("FMLCorePlugin", ext.getCoreMod());
            }
        }
    }

    @Override
    protected boolean initializesUserdevDuringConfiguration()
    {
        return "1.12.2".equals(getExtension().getVersion());
    }

    @Override
    protected void configureUserdevVersion()
    {
        if (!initializesUserdevDuringConfiguration())
        {
            super.configureUserdevVersion();
            return;
        }

        // Register the complete classpath before Gradle wires the task graph. On a
        // cold cache, waiting for extractUserdev leaves ForgeFlower without Guava
        // and the other libraries needed to reproduce the sources the MCP patches use.
        File extracted = delayedFile(JSON_USERDEV).call();
        if (extracted.isFile())
        {
            parseAndStoreVersion(extracted, prepareVanillaVersionMetadata().getParentFile());
            return;
        }

        // Queue this at the end of project evaluation: repository filters must be
        // installed first, and resolving the archive still requires the project lock.
        project.afterEvaluate(evaluated -> configureUserdevFromArchive());
    }

    private void configureUserdevFromArchive()
    {
        File vanilla = prepareVanillaVersionMetadata();
        for (File archive : project.getConfigurations().getByName(CONFIG_USERDEV).getFiles())
        {
            try (ZipFile zip = new ZipFile(archive))
            {
                ZipEntry entry = zip.getEntry("dev.json");
                if (entry == null) continue;
                try (Reader reader = new InputStreamReader(zip.getInputStream(entry), StandardCharsets.UTF_8))
                {
                    configureMinecraftVersion(JsonFactory.loadVersion(reader, getExtension().getVersion(),
                            vanilla.getParentFile()));
                    return;
                }
            }
            catch (IOException e)
            {
                throw new GradleException("Could not read Forge userdev metadata from " + archive, e);
            }
        }
        throw new GradleException("Forge userdev does not contain dev.json for " + getApiVersion(getExtension()));
    }

    private void configureLayeredWorkspace(ForgeExtension ext)
    {
        DeobfuscateJar deobf = (DeobfuscateJar) project.getTasks().getByName(UserConstants.TASK_DEOBF);
        DeobfuscateJar bin = (DeobfuscateJar) project.getTasks().getByName(UserConstants.TASK_DEOBF_BIN);
        File forgeAt = delayedFile(AT_USERDEV).call();
        FileCollection accessTransformers = deobf.getAts();
        deobf.replaceAccessTransformers(Collections.singletonList(forgeAt));

        FileCollection markerInputs = project.files(
                project.getConfigurations().getByName(CONFIG_USERDEV),
                project.getConfigurations().getByName(CONFIG_MCP_DATA),
                project.getConfigurations().getByName(CONFIG_MAPPINGS));
        WorkspaceJarCache cache = new WorkspaceJarCache(cacheFile("fg23-workspace"), markerInputs, deobf.getAts());
        ApplyFernFlowerTask decompiler = (ApplyFernFlowerTask) project.getTasks().getByName(UserConstants.TASK_DECOMPILE);
        decompiler.setWorkspaceCache(cache);
        TaskRecompileMc recompile = (TaskRecompileMc) project.getTasks().getByName(UserConstants.TASK_RECOMPILE);
        MavenArtifactRepository local = project.getRepositories().mavenLocal(repo ->
        {
            repo.setName("ForgeGradle112MavenLocal");
            repo.content(filter -> filter.includeVersionByRegex(
                    MavenForgeWorkspace.GROUP.replace(".", "[.]"), MavenForgeWorkspace.MODULE,
                    MavenForgeWorkspace.VERSION_PATTERN));
        });
        project.getRepositories().exclusiveContent(filter ->
        {
            filter.forRepositories(local);
            filter.filter(content -> content.includeVersionByRegex(
                    MavenForgeWorkspace.GROUP.replace(".", "[.]"), MavenForgeWorkspace.MODULE,
                    MavenForgeWorkspace.VERSION_PATTERN));
        });
        MavenForgeWorkspace workspace = new MavenForgeWorkspace(new File(local.getUrl()), getApiVersion(ext), cache);

        List<File> vanilla = Arrays.asList(delayedFile(Constants.JAR_CLIENT_FRESH).call(),
                delayedFile(Constants.JAR_SERVER_FRESH).call());
        Callable<Entry> computeBase = () ->
        {
            List<File> gameFiles = new ArrayList<>(vanilla);
            if (recompile.getInResources() != null) gameFiles.add(recompile.getInResources());
            return workspace.base(gameFiles, project.files(project.getConfigurations().getByName(recompile.getClasspath()),
                    decompiler.getClasspath(), decompiler.getForkedClasspath()));
        };

        // Don't resolve Minecraft's dependencies before userdev's version JSON has supplied them.
        boolean rerun = project.getGradle().getStartParameter().isRerunTasks();
        Entry knownBase = null;
        if (!rerun && delayedFile(JSON_USERDEV).call().isFile() && vanilla.stream().allMatch(File::isFile))
        {
            try
            {
                Entry candidate = computeBase.call();
                if (candidate.isComplete())
                {
                    knownBase = candidate;
                    Entry selected = workspace.overlay(candidate, projectAts(accessTransformers, forgeAt));
                    if (selected == candidate || selected.isComplete()) publishedVersion = selected.version;
                }
            }
            catch (Exception e)
            {
                project.getLogger().info("Forge 1.12.2 workspace not available yet: {}", e.getMessage());
            }
        }
        final Entry cachedBase = knownBase;
        sharedBaseExists = cachedBase != null;

        File baseOutput = recompile.getOutJar();
        localWorkspaceJar = new File(baseOutput.getParentFile(), baseOutput.getName().replace(".jar", "-with-at.jar"));
        publishWorkspace = makeTask("publishForgeWorkspace", DefaultTask.class);
        if (!sharedBaseExists) publishWorkspace.dependsOn(recompile);
        // Keep SRG files and MCP CSVs ready even when the decompile pipeline is not in the task graph.
        publishWorkspace.dependsOn(Constants.TASK_GENERATE_SRGS);
        publishWorkspace.dependsOn(accessTransformers.getBuildDependencies());
        publishWorkspace.doLast(task ->
        {
            try
            {
                Entry base = cachedBase != null ? cachedBase : computeBase.call();
                if (cachedBase == null && !base.isComplete())
                {
                    base.publish(baseOutput.toPath(), recompile.getInSources().toPath());
                    task.getLogger().lifecycle("Published clean Forge 1.12.2 workspace: {}", base.version);
                }
                else
                {
                    task.getLogger().lifecycle("Forge 1.12.2 base workspace cache hit: {}", base.version);
                }

                Set<File> rules = projectAts(accessTransformers, forgeAt);
                Entry selected = workspace.overlay(base, rules);
                // This exact artifact was already CRC-checked while configuring this build.
                // Recheck existence in case a user removed files while Gradle was running.
                boolean alreadyValidated = selected.version.equals(publishedVersion) && selected.isPresent();
                if (selected != base && !alreadyValidated && !selected.isComplete())
                {
                    try (TemporaryFiles scratch = new TemporaryFiles(task.getTemporaryDir()))
                    {
                        File classes = scratch.create("classes-", ".jar");
                        File sources = scratch.create("sources-", ".jar");
                        DeobfuscateJar.applyWorkspaceAccess(task.getLogger(), base.classes.toFile(), classes,
                                rules, bin.getMethodCsv(), bin.getFieldCsv(), deobf.isFailOnAtError());
                        ApplyAccessTransformersToSourcesTask.rewrite(task, base.sources.toFile(),
                                base.classes.toFile(), classes, sources);
                        selected.publish(classes.toPath(), sources.toPath());
                    }
                    task.getLogger().lifecycle("Published Forge 1.12.2 AT overlay: {}", selected.version);
                }
                else if (selected != base)
                {
                    task.getLogger().lifecycle("Forge 1.12.2 AT overlay cache hit: {}", selected.version);
                }
                // Only the first setup graph still has a file dependency. In a warm graph
                // consumers already use the Maven coordinate, so discard the old alias.
                if (publishedVersion == null)
                    WorkspaceJarCache.linkOrCopyAtomically(selected.classes, localWorkspaceJar.toPath());
                else
                    removeProjectWorkspaceFile(localWorkspaceJar);

                // All further consumers use the published classes/sources (or the alias).
                // Explicit requests for intermediate tasks may still need their own output.
                cleanupWorkspaceIntermediates(task, deobf, decompiler, recompile);
            }
            catch (IOException e)
            {
                throw new UncheckedIOException("Could not prepare the Forge 1.12.2 workspace", e);
            }
            catch (Exception e)
            {
                throw new GradleException("Could not prepare the Forge 1.12.2 workspace", e);
            }
        });

        Task setup = project.getTasks().getByName(UserConstants.TASK_SETUP_DECOMP);
        List<Object> deps = new ArrayList<>(setup.getDependsOn());
        deps.remove(recompile);
        deps.add(publishWorkspace);
        setup.setDependsOn(deps);
    }

    private void cleanupWorkspaceIntermediates(Task publisher, DeobfuscateJar deobf,
            ApplyFernFlowerTask decompiler, TaskRecompileMc recompile) throws IOException
    {
        String[] sourceStages = {UserConstants.TASK_POST_DECOMP, TASK_PATCH, UserConstants.TASK_REMAP};
        Set<String> pipeline = new LinkedHashSet<>(Arrays.asList(sourceStages));
        pipeline.addAll(Arrays.asList(UserConstants.TASK_DEOBF, UserConstants.TASK_DECOMPILE,
                UserConstants.TASK_RECOMPILE));
        for (String request : project.getGradle().getStartParameter().getTaskNames())
        {
            String name = request.substring(request.lastIndexOf(':') + 1);
            if (pipeline.contains(name)) return;
        }
        File deobfOutput = deobf.getOutJar();
        removeProjectWorkspaceFile(deobfOutput);
        removeProjectWorkspaceFile(decompiler.getOutJar());
        for (String stage : sourceStages)
        {
            AbstractEditJarTask task = (AbstractEditJarTask) project.getTasks().getByName(stage);
            removeProjectWorkspaceFile(task.getOutJar());
        }
        removeProjectWorkspaceFile(recompile.getOutJar());

        // These are exact task-owned paths left by older builds. Gradle can recreate the
        // directory on demand; keep it if it contains anything we do not own.
        File deobfTemp = deobf.getTemporaryDir();
        File decompilerTemp = decompiler.getTemporaryDir();
        File publisherTemp = publisher.getTemporaryDir();
        File recompileTemp = recompile.getTemporaryDir();
        Files.deleteIfExists(new File(deobfTemp, "deobfed.jar").toPath());
        Files.deleteIfExists(new File(deobfTemp, "transformed.json").toPath());
        Files.deleteIfExists(new File(decompilerTemp, deobfOutput.getName()).toPath());
        Files.deleteIfExists(new File(publisherTemp, "classes.jar").toPath());
        Files.deleteIfExists(new File(publisherTemp, "sources.jar").toPath());
        project.delete(new File(recompileTemp, "sources"), new File(recompileTemp, "compiled"));
        for (File directory : Arrays.asList(deobfTemp, decompilerTemp, publisherTemp, recompileTemp))
        {
            TemporaryFiles.pruneEmptyDirectory(directory);
        }
    }

    private void removeProjectWorkspaceFile(File file) throws IOException
    {
        Path path = file.toPath().toAbsolutePath().normalize();
        Path cache = delayedFile(Constants.DIR_LOCAL_CACHE).call().toPath().toAbsolutePath().normalize();
        // Never remove files from Gradle User Home, Maven Local, or custom task outputs.
        if (cache.equals(path.getParent()) && path.getFileName().toString().contains("-PROJECT("))
        {
            Files.deleteIfExists(path);
            Files.deleteIfExists(path.resolveSibling(path.getFileName() + ".md5"));
            TemporaryFiles.pruneEmptyDirectory(cache.toFile());
        }
    }

    private Set<File> projectAts(FileCollection all, File forgeAt) throws IOException
    {
        Set<File> files = new LinkedHashSet<>();
        File builtIn = forgeAt.getCanonicalFile();
        for (File file : all)
        {
            File canonical = file.getCanonicalFile();
            if (!canonical.equals(builtIn)) files.add(canonical);
        }
        return files;
    }

    @Override
    protected boolean hasSharedDevelopmentWorkspace()
    {
        return sharedBaseExists;
    }

    @Override
    protected void afterDecomp(boolean isDecomp, boolean useLocalCache, String mcConfig)
    {
        if (!"1.12.2".equals(getExtension().getVersion()))
        {
            super.afterDecomp(isDecomp, useLocalCache, mcConfig);
            return;
        }

        String published = publishedVersion;
        if (published != null)
        {
            project.getDependencies().add(mcConfig, MavenForgeWorkspace.GROUP + ":" + MavenForgeWorkspace.MODULE + ":" + published);
            // Give IDE Gradle import a module dependency in standard classpath configurations,
            // not just a path added to a source set. Do not expose it in the mod's published metadata.
            Configuration minecraft = project.getConfigurations().getByName(mcConfig);
            for (SourceSet set : project.getExtensions().getByType(SourceSetContainer.class))
            {
                project.getConfigurations().getByName(set.getCompileClasspathConfigurationName()).extendsFrom(minecraft);
                project.getConfigurations().getByName(set.getRuntimeClasspathConfigurationName()).extendsFrom(minecraft);
            }
        }
        else if (isDecomp)
        {
            // On the first setup the module does not exist when Gradle builds the task graph.
            project.getDependencies().add(mcConfig,
                    project.files(localWorkspaceJar).builtBy(publishWorkspace));
            project.getTasks().getByName("ideaModule").dependsOn(publishWorkspace);
        }
        else
        {
            DeobfuscateJar binary = (DeobfuscateJar) project.getTasks().getByName(UserConstants.TASK_DEOBF_BIN);
            project.getDependencies().add(mcConfig,
                    project.files((Callable<File>) binary::getOutJar).builtBy(binary));
        }
    }

    @Override
    protected void onVersionCheck(FGVersion version, FGVersionWrapper wrapper)
    {
        String forgeVersion = getExtension().getForgeVersion();

        // isolate build number
        int index = forgeVersion.indexOf('-');
        if (index >= 0)
            forgeVersion = forgeVersion.substring(0, index);
        index = forgeVersion.lastIndexOf('.');
        forgeVersion.substring(index + 1);

        int buildNum = Integer.parseInt(forgeVersion);

        int minBuild = version.ext.get("forgeMinBuild").getAsInt();
        int maxBuild = version.ext.get("forgeMaxBuild").getAsInt();

        if (buildNum < minBuild)
            throw new GradleConfigurationException("This version of ForgeGradle ("+getExtension().forgeGradleVersion+") does not support forge builds less than #"+minBuild);
        else if (buildNum > maxBuild)
            throw new GradleConfigurationException("This version of ForgeGradle ("+getExtension().forgeGradleVersion+") does not support forge builds greater than #"+maxBuild);
    }

    @Override
    public String getApiGroup(ForgeExtension ext)
    {
        return "net.minecraftforge";
    }

    @Override
    public String getApiName(ForgeExtension ext)
    {
        return "forge";
    }

    @Override
    public String getApiVersion(ForgeExtension ext)
    {
        return ext.getVersion() + "-" + ext.getForgeVersion();
    }

    @Override
    public String getUserdevClassifier(ForgeExtension ext)
    {
        return "userdev";
    }

    @Override
    public String getUserdevExtension(ForgeExtension ext)
    {
        return "jar";
    }

    @Override
    protected String getClientTweaker(ForgeExtension ext)
    {
        return getApiGroup(ext) + ".fml.common.launcher.FMLTweaker";
    }

    @Override
    protected String getServerTweaker(ForgeExtension ext)
    {
        return getApiGroup(ext) + ".fml.common.launcher.FMLServerTweaker";
    }

    @Override
    protected String getClientRunClass(ForgeExtension ext)
    {
        return "net.minecraft.launchwrapper.Launch";
    }

    @Override
    protected List<String> getClientRunArgs(ForgeExtension ext)
    {
        return ext.getResolvedClientRunArgs();
    }

    @Override
    protected String getServerRunClass(ForgeExtension ext)
    {
        return getClientRunClass(ext);
    }

    @Override
    protected List<String> getServerRunArgs(ForgeExtension ext)
    {
        return ext.getResolvedServerRunArgs();
    }

    @Override
    protected List<String> getClientJvmArgs(ForgeExtension ext)
    {
        List<String> out = ext.getResolvedClientJvmArgs();
        if (!Strings.isNullOrEmpty(ext.getCoreMod()))
        {
            out.add("-Dfml.coreMods.load=" + ext.getCoreMod());
        }
        return out;
    }

    @Override
    protected List<String> getServerJvmArgs(ForgeExtension ext)
    {
        List<String> out = ext.getResolvedServerJvmArgs();
        if (!Strings.isNullOrEmpty(ext.getCoreMod()))
        {
            out.add("-Dfml.coreMods.load=" + ext.getCoreMod());
        }
        return out;
    }
}
