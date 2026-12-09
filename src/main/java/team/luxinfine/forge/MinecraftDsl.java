package team.luxinfine.forge;

import groovy.lang.MissingMethodException;
import groovy.lang.MissingPropertyException;
import net.minecraftforge.gradle.user.patch.UserPatchExtension;
import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.codehaus.groovy.runtime.InvokerHelper;
import team.luxinfine.forge.mc1_12.user.patcherUser.forge.ForgeExtension;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/** Owns the public DSL while the chosen Forge engine keeps its original typed extension. */
public class MinecraftDsl {
    private static final String BACKEND_EXTENSION = "forgeMinecraftBackend";
    private static final Set<String> BACKEND_METHODS = backendMethods();
    private final Project project;
    private final List<Consumer<Object>> pending = new ArrayList<>();
    private String backendId;
    private Object delegate;

    public MinecraftDsl(Project project) {
        this.project = project;
    }

    private static Set<String> backendMethods() {
        Set<String> names = new HashSet<>();
        for (Class<?> type : new Class<?>[] { UserPatchExtension.class, ForgeExtension.class }) {
            for (Method method : type.getMethods()) {
                names.add(method.getName());
            }
        }
        return names;
    }

    public static boolean isPending(Project project) {
        MinecraftDsl dsl = project.getExtensions().findByType(MinecraftDsl.class);
        return dsl != null && dsl.delegate == null;
    }

    public static String backendExtensionName(Project project, String originalName) {
        return project.getExtensions().findByType(MinecraftDsl.class) == null ? originalName : BACKEND_EXTENSION;
    }

    public void setVersion(String version) {
        select("version", version);
    }

    public void version(String version) {
        setVersion(version);
    }

    public Object getVersion() {
        return propertyMissing("version");
    }

    public void setForgeVersion(String version) {
        select("forgeVersion", version);
    }

    public void forgeVersion(String version) {
        setForgeVersion(version);
    }

    public Object getForgeVersion() {
        return propertyMissing("forgeVersion");
    }

    private void select(String property, String version) {
        String requested = HybridForgePlugin.backendFor(version);
        if (delegate == null) {
            backendId = requested;
            project.getPluginManager().apply(backendId);
            delegate = project.getExtensions().getByName(BACKEND_EXTENSION);
            // Preserve writes/methods before version, e.g. mappings or replace, without rerunning the block.
            for (Consumer<Object> operation : pending) {
                operation.accept(delegate);
            }
            pending.clear();
        } else if (!backendId.equals(requested)) {
            throw new GradleException("The minecraft block cannot switch ForgeGradle engines after setting the version.");
        }
        InvokerHelper.setProperty(delegate, property, version);
    }

    public Object propertyMissing(String name) {
        if (delegate == null) {
            // Let Gradle resolve names from the build script (project, sourceSets, etc.).
            throw new MissingPropertyException(name, MinecraftDsl.class);
        }
        return InvokerHelper.getProperty(delegate, name);
    }

    public void propertyMissing(String name, Object value) {
        if (delegate == null) {
            String setter = "set" + Character.toUpperCase(name.charAt(0)) + name.substring(1);
            if (!BACKEND_METHODS.contains(setter)) {
                throw new MissingPropertyException(name, MinecraftDsl.class);
            }
            pending.add(target -> InvokerHelper.setProperty(target, name, value));
        } else {
            InvokerHelper.setProperty(delegate, name, value);
        }
    }

    public Object methodMissing(String name, Object arguments) {
        if (delegate == null) {
            if (!BACKEND_METHODS.contains(name)) {
                throw new MissingMethodException(name, MinecraftDsl.class,
                        arguments instanceof Object[] ? (Object[]) arguments : new Object[] { arguments });
            }
            pending.add(target -> InvokerHelper.invokeMethod(target, name, arguments));
            return null;
        }
        return InvokerHelper.invokeMethod(delegate, name, arguments);
    }
}
