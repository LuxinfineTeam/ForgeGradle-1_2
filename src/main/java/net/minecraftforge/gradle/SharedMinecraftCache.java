package net.minecraftforge.gradle;

import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.invocation.Gradle;

import java.io.IOException;
import java.util.IdentityHashMap;
import java.util.Map;

/** Owns the mutable Minecraft cache for one Gradle invocation. */
public final class SharedMinecraftCache {
    private static final Map<Gradle, SharedMinecraftCacheLock> LEGACY_LOCKS = new IdentityHashMap<>();

    private SharedMinecraftCache() {}

    public static void protect(Project project) {
        Gradle owner = project.getGradle();
        while (owner.getParent() != null) owner = owner.getParent();

        // Old Gradle does not have task resource requirements. Use its build listener
        // and reject parallel project execution rather than leave tasks unprotected.
        if (GradleVersionUtils.isBefore("6.1")) {
            protectLegacy(project, owner);
        } else {
            SharedMinecraftCacheService.protect(project, owner);
        }
    }

    @SuppressWarnings("deprecation")
    private static void protectLegacy(Project project, Gradle owner) {
        if (project.getGradle() != owner || !owner.getIncludedBuilds().isEmpty()) {
            throw new GradleException("ForgeGradle needs Gradle 6.1 or later for safe cache access in composite builds");
        }
        if (owner.getStartParameter().isParallelProjectExecutionEnabled()) {
            throw new GradleException("ForgeGradle requires --no-parallel for safe cache access on Gradle older than 6.1");
        }

        SharedMinecraftCacheLock lock;
        synchronized (LEGACY_LOCKS) {
            lock = LEGACY_LOCKS.get(owner);
            if (lock == null) {
                lock = new SharedMinecraftCacheLock();
                LEGACY_LOCKS.put(owner, lock);
                owner.buildFinished(result -> closeLegacy(owner));
            }
        }
        lock.acquire(project.getGradle().getGradleUserHomeDir());
    }

    private static void closeLegacy(Gradle owner) {
        SharedMinecraftCacheLock lock;
        synchronized (LEGACY_LOCKS) {
            lock = LEGACY_LOCKS.remove(owner);
        }
        if (lock != null) {
            try {
                lock.close();
            } catch (IOException e) {
                throw new GradleException("Could not release the ForgeGradle Minecraft cache lock", e);
            }
        }
    }
}
