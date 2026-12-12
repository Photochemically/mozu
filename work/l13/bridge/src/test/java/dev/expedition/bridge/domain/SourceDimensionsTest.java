package dev.expedition.bridge.domain;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SourceDimensionsTest {
    @Test void onlyTheThreeManagedDimensionsHostNaturalEntrances() {
        assertTrue(SourceDimensions.isManagedEntrance("minecraft:overworld"));
        assertTrue(SourceDimensions.isManagedEntrance("minecraft:the_nether"));
        assertTrue(SourceDimensions.isManagedEntrance("minecraft:the_end"));
        assertFalse(SourceDimensions.isManagedEntrance("dimdoors:dungeon_pockets"));
        assertFalse(SourceDimensions.isManagedEntrance("dimdoors:limbo"));
        assertFalse(SourceDimensions.isManagedEntrance(""));
    }
    @Test void overworldSaltIsZeroAndOtherDimensionsDiffer() {
        assertEquals(0L,SourceDimensions.planSalt("minecraft:overworld"));
        assertNotEquals(0L,SourceDimensions.planSalt("minecraft:the_nether"));
        assertNotEquals(0L,SourceDimensions.planSalt("minecraft:the_end"));
        assertNotEquals(SourceDimensions.planSalt("minecraft:the_nether"),SourceDimensions.planSalt("minecraft:the_end"));
        assertThrows(IllegalArgumentException.class,()->SourceDimensions.planSalt("other:dim"));
    }
    @Test void profilesMatchApprovedPerDimensionWeights() {
        assertEquals(DimensionDoorProfile.OVERWORLD,SourceDimensions.profile("minecraft:overworld"));
        assertEquals(DimensionDoorProfile.NETHER,SourceDimensions.profile("minecraft:the_nether"));
        assertEquals(DimensionDoorProfile.END,SourceDimensions.profile("minecraft:the_end"));
        assertThrows(IllegalArgumentException.class,()->SourceDimensions.profile("other:dim"));
    }
}
