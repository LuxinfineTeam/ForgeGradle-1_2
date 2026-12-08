package team.luxinfine.forge;

import net.minecraftforge.gradle.user.patch.UserPatchExtension;
import org.gradle.api.GradleException;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import team.luxinfine.forge.mc1_12.user.patcherUser.forge.ForgeExtension;

/** Selects a single engine during plugin application, before the minecraft DSL runs. */
public final class HybridForgePlugin implements Plugin<Project> {
    @Override
    public void apply(Project project) {
        String forge = project.getProviders().gradleProperty("forgeVersion").getOrElse("").trim();
        if (forge.startsWith("1.7.10-")) {
            project.getPluginManager().apply("forge");
            project.getExtensions().getByType(UserPatchExtension.class).setVersion(forge);
        } else if (forge.startsWith("1.12.2-")) {
            if (project.getPluginManager().hasPlugin("forge")) {
                throw new GradleException("Forge 1.12.2 cannot be used with the Forge 1.7.10 plugin ID 'forge'.");
            }
            project.getPluginManager().apply("net.minecraftforge.gradle.forge");
            project.getExtensions().getByType(ForgeExtension.class).setVersion(forge);
        } else {
            throw new GradleException("Set forgeVersion in gradle.properties to a full Forge coordinate, e.g. "
                    + "1.7.10-10.13.4.1614-1.7.10 or 1.12.2-14.23.5.2847.");
        }
    }

}
