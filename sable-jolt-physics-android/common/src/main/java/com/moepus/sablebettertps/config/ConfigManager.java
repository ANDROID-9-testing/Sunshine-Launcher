package com.moepus.sablebettertps.config;

/**
 * Simplified config for the Android/Jolt merged build.
 * NightConfig/FMLPaths are not available in this environment, so we use safe defaults.
 */
public final class ConfigManager {
    private static final SableBetterTpsConfig DEFAULTS = new SableBetterTpsConfig(
            false, // nativeRapier: not used (Jolt backend)
            true,  // storageEngine
            true,  // lifecycleGuard
            true,  // trackingSync
            true,  // entityCollision
            256    // dependencyTicketCap
    );

    private ConfigManager() {}

    public static SableBetterTpsConfig get() {
        return DEFAULTS;
    }
}
