package team.luxinfine.forge;

import net.minecraftforge.gradle.user.patch.UserPatchExtension;
import org.gradle.api.GradleException;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import team.luxinfine.forge.mc1_12.user.patcherUser.forge.ForgeExtension;

/** Selects a single engine from either an early override or the Minecraft DSL. */
public final class HybridForgePlugin implements Plugin<Project> {
    @Override
    public void apply(Project project) {
        String forge = project.getProviders().gradleProperty("forgeVersion").getOrElse("").trim();
        if (forge.isEmpty()) {
            if (project.getExtensions().findByName("minecraft") != null) {
                return;
            }
            // Standard Java DSL remains usable before the minecraft block.
            project.getPluginManager().apply("java");
            project.getPluginManager().apply("idea");
            project.getExtensions().create("minecraft", MinecraftDsl.class, project);
            project.afterEvaluate(ignored -> {
                if (project.getState().getFailure() == null && MinecraftDsl.isPending(project)) {
                    throw new GradleException("Set minecraft.version to a full Forge coordinate.");
                }
            });
            return;
        }
        String id = backendFor(forge);
        if ((id.equals("forge") && project.getPluginManager().hasPlugin("net.minecraftforge.gradle.forge"))
                || (!id.equals("forge") && project.getPluginManager().hasPlugin("forge"))) {
            throw new GradleException("forgeVersion conflicts with the ForgeGradle plugin already applied.");
        }
        project.getPluginManager().apply(id);
        if (id.equals("forge")) {
            project.getExtensions().getByType(UserPatchExtension.class).setVersion(forge);
        } else {
            project.getExtensions().getByType(ForgeExtension.class).setVersion(forge);
        }
    }

    static String backendFor(String forge) {
        String coordinate = forge == null ? "" : forge.trim();
        if (coordinate.startsWith("1.7.10-")) {
            return "forge";
        }
        if (coordinate.startsWith("1.12.2-")) {
            return "net.minecraftforge.gradle.forge";
        }
        throw new GradleException("Unsupported Forge version '" + forge + "'. Set minecraft.version to a full "
                + "Forge coordinate, e.g. 1.7.10-10.13.4.1614-1.7.10 or 1.12.2-14.23.5.2847.");
    }
}
