package dev.expedition.bridge.diagnostics;

import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NaturalObservationArgsTest {
    @Test void emptyTailKeepsDefaults() {
        var parsed = NaturalObservationArgs.parse("");
        assertTrue(parsed.dimensions().isEmpty());
        assertNull(parsed.biome());
        assertNull(parsed.entity());
        assertEquals(DimensionSpawnWatch.DEFAULT_DIMENSIONS.get(0), ResourceLocation.parse("minecraft:the_nether"));
        assertEquals(DimensionSpawnWatch.DEFAULT_DIMENSIONS.get(1), ResourceLocation.parse("minecraft:the_end"));
    }

    @Test void nullTailKeepsDefaults() {
        var parsed = NaturalObservationArgs.parse(null);
        assertTrue(parsed.dimensions().isEmpty());
    }

    @Test void parsesDimensionsAndFlagsInAnyOrderWithoutDuplicates() {
        var parsed = NaturalObservationArgs.parse(
                "--entity born_in_chaos_v1:phantom_creeper minecraft:the_end --biome minecraft:end_midlands minecraft:the_end minecraft:the_nether");
        assertEquals(2, parsed.dimensions().size());
        assertTrue(parsed.dimensions().contains(ResourceLocation.parse("minecraft:the_end")));
        assertTrue(parsed.dimensions().contains(ResourceLocation.parse("minecraft:the_nether")));
        assertEquals(ResourceLocation.parse("minecraft:end_midlands"), parsed.biome());
        assertEquals(ResourceLocation.parse("born_in_chaos_v1:phantom_creeper"), parsed.entity());
    }

    @Test void rejectsUnknownFlagInsteadOfTreatingItAsDimension() {
        assertThrows(IllegalArgumentException.class,
                () -> NaturalObservationArgs.parse("--light minecraft:the_end"));
    }

    @Test void rejectsDuplicateFlag() {
        assertThrows(IllegalArgumentException.class,
                () -> NaturalObservationArgs.parse("--entity minecraft:creeper --entity minecraft:zombie"));
    }

    @Test void rejectsMissingFlagValue() {
        assertThrows(IllegalArgumentException.class, () -> NaturalObservationArgs.parse("--biome"));
        assertThrows(IllegalArgumentException.class, () -> NaturalObservationArgs.parse("minecraft:the_end --entity"));
    }

    @Test void rejectsAnotherFlagAsValue() {
        assertThrows(IllegalArgumentException.class, () -> NaturalObservationArgs.parse("--biome --entity minecraft:enderman"));
        assertThrows(IllegalArgumentException.class, () -> NaturalObservationArgs.parse("--entity --biome minecraft:the_end"));
    }

    @Test void rejectsMalformedId() {
        assertThrows(Exception.class, () -> NaturalObservationArgs.parse("bad:path:with:colons"));
    }

    @Test void dimensionScopeMatchesOnlyWatchedDimensions() {
        var scope = new DimensionSpawnWatch.Scope(
                java.util.Set.of(ResourceLocation.parse("minecraft:the_nether")), null, null);
        assertTrue(scope.includes(ResourceLocation.parse("minecraft:the_nether"),
                ResourceLocation.parse("minecraft:warped_forest"),
                ResourceLocation.parse("born_in_chaos_v1:phantom_creeper")));
        assertFalse(scope.includes(ResourceLocation.parse("minecraft:the_end"),
                ResourceLocation.parse("minecraft:end_midlands"),
                ResourceLocation.parse("born_in_chaos_v1:phantom_creeper")));
        assertTrue(scope.includesDimensionBiome(ResourceLocation.parse("minecraft:the_nether"),
                ResourceLocation.parse("minecraft:warped_forest")));
        assertFalse(scope.includesDimensionBiome(ResourceLocation.parse("minecraft:the_end"),
                ResourceLocation.parse("minecraft:end_midlands")));
    }

    @Test void biomeAndEntityFiltersNarrowTheScope() {
        var scope = new DimensionSpawnWatch.Scope(
                java.util.Set.of(ResourceLocation.parse("minecraft:the_end")),
                ResourceLocation.parse("minecraft:end_midlands"),
                ResourceLocation.parse("born_in_chaos_v1:phantom_creeper"));
        var dim = ResourceLocation.parse("minecraft:the_end");
        var midlands = ResourceLocation.parse("minecraft:end_midlands");
        var phantom = ResourceLocation.parse("born_in_chaos_v1:phantom_creeper");
        assertTrue(scope.includes(dim, midlands, phantom));
        assertFalse(scope.includes(dim, ResourceLocation.parse("minecraft:end_highlands"), phantom));
        assertFalse(scope.includes(dim, midlands, ResourceLocation.parse("minecraft:enderman")));
        assertFalse(scope.includesDimensionBiome(dim, ResourceLocation.parse("minecraft:end_highlands")));
    }
}
