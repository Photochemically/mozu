package dev.expedition.bridge.domain;

import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Weighted admission, per-door overrides, concurrency caps and strict parsing for the extended roster. */
class RespawnEcosystemRulesTest {
    private static final ResourceLocation ZOMBIE=ResourceLocation.parse("minecraft:zombie");
    private static final ResourceLocation SKELETON=ResourceLocation.parse("minecraft:skeleton");
    private static final ResourceLocation CREEPER=ResourceLocation.parse("minecraft:creeper");

    private static InstanceRespawnRoster weighted() {
        return new InstanceRespawnRoster(
                Map.of(2,Set.of(ZOMBIE,SKELETON),3,Set.of(ZOMBIE,SKELETON,CREEPER)),
                Map.of(2,Map.of(ZOMBIE,100,SKELETON,70),3,Map.of(ZOMBIE,100,SKELETON,70,CREEPER,12)),
                new InstanceRespawnRoster.Caps(16,Map.of(2,10),Map.of(CREEPER,4)),
                Map.of(),Set.of(InstanceRespawnRoster.MONOLITH),false);
    }

    @Test void topWeightEntityAlwaysPassesAndLowerWeightsScaleDown() {
        var roster=weighted();
        assertTrue(roster.passesWeight(2,null,ZOMBIE,1,2,3));
        int passed=0;
        for(int x=0;x<5000;x++)if(roster.passesWeight(2,null,SKELETON,x,2,3))passed++;
        // weight 70 of max 100: deterministic hash must admit roughly the configured share, bounded generously.
        assertTrue(passed>2500 && passed<4500,"skeleton admission around 70%: "+passed);
        int creepers=0;
        for(int x=0;x<5000;x++)if(roster.passesWeight(3,null,CREEPER,x,2,3))creepers++;
        assertTrue(creepers>250 && creepers<1200,"creeper admission around 12%: "+creepers);
    }
    @Test void missingWeightsKeepFullPacingForEveryAllowedEntity() {
        var roster=new InstanceRespawnRoster(Map.of(2,Set.of(ZOMBIE,SKELETON)),Set.of(InstanceRespawnRoster.MONOLITH));
        assertEquals(1,roster.maxRespawnWeight(2,null));
        for(int x=0;x<200;x++) {
            assertTrue(roster.passesWeight(2,null,ZOMBIE,x,0,0));
            assertTrue(roster.passesWeight(2,null,SKELETON,x,0,0));
        }
    }
    @Test void doorOverridesReplacePerFieldAndFallBackForMissingFields() {
        var json=JsonParser.parseString("""
            {"respawn_roster":{
              "pocket_by_tier":{"3":["minecraft:zombie","minecraft:skeleton"]},
              "pocket_weights_by_tier":{"3":{"minecraft:zombie":100,"minecraft:skeleton":70}},
              "respawn_cap":{"max_per_instance":16,"per_tier":{"3":14}},
              "by_door":{
                "ember":{"pocket_weights_by_tier":{"3":{"minecraft:zombie":120,"minecraft:skeleton":50}}},
                "echo":{"pocket_by_tier":{"3":["minecraft:zombie","minecraft:creeper"]},
                        "pocket_weights_by_tier":{"3":{"minecraft:zombie":100,"minecraft:creeper":12}}}
              }
            }}""").getAsJsonObject();
        var roster=InstanceRespawnRoster.read(json);
        // ember overrides weights only: filter falls back, zombie is the top weight.
        assertTrue(roster.allowsPocketRespawn(3,"ember",ZOMBIE));
        assertTrue(roster.allowsPocketRespawn(3,"ember",SKELETON));
        assertEquals(120,roster.maxRespawnWeight(3,"ember"));
        assertEquals(50,roster.respawnWeight(3,"ember",SKELETON));
        assertEquals(14,roster.capsFor("ember").tierLimit(3),"ember inherits the plain cap");
        // echo overrides the filter: creeper is allowed only for echo, skeleton no longer is.
        assertTrue(roster.allowsPocketRespawn(3,"echo",CREEPER));
        assertFalse(roster.allowsPocketRespawn(3,"echo",SKELETON));
        assertFalse(roster.allowsPocketRespawn(3,null,CREEPER),"plain tier 3 keeps the original filter");
        assertEquals(100,roster.maxRespawnWeight(3,"echo"),"echo tier 3 keeps a complete target table");
    }
    @Test void mismatchedInheritedWeightsDoNotGiveAnAllowedMobAFallbackTicket() {
        assertThrows(IllegalArgumentException.class,()->InstanceRespawnRoster.read(JsonParser.parseString("""
            {"respawn_roster":{
              "pocket_by_tier":{"3":["minecraft:zombie","minecraft:skeleton"]},
              "pocket_weights_by_tier":{"3":{"minecraft:zombie":100,"minecraft:skeleton":70}},
              "by_door":{"echo":{"pocket_by_tier":{"3":["minecraft:zombie","minecraft:creeper"]}}}
            }}""").getAsJsonObject()));
    }

