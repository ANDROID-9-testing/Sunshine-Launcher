package com.moepus.sablebettertps.tracking;

import com.moepus.sablebettertps.config.ConfigManager;
import net.minecraft.server.level.ServerPlayer;

/**
 * Tracking sync hooks from SableBetterTPS.
 * Platform event wiring (NeoForge/Fabric) is omitted in this merged common build; methods can be called by platform hooks.
 */
public final class TrackingSyncEventHandler {
    private TrackingSyncEventHandler() {}

    public static void onChangedDimension(ServerPlayer player, net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> from) {
        if (!ConfigManager.get().trackingSync()) return;
        var oldLevel = player.serverLevel().getServer().getLevel(from);
        if (oldLevel != null && oldLevel != player.serverLevel()) {
            PlayerTrackingPurger.purgeInLevel(oldLevel, player.getUUID());
        }
    }

    public static void onRespawn(ServerPlayer player) {
        if (!ConfigManager.get().trackingSync()) return;
        var current = player.serverLevel();
        PlayerTrackingPurger.purgeOtherLevels(current.getServer(), current, player.getUUID());
    }

    public static void onLoggedOut(ServerPlayer player) {
        if (!ConfigManager.get().trackingSync()) return;
        PlayerTrackingPurger.purgeAcrossServer(player.serverLevel().getServer(), player.getUUID());
    }
}
