package dev.expedition.bridge.domain;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Pins the per-map-per-tier validation behind the five-tier pool. */
class TierPoolValidationTest {
    private DungeonSpec nativeRoom(String id, List<Integer> tierWeights, Map<Integer,List<String>> encounters) {
        return new DungeonSpec(id, DungeonSpec.Provider.NATIVE, "dimdoors:dungeon/test",
                Set.of(1,2,3,4,5), 1, null, 0, tierWeights, encounters);
    }

    @Test void tierWeightsNeedExactlyFivePositiveValues() {
        assertThrows(IllegalArgumentException.class, ()->nativeRoom("test:a", List.of(1,2,3,4), Map.of()));
        assertThrows(IllegalArgumentException.class, ()->nativeRoom("test:a", List.of(1,2,3,4,0), Map.of()));
        assertThrows(IllegalArgumentException.class, ()->nativeRoom("test:a", List.of(1,2,3,4,1_000_001), Map.of()));
        assertDoesNotThrow(()->nativeRoom("test:a", List.of(1,2,3,4,5), Map.of()));
    }

    @Test void encounterOverridesRejectUnknownTokensOutOfRangeTiersAndEmptyRosters() {
        assertThrows(IllegalArgumentException.class, ()->nativeRoom("test:a", List.of(), Map.of(2,List.of("peaceful_only"))));
        assertThrows(IllegalArgumentException.class, ()->nativeRoom("test:a", List.of(), Map.of(0,List.of("hostile_only"))));
        assertThrows(IllegalArgumentException.class, ()->nativeRoom("test:a", List.of(), Map.of(6,List.of("hostile_only"))));
        assertThrows(IllegalArgumentException.class, ()->nativeRoom("test:a", List.of(), Map.of(2,List.of())));
        assertDoesNotThrow(()->nativeRoom("test:a", List.of(), Map.of(2,List.of("hostile_only"))));
    }

    @Test void enabledCatalogCannotBeEmpty() {
        assertThrows(IllegalArgumentException.class,()->new DungeonCatalog(true,List.of(),List.of(1,1,1,1,1)));
        assertDoesNotThrow(DungeonCatalog::disabled);
    }

    @Test void enablingNeedsEveryMapDeliverableInAllFiveTiersWithPositiveWeights() {
        var missingTier4 = new DungeonSpec("test:gap", DungeonSpec.Provider.NATIVE, "dimdoors:dungeon/test",
                Set.of(1,2,3,5), 1, null, 0);
        assertThrows(IllegalArgumentException.class,
                ()->new DungeonCatalog(true, List.of(missingTier4), List.of(1,1,1,1,1)));
        assertDoesNotThrow(()->new DungeonCatalog(true, List.of(nativeRoom("test:full",List.of(),Map.of())), List.of(1,1,1,1,1)));
    }

    @Test void legacySingleWeightAppliesToEveryTierUntilTierWeightsArrive() {
        var legacy = new DungeonSpec("test:legacy", DungeonSpec.Provider.NATIVE, "dimdoors:dungeon/test",
                Set.of(1,2,3,4,5), 7, null, 0);
        for (int tier=1;tier<=5;tier++) assertEquals(7, legacy.tierWeight(tier));
        var perTier = nativeRoom("test:per", List.of(12,10,8,6,4), Map.of());
        assertEquals(12, perTier.tierWeight(1));
        assertEquals(4, perTier.tierWeight(5));
        assertThrows(IllegalArgumentException.class, ()->perTier.tierWeight(0));
        assertThrows(IllegalArgumentException.class, ()->perTier.tierWeight(6));
    }

    @Test void everyTierSelectsWithPositivePerTierWeights() {
        var catalog = new DungeonCatalog(true,
                List.of(nativeRoom("test:one", List.of(12,10,8,6,4), Map.of()),
                        nativeRoom("test:two", List.of(4,6,8,10,12), Map.of())),
                List.of(1,1,1,1,1));
        for (int tier=1;tier<=5;tier++) {
            var seen = new HashSet<String>();
            for (int seed=0;seed<1000;seed++) {
                var choice = catalog.select(PortalKind.EXPLORATION, tier, seed);
                assertEquals(tier, choice.tier());
                seen.add(choice.content().id());
            }
            assertEquals(Set.of("test:one","test:two"), seen, "tier "+tier+" must select every map");
        }
    }

    @Test void unstableSelectionKeepsTheSamePerTierPoolAfterTierRoll() {
        var catalog = new DungeonCatalog(true,
                List.of(nativeRoom("test:one", List.of(12,10,8,6,4), Map.of())),
                List.of(0,0,1,0,0));
        for (int seed=0;seed<10;seed++) assertEquals(3, catalog.select(PortalKind.UNSTABLE, 0, seed).tier());
    }
}
