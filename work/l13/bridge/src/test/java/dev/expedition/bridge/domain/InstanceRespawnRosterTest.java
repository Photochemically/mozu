package dev.expedition.bridge.domain;

import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Roster defaults, tiered pocket answers, limbo answers and strict JSON parsing. */
class InstanceRespawnRosterTest {
    @Test void defaultsDenyAllPocketsAndKeepLimboMonolith() {
        var roster=InstanceRespawnRoster.defaults();
        assertFalse(roster.allowsPocketRespawn(1,ResourceLocation.parse("minecraft:zombie")),
                "no natural respawn inside pockets by default");
        assertFalse(roster.allowsPocketRespawn(5,ResourceLocation.parse("minecraft:zombie")));
        assertTrue(roster.allowsLimboRespawn(InstanceRespawnRoster.MONOLITH),"limbo keeps its native monolith");
        assertFalse(roster.allowsLimboRespawn(ResourceLocation.parse("born_in_chaos_v1:nightmare_stalker")),
                "any-biome injections must not enter limbo by default");
    }

    @Test void tieredPocketRosterAnswersPerTier() {
        var roster=new InstanceRespawnRoster(Map.of(
                1,Set.of(ResourceLocation.parse("minecraft:zombie")),
                3,Set.of(ResourceLocation.parse("minecraft:zombie"),ResourceLocation.parse("minecraft:skeleton"))),
                Set.of(InstanceRespawnRoster.MONOLITH));
        assertTrue(roster.allowsPocketRespawn(1,ResourceLocation.parse("minecraft:zombie")));
        assertFalse(roster.allowsPocketRespawn(1,ResourceLocation.parse("minecraft:skeleton")),
                "tier 1 roster does not include skeletons");
        assertTrue(roster.allowsPocketRespawn(3,ResourceLocation.parse("minecraft:skeleton")));
        assertFalse(roster.allowsPocketRespawn(2,ResourceLocation.parse("minecraft:zombie")),
                "unlisted tier has no roster entries");
        assertFalse(roster.allowsPocketRespawn(4,ResourceLocation.parse("minecraft:zombie")));
    }

    @Test void onlyExplicitlyConfiguredScopesFilterNaturalSpawns() {
        var missing=InstanceRespawnRoster.defaults();
        assertFalse(missing.filtersLimbo());
        assertFalse(missing.filtersPocket(1));
        var configured=InstanceRespawnRoster.read(JsonParser.parseString(
                "{\"respawn_roster\":{\"pocket_by_tier\":{\"2\":[]}}}").getAsJsonObject());
        assertTrue(configured.filtersPocket(2));
        assertFalse(configured.filtersPocket(1));
        assertFalse(configured.filtersLimbo());
    }

    @Test void missingSectionYieldsDefaults() {
        var roster=InstanceRespawnRoster.read(new com.google.gson.JsonObject());
        assertFalse(roster.allowsPocketRespawn(3,ResourceLocation.parse("minecraft:zombie")));
        assertTrue(roster.allowsLimboRespawn(InstanceRespawnRoster.MONOLITH));
    }

    @Test void parsedSectionFillsRosterAndEmptyLimboIsHonoured() {
        var root=JsonParser.parseString("{\"respawn_roster\":{\"pocket_by_tier\":{\"2\":[\"minecraft:zombie\",\"minecraft:skeleton\"],\"5\":[]},\"limbo\":[]}}").getAsJsonObject();
        var roster=InstanceRespawnRoster.read(root);
        assertTrue(roster.allowsPocketRespawn(2,ResourceLocation.parse("minecraft:zombie")));
        assertFalse(roster.allowsPocketRespawn(2,ResourceLocation.parse("minecraft:creeper")));
        assertFalse(roster.allowsPocketRespawn(5,ResourceLocation.parse("minecraft:zombie")),"explicit empty tier roster stays empty");
        assertFalse(roster.allowsLimboRespawn(InstanceRespawnRoster.MONOLITH),"explicit empty limbo list disables the default monolith");
    }

