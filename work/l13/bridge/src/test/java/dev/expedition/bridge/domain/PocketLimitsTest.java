package dev.expedition.bridge.domain;

import com.google.gson.JsonParser;
import dev.expedition.bridge.domain.PocketPopulation.Vote;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class PocketLimitsTest {
    private static final ResourceLocation Z=ResourceLocation.parse("minecraft:zombie");
    private static final ResourceLocation S=ResourceLocation.parse("minecraft:skeleton");
    private static final ResourceLocation W=ResourceLocation.parse("minecraft:witch");
    private static final ResourceLocation MINION=ResourceLocation.parse("born_in_chaos_v1:bone_imp_minion");
    private static final Path ROOT=Path.of("src/main/resources/data/expedition_bridge");

    private InstanceRespawnRoster shipped() throws Exception {
        return InstanceRespawnRoster.read(JsonParser.parseString(Files.readString(
            ROOT.resolve("expedition_dungeons/settings.json"))).getAsJsonObject());
    }

    @Test void everyShippedDoorUsesTargetOnceIncludingRareAndOverriddenMobs() throws Exception {
        var roster=shipped();
        var biome=new HashMap<ResourceLocation,Integer>();
        for(var id:roster.countedTypes(5,null)) {
            var injected=JsonParser.parseString(Files.readString(ROOT.resolve(
                    "forge/biome_modifier/pocket_natural_"+id.getPath()+".json"))).getAsJsonObject().getAsJsonObject("spawners");
            biome.put(id,injected.get("weight").getAsInt());
        }
        for(String door:new String[]{null,"echo","ember"})for(int tier=2;tier<=5;tier++) {
            var rates=roster.admissionRates(tier,door,biome);
            for(var id:roster.countedTypes(tier,door)) {
                double actual=biome.get(id)*rates.get(id)/(biome.get(Z)*rates.get(Z));
                assertEquals((double)roster.targetWeight(tier,door,id)/roster.targetWeight(tier,door,Z),actual,1e-9,id.toString());
                if(door==null)assertEquals(1.0,rates.get(id));
            }
        }
        assertEquals(Map.of(Z,1.0),roster.admissionRates(4,"echo",Map.of(Z,100)));
        assertTrue(roster.admissionRates(2,null,Map.of(Z,500,S,70)).get(Z)<1);
    }

    @Test void partialOverridesMergeAllCapFields() throws Exception {
        var roster=shipped();
        for(String door:List.of("ember","echo")) {
            assertEquals(roster.caps().perEntity(),roster.capsFor(door).perEntity());
            assertEquals(2,roster.capsFor(door).entityLimit(W));
            assertEquals(4,roster.capsFor(door).maxSummons());
        }
        assertEquals(12,roster.capsFor("ember").tierLimit(3));
        assertEquals(20,roster.capsFor("echo").tierLimit(5));
        var custom=InstanceRespawnRoster.read(JsonParser.parseString("""
            {"respawn_roster":{"respawn_cap":{"max_per_instance":7,"max_summons":2,
              "per_tier":{"3":6},"per_entity":{"minecraft:witch":1,"minecraft:skeleton":2}},
              "by_door":{"ember":{"respawn_cap":{"per_entity":{"minecraft:skeleton":3}}}}}}
            """).getAsJsonObject()).capsFor("ember");
        assertEquals(7,custom.tierLimit(4));
        assertEquals(6,custom.tierLimit(3));
        assertEquals(2,custom.maxSummons());
        assertEquals(Map.of(W,1,S,3),custom.perEntity());
    }

    @Test void censusIsPerPocketAndCountsOffRosterElitesAndSuccessfulAddsOnlyOnce() throws Exception {
        var cap=shipped().caps();
        var pop=new PocketPopulation();
        var other=new PocketPopulation();
        for(int i=0;i<9;i++)pop.add(new UUID(0,i),Z,false);
        pop.add(new UUID(0,8),Z,false);
        assertEquals(Vote.ALLOW,PocketPopulation.limit(pop.count(S),cap,2,S,false));
        pop.add(new UUID(0,9),ResourceLocation.parse(BossEncounter.CALLER),false);
        assertEquals(10,pop.count(Z).total());
        assertEquals(Vote.TOTAL_CAP,PocketPopulation.limit(pop.count(S),cap,2,S,false));
        assertEquals(Vote.ALLOW,PocketPopulation.limit(other.count(S),cap,2,S,false));
    }

    @Test void childLimitIsDistinctFromNaturalAndStageTwo() throws Exception {
        var cap=shipped().capsFor("echo");
        var pop=new PocketPopulation();
        for(int i=0;i<4;i++)pop.add(new UUID(1,i),MINION,true);
        pop.add(new UUID(2,1),W,false);
        pop.add(new UUID(2,2),W,false);
        assertEquals(Vote.SUMMON_CAP,PocketPopulation.limit(pop.count(MINION),cap,5,MINION,true));
        assertEquals(Vote.TYPE_CAP,PocketPopulation.limit(pop.count(W),cap,5,W,false));
        assertEquals(Vote.ALLOW,PocketPopulation.limit(pop.count(Z),cap,5,Z,false));
        pop.remove(new UUID(1,2));
        pop.remove(new UUID(1,2));
        assertEquals(3,pop.summons());
        assertEquals(5,pop.total());
        assertEquals(Vote.ALLOW,PocketPopulation.limit(pop.count(MINION),cap,5,MINION,true));
        assertTrue(PocketPopulation.managedChild(ResourceLocation.parse("born_in_chaos_v1:maggot")));
        assertFalse(PocketPopulation.managedChild(ResourceLocation.parse(BossEncounter.STAGE_TWO)));
    }

    @Test void invalidOrUnscopedWeightsCannotSilentlyChangePacing() {
        for(String fields:List.of("""
                "pocket_weights_by_tier":{"4":{"minecraft:zombie":1}}
                ""","""
                "respawn_cap":{"max_summons":0}
                ""","""
                "respawn_cap":{"per_tier":{"3":2.1}}
                ""","""
                "respawn_cap":{"max_per_instance":4294967297}
                """)) {
            var config=JsonParser.parseString("{\"respawn_roster\":{"+fields+"}}").getAsJsonObject();
            assertThrows(IllegalArgumentException.class,()->InstanceRespawnRoster.read(config));
        }
    }
}