    @Test void capsLimitPerTierAndPerEntityAndUnknownDoorsUsePlainCaps() {
        var roster=weighted();
        assertEquals(10,roster.caps().tierLimit(2));
        assertEquals(16,roster.caps().tierLimit(1),"unlisted tiers use the instance default");
        assertEquals(4,roster.caps().entityLimit(CREEPER));
        assertEquals(0,roster.caps().entityLimit(ZOMBIE),"unlisted entities have no separate cap");
        assertEquals(Set.of(ZOMBIE,SKELETON),roster.countedTypes(2,null),"the filter set is the counted set");
        assertEquals(Set.of(),roster.countedTypes(1,null),"unfiltered tiers count nothing");
    }
    @Test void weightKeysMustMatchTheFilterAndStrictBoundsRejectBadConfig() {
        assertThrows(IllegalArgumentException.class,()->InstanceRespawnRoster.read(JsonParser.parseString(
                "{\"respawn_roster\":{\"pocket_by_tier\":{\"2\":[\"minecraft:zombie\"]},\"pocket_weights_by_tier\":{\"2\":{\"minecraft:skeleton\":70}}}}").getAsJsonObject()),
                "weights must match the filter set");
        assertThrows(IllegalArgumentException.class,()->InstanceRespawnRoster.read(JsonParser.parseString(
                "{\"respawn_roster\":{\"pocket_weights_by_tier\":{\"2\":{\"minecraft:zombie\":0}}}}").getAsJsonObject()),
                "weights need positive values");
        assertThrows(IllegalArgumentException.class,()->InstanceRespawnRoster.read(JsonParser.parseString(
                "{\"respawn_roster\":{\"by_door\":{\"crimson\":{}}}}").getAsJsonObject()),
                "only ember and echo doors accept overrides");
        assertThrows(IllegalArgumentException.class,()->InstanceRespawnRoster.read(JsonParser.parseString(
                "{\"respawn_roster\":{\"by_door\":{\"ember\":{\"pocket_weights_by_tier\":{\"4\":{\"minecraft:zombie\":100}}}}}}").getAsJsonObject()),
                "door weights without a door filter are rejected");
        assertThrows(IllegalArgumentException.class,()->InstanceRespawnRoster.read(JsonParser.parseString(
                "{\"respawn_roster\":{\"respawn_cap\":{\"max_per_instance\":0}}}").getAsJsonObject()),
                "caps need positive limits");
        assertThrows(IllegalArgumentException.class,()->new InstanceRespawnRoster.Caps(16,Map.of(9,1),Map.of()),
                "per-tier caps stay inside 0..5");
    }
    @Test void doorRostersValidateTheirOwnWeightsAgainstTheirOwnFilters() {
        assertThrows(IllegalArgumentException.class,()->InstanceRespawnRoster.read(JsonParser.parseString(
                "{\"respawn_roster\":{\"by_door\":{\"echo\":{\"pocket_by_tier\":{\"4\":[\"minecraft:zombie\"]},\"pocket_weights_by_tier\":{\"4\":{\"minecraft:zombie\":100,\"minecraft:creeper\":5}}}}}}").getAsJsonObject()),
                "door weights outside the door filter are rejected");
    }
}