    @Test void tierZeroAddressesUnownedPocketsAndStrictBoundsHold() {
        var root=JsonParser.parseString("{\"respawn_roster\":{\"pocket_by_tier\":{\"0\":[],\"2\":[\"minecraft:zombie\"]}}}").getAsJsonObject();
        var roster=InstanceRespawnRoster.read(root);
        assertTrue(roster.filtersPocket(0),"tier 0 must be configurable for unowned dungeon pockets");
        assertFalse(roster.allowsPocketRespawn(0,ResourceLocation.parse("minecraft:zombie")),
                "empty tier 0 roster keeps native DD pockets and gold rooms free of natural respawns");
        assertTrue(roster.allowsPocketRespawn(2,ResourceLocation.parse("minecraft:zombie")));
    }

    @Test void malformedInputsAreRejected() {
        assertThrows(IllegalArgumentException.class,()->InstanceRespawnRoster.read(JsonParser.parseString(
                "{\"respawn_roster\":{\"pocket_by_tier\":{\"6\":[\"minecraft:zombie\"]}}}").getAsJsonObject()),
                "tier outside 0..5 must be rejected");
        assertThrows(IllegalArgumentException.class,()->InstanceRespawnRoster.read(JsonParser.parseString(
                "{\"respawn_roster\":{\"pocket_by_tier\":{\"-1\":[\"minecraft:zombie\"]}}}").getAsJsonObject()),
                "negative tier must be rejected");
        assertThrows(IllegalArgumentException.class,()->InstanceRespawnRoster.read(JsonParser.parseString(
                "{\"respawn_roster\":{\"pocket_by_tier\":{\"abc\":[]}}}").getAsJsonObject()),
                "non-numeric tier must be rejected");
        assertThrows(IllegalArgumentException.class,()->InstanceRespawnRoster.read(JsonParser.parseString(
                "{\"respawn_roster\":{\"limbo\":[\"not an id\"]}}").getAsJsonObject()),
                "malformed entity ID must be rejected");
        assertThrows(IllegalArgumentException.class,()->InstanceRespawnRoster.read(JsonParser.parseString(
                "{\"respawn_roster\":{\"limbo\":\"minecraft:zombie\"}}").getAsJsonObject()),
                "non-array roster must be rejected");
    }

    // --- 2026-12-14 ecosystem extension: per-content roster overrides ---

    private static InstanceRespawnRoster layered() {
        var global=new InstanceRespawnRoster(Map.of(
                3,Set.of(ResourceLocation.parse("minecraft:zombie"),ResourceLocation.parse("minecraft:skeleton"),
                        ResourceLocation.parse("minecraft:spider"),ResourceLocation.parse("minecraft:cave_spider"))),
                Map.of(3,Map.of(ResourceLocation.parse("minecraft:zombie"),100,ResourceLocation.parse("minecraft:skeleton"),70,
                        ResourceLocation.parse("minecraft:spider"),40,ResourceLocation.parse("minecraft:cave_spider"),25)),
                new InstanceRespawnRoster.Caps(16,Map.of(),Map.of()),
                Map.of(),Set.of(InstanceRespawnRoster.MONOLITH),false);
        var tower=Map.of(3,Map.of(ResourceLocation.parse("minecraft:zombie"),80,ResourceLocation.parse("minecraft:skeleton"),140,
                ResourceLocation.parse("minecraft:spider"),40,ResourceLocation.parse("minecraft:cave_spider"),25));
        return global.withContent(Map.of("expedition_bridge:bandit_towers",
                new InstanceRespawnRoster.DoorRoster(Map.of(),tower,null)));
    }

    @Test void contentWeightsOverrideGlobalForTheConfiguredEntryOnly() {
        var roster=layered();
        var zombie=ResourceLocation.parse("minecraft:zombie");
        var skeleton=ResourceLocation.parse("minecraft:skeleton");
        assertEquals(140,roster.targetWeight(3,null,"expedition_bridge:bandit_towers",skeleton));
        assertEquals(80,roster.targetWeight(3,null,"expedition_bridge:bandit_towers",zombie));
        // Unconfigured entries and unconfigured scopes keep the plain tier weights.
        assertEquals(70,roster.targetWeight(3,null,"expedition_bridge:coliseum",skeleton));
        assertEquals(70,roster.targetWeight(3,null,null,skeleton));
        assertTrue(roster.allowsPocketRespawn(3,null,"expedition_bridge:bandit_towers",skeleton));
        assertFalse(roster.allowsPocketRespawn(3,null,"expedition_bridge:bandit_towers",
                ResourceLocation.parse("minecraft:witch")),"content weights inherit the global tier filter");
        assertEquals(Set.of(zombie,skeleton,ResourceLocation.parse("minecraft:spider"),ResourceLocation.parse("minecraft:cave_spider")),
                roster.countedTypes(3,null,"expedition_bridge:bandit_towers"));
    }

