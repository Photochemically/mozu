package dev.expedition.bridge.portal;

import org.junit.jupiter.api.Test;
import java.nio.file.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the bridge side of the early-expedition progression grant to the data-pack side.
 * The progression module lives in the integration source (../../integration/modules/progression.json
 * relative to the bridge project); the node id and criterion must stay in sync or the grant
 * silently stops matching. The grant itself is idempotent, pack-optional and gold-excluded.
 */
class ProgressionGrantContractTest {

    @Test void grantDecisionTruthTable() {
        assertTrue(ProgressionGrants.shouldAttempt(true, false), "present and unfinished nodes are awarded");
        assertFalse(ProgressionGrants.shouldAttempt(false, false), "missing nodes are ignored");
        assertFalse(ProgressionGrants.shouldAttempt(true, true), "completed nodes are never re-awarded");
        assertFalse(ProgressionGrants.shouldAttempt(false, true), "missing and completed nodes are ignored");
    }

    @Test void nodeIdAndCriterionMatchTheProgressionPack() throws Exception {
        assertEquals("expedition:progression/early_expedition", ProgressionGrants.EARLY_EXPEDITION.toString());
        assertEquals("entered", ProgressionGrants.EARLY_EXPEDITION_CRITERION);

        var pack = Paths.get("../../integration/modules/progression.json").toAbsolutePath().normalize();
        assertTrue(Files.exists(pack), "progression module missing at " + pack);
        var json = Files.readString(pack);

        assertTrue(json.contains("kubejs/data/expedition/advancements/progression/early_expedition.json"),
                "early_expedition advancement is defined in the pack");
        assertTrue(json.contains("\"entered\""), "the criterion the bridge awards exists");
        assertTrue(json.contains("minecraft:impossible"), "the bridge-owned criterion is impossible until awarded");
        assertTrue(json.contains("expedition:rewards/early_expedition"), "the node reward loot reference exists");
        assertTrue(json.contains("kubejs/data/expedition/loot_tables/rewards/early_expedition.json"),
                "the reward loot table is shipped with the pack");
        assertTrue(json.contains("pieceofdarkmetal"), "the early-expedition reward keeps its current content");
    }

    @Test void goldKindIsExcludedFromTheGrantCondition() {
        // The hook in ManagedTransit.finish() only awards when kind != GOLD; pin the enum surface.
        var gold = dev.expedition.bridge.domain.PortalKind.valueOf("GOLD");
        var exploration = dev.expedition.bridge.domain.PortalKind.valueOf("EXPLORATION");
        var unstable = dev.expedition.bridge.domain.PortalKind.valueOf("UNSTABLE");
        assertTrue(gold.closesAfterVisit());
        assertFalse(exploration.closesAfterVisit());
        assertTrue(unstable.closesAfterVisit());
    }
}
