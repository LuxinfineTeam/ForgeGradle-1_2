package net.minecraftforge.gradle;

import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.Task;
import org.gradle.api.execution.TaskExecutionListener;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.invocation.Gradle;
import org.gradle.api.provider.Provider;
import org.gradle.api.services.BuildService;
import org.gradle.api.services.BuildServiceParameters;
import org.gradle.api.tasks.TaskState;

import java.io.IOException;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Semaphore;

public abstract class SharedMinecraftCacheService implements BuildService<SharedMinecraftCacheService.Parameters>, AutoCloseable {
    public interface Parameters extends BuildServiceParameters {
        DirectoryProperty getGradleUserHome();
    }

    private static final String CACHE_PROJECT = "forgeGradleUsesSharedMinecraftCache";

    private final SharedMinecraftCacheLock lock = new SharedMinecraftCacheLock();
    private final Semaphore compositeTasks = new Semaphore(1, true);
    private final Set<Gradle> listening = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<Task> running = ConcurrentHashMap.newKeySet();

    static void protect(Project project, Gradle owner) {
        Provider<SharedMinecraftCacheService> service = owner.getSharedServices().registerIfAbsent(
                "forgeGradleSharedMinecraftCache", SharedMinecraftCacheService.class, spec -> {
                    spec.getParameters().getGradleUserHome().set(owner.getGradleUserHomeDir());
                    spec.getMaxParallelUsages().set(1);
                });
        // Both configuration and tasks read the cache. Task doFirst/doLast would
        // miss configuration and Gradle's input snapshotting.
        SharedMinecraftCacheService cache = service.get();
        cache.acquire();
        project.getExtensions().getExtraProperties().set(CACHE_PROJECT, true);
        if (owner != project.getGradle() || !owner.getIncludedBuilds().isEmpty()) {
            cache.guardCompositeTasks(project.getGradle());
        }
        project.getTasks().configureEach(task -> {
            task.usesService(service);
            if (!GradleVersionUtils.isBefore("7.4")) {
                task.notCompatibleWithConfigurationCache("ForgeGradle acquires its shared cache lock during configuration");
            }
        });
    }

    // Gradle enforces maxParallelUsages inside one build, not across the task
    // executors of a composite. Share a permit across those executors as well.
    @SuppressWarnings("deprecation")
    private synchronized void guardCompositeTasks(Gradle gradle) {
        if (!listening.add(gradle)) return;
        gradle.getTaskGraph().addTaskExecutionListener(new TaskExecutionListener() {
            @Override
            public void beforeExecute(Task task) {
                Project project = task.getProject();
                if (project.getGradle() != gradle || !project.getExtensions().getExtraProperties().has(CACHE_PROJECT)) return;
                try {
                    compositeTasks.acquire();
                    running.add(task);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new GradleException("Interrupted waiting for another ForgeGradle task", e);
                }
            }

            @Override
            public void afterExecute(Task task, TaskState state) {
                if (running.remove(task)) compositeTasks.release();
            }
        });
    }

    private void acquire() {
        lock.acquire(getParameters().getGradleUserHome().get().getAsFile());
    }

    @Override
    public void close() throws IOException {
        lock.close();
    }
}
