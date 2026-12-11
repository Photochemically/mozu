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
}
