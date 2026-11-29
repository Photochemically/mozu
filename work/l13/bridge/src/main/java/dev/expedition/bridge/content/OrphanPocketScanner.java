package dev.expedition.bridge.content;

import dev.expedition.bridge.ExpeditionBridge;
import dev.expedition.bridge.domain.OrphanPocketLedger;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import net.minecraft.server.MinecraftServer;
import org.dimdev.dimdoors.world.ModDimensions;
import org.dimdev.dimdoors.world.level.registry.DimensionalRegistry;
import org.dimdev.dimdoors.world.pocket.type.Pocket;
import java.util.ArrayList;
import java.util.UUID;

/**
 * Read-only reconciliation between DD's native pocket directory and the bridge journal, plus the
 * explicit, double-confirmed release of unreachable crash residue. Never runs automatically and
 * never removes a pocket that any journal references.
 */
public final class OrphanPocketScanner {
    private OrphanPocketScanner() {}

    /** Enumerates the dungeon pocket directory and classifies bridge-identity pockets. Server thread only. */
    public static OrphanPocketLedger.Result scan(MinecraftServer server) {
        if (!server.isSameThread()) throw new IllegalStateException("Pocket reconciliation off server thread");
        var refs = new ArrayList<OrphanPocketLedger.PocketRef>();
        for (var entry : DimensionalRegistry.getPocketDirectory(ModDimensions.DUNGEON).getPockets().entrySet()) {
            UUID identity = null;
            if (entry.getValue() instanceof Pocket pocket && pocket.hasAddon(PocketIdentity.ID)) {
                PocketIdentity addon = pocket.getAddon(PocketIdentity.ID);
                if (addon != null) identity = addon.portalId();
            }
            refs.add(new OrphanPocketLedger.PocketRef(entry.getKey(), identity));
        }
        return OrphanPocketLedger.reconcile(refs, ExpeditionSavedData.get(server).records());
    }

    /**
     * Removes one orphan pocket from the DD directory. Callers must have verified
     * {@link OrphanPocketLedger#releasable} with a fresh reconcile, must not have a generation in
     * flight, and must have persisted the world first. The pocket's chunks stay on disk; a future
     * allocation may reuse the freed region, which is acceptable for residue that was never
     * journaled or reachable. Journaled instances are never touched by this path.
     */
    public static void release(MinecraftServer server, int pocketId) {
        if (!server.isSameThread()) throw new IllegalStateException("Pocket release off server thread");
        var directory = DimensionalRegistry.getPocketDirectory(ModDimensions.DUNGEON);
        var pocket = directory.getPocket(pocketId);
        if (pocket == null || !pocket.hasAddon(PocketIdentity.ID))
            throw new IllegalArgumentException("Pocket " + pocketId + " is not registered with a bridge identity; refusing release");
        UUID identity = null;
        PocketIdentity addon = pocket.getAddon(PocketIdentity.ID);
        if (addon != null) identity = addon.portalId();
        directory.removePocket(pocketId);
        ExpeditionBridge.LOGGER.warn("Admin released orphan dungeon pocket {} (bridge identity {}); the old space stays on disk and the region may be reused by a future allocation",
                pocketId, identity);
    }
}
