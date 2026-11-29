package dev.expedition.bridge.content;

import dev.expedition.bridge.domain.OrphanPocketLedger;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import net.minecraft.server.MinecraftServer;
import org.dimdev.dimdoors.world.ModDimensions;
import org.dimdev.dimdoors.world.level.registry.DimensionalRegistry;
import org.dimdev.dimdoors.world.pocket.type.Pocket;
import java.util.ArrayList;
import java.util.UUID;

/**
 * Read-only reconciliation between DD's native pocket directory and the bridge journal.
 * Pockets are never removed: registered pockets occupy their grid positions, so the DD
 * directory cannot reallocate an orphan pocket to any future instance.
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
}