    @Test void contentWeightsMustMatchTheEffectiveFilterAndCapsLayOutAsBlocks() {
        var global=layered().withContent(Map.of());
        var wrong=Map.of(3,Map.of(ResourceLocation.parse("minecraft:zombie"),80));
        assertThrows(IllegalArgumentException.class,()->global.withContent(Map.of("expedition_bridge:x",
                new InstanceRespawnRoster.DoorRoster(Map.of(),wrong,null))),
                "content weights that drop filter members must be rejected");
        var caps=new InstanceRespawnRoster.Caps(12,Map.of(3,9),Map.of(ResourceLocation.parse("minecraft:creeper"),3));
        var roster=global.withContent(Map.of("expedition_bridge:coliseum",
                new InstanceRespawnRoster.DoorRoster(Map.of(),Map.of(),caps)));
        assertEquals(12,roster.capsFor(null,"expedition_bridge:coliseum").maxPerInstance());
        assertEquals(9,roster.capsFor(null,"expedition_bridge:coliseum").tierLimit(3));
        assertEquals(16,roster.capsFor(null,"expedition_bridge:other").maxPerInstance());
        assertEquals(16,roster.capsFor(null,null).maxPerInstance());
    }

    @Test void contentFilterOverridesTheDoorAndGlobalFilters() {
        var base=new InstanceRespawnRoster(Map.of(
                4,Set.of(ResourceLocation.parse("minecraft:zombie"),ResourceLocation.parse("minecraft:skeleton"),
                        ResourceLocation.parse("minecraft:spider"),ResourceLocation.parse("minecraft:cave_spider"),
                        ResourceLocation.parse("minecraft:witch"),ResourceLocation.parse("minecraft:creeper"))),
                Map.of(),new InstanceRespawnRoster.Caps(16,Map.of(),Map.of()),
                Map.of("echo",new InstanceRespawnRoster.DoorRoster(Map.of(4,Set.of(ResourceLocation.parse("minecraft:skeleton"),
                        ResourceLocation.parse("minecraft:zombie"))),Map.of(),null)),
                Set.of(InstanceRespawnRoster.MONOLITH),false);
        var empty=base.withContent(Map.of("expedition_bridge:bandit_towers",
                new InstanceRespawnRoster.DoorRoster(Map.of(4,Set.of()),Map.of(),null)));
        assertTrue(empty.filtersPocket(4,"echo","expedition_bridge:bandit_towers"));
        assertFalse(empty.allowsPocketRespawn(4,"echo","expedition_bridge:bandit_towers",
                ResourceLocation.parse("minecraft:zombie")),"explicit empty content filter disables natural spawns for that entry");
        assertTrue(empty.allowsPocketRespawn(4,"echo","expedition_bridge:coliseum",
                ResourceLocation.parse("minecraft:skeleton")),"other entries keep the door filter");
    }

    @Test void entryRosterSectionParsesAndMissingSectionsStayNull() {
        var base=new InstanceRespawnRoster(Map.of(3,Set.of(ResourceLocation.parse("minecraft:zombie"),
                        ResourceLocation.parse("minecraft:skeleton"))),
                Set.of(InstanceRespawnRoster.MONOLITH));
        var parsed=InstanceRespawnRoster.readContentRoster(JsonParser.parseString(
                "{\"respawn_roster\":{\"pocket_weights_by_tier\":{\"3\":{\"minecraft:zombie\":80,\"minecraft:skeleton\":140}},\"respawn_cap\":{\"max_per_instance\":14}}}").getAsJsonObject(),base.caps());
        assertNotNull(parsed);
        assertEquals(140,parsed.weights().get(3).get(ResourceLocation.parse("minecraft:skeleton")));
        assertEquals(14,parsed.caps().maxPerInstance());
        assertNull(InstanceRespawnRoster.readContentRoster(new com.google.gson.JsonObject(),base.caps()));
        assertNull(InstanceRespawnRoster.readContentRoster(null,base.caps()));
        assertThrows(IllegalArgumentException.class,()->InstanceRespawnRoster.readContentRoster(JsonParser.parseString(
                "{\"respawn_roster\":{\"pocket_weights_by_tier\":{\"9\":{}}}}").getAsJsonObject(),base.caps()));
    }
}
