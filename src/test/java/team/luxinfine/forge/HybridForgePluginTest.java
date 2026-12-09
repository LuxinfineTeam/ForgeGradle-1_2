package team.luxinfine.forge;

import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class HybridForgePluginTest {
    @Test
    public void selectsByFullMinecraftCoordinate() {
        assertEquals("forge", HybridForgePlugin.backendFor("1.7.10-10.13.4.1614-1.7.10"));
        assertEquals("net.minecraftforge.gradle.forge", HybridForgePlugin.backendFor(" 1.12.2-14.23.5.2847 "));
        assertThrows(GradleException.class, () -> HybridForgePlugin.backendFor("1.12.2"));
        assertThrows(GradleException.class, () -> HybridForgePlugin.backendFor("1.20.1-47.4.0"));
        assertThrows(GradleException.class, () -> HybridForgePlugin.backendFor(null));
    }

    @Test
    public void doesNotLoadEitherBackendUntilVersionIsKnown() {
        Project project = ProjectBuilder.builder().build();
        project.getPluginManager().apply(HybridForgePlugin.class);
        assertTrue(MinecraftDsl.isPending(project));
        assertTrue(project.getPluginManager().hasPlugin("java"));
        assertFalse(project.getPluginManager().hasPlugin("forge"));
        assertFalse(project.getPluginManager().hasPlugin("net.minecraftforge.gradle.forge"));
        MinecraftDsl dsl = project.getExtensions().getByType(MinecraftDsl.class);
        assertThrows(GradleException.class, () -> dsl.setVersion("invalid"));
        assertTrue(MinecraftDsl.isPending(project));
    }
}
