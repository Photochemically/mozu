package dev.expedition.bridge.portal;

import dev.expedition.bridge.ExpeditionBridge;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/**
 * Awards data-pack progression nodes from bridge-confirmed events.
 * Missing nodes are ignored (the progression pack is optional content), and awards are
 * idempotent: a completed node is never re-awarded, so repeated transit commits cannot
 * trigger duplicate grants or duplicate toasts.
 */
public final class ProgressionGrants {
    public static final ResourceLocation EARLY_EXPEDITION = ResourceLocation.parse("expedition:progression/early_expedition");
    public static final String EARLY_EXPEDITION_CRITERION = "entered";

    private ProgressionGrants() {}

    static boolean shouldAttempt(boolean nodeExists, boolean alreadyDone) {
        return nodeExists && !alreadyDone;
    }

    /** First successful managed exploration entry: non-gold destination transit that actually lands. */
    public static boolean grantEarlyExpedition(ServerPlayer player) {
        try {
            var advancement = player.server.getAdvancements().getAdvancement(EARLY_EXPEDITION);
            if (advancement == null) return false; // Progression pack not installed; a missing node is not an error.
            var progress = player.getAdvancements().getOrStartProgress(advancement);
            if (!shouldAttempt(true, progress.isDone())) return false;
            return player.getAdvancements().award(advancement, EARLY_EXPEDITION_CRITERION);
        } catch (Exception failure) {
            ExpeditionBridge.LOGGER.error("Cannot award {} for {}; node missing or award failed",
                    EARLY_EXPEDITION, player.getScoreboardName(), failure);
            return false;
        }
    }
}
