package dev.expedition.exchange;

import java.nio.file.*;
import java.util.*;
import com.google.gson.*;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.Bestiary.*;

class GoalRosterTest {
    static final String BOSS="born_in_chaos_v1:supreme_bonescaller";
    static final String OTHER="mutantmonsters:mutant_enderman";
    final UUID owner=UUID.randomUUID();
    final Journal empty=new Journal(owner,Map.of());
    final Set<String> present=Set.copyOf(IDS);
    static JsonObject source(String id)throws Exception{
        var path=Path.of(System.getProperty("modulesDir"),"../../l13/bridge/src/main/resources/data/expedition_bridge/expedition_dungeons",id+".json");
        return JsonParser.parseString(Files.readString(path)).getAsJsonObject();
    }
    static Map<String,JsonObject> documents()throws Exception{
        var docs=new TreeMap<String,JsonObject>();
        docs.put("settings",source("settings"));
        for(var k:GoalRoster.MAPS.keySet())docs.put(k,source(k));
        return docs;
    }
    @Test void lockedFormalPoolDoesNotCreateAnEncounterPromise()throws Exception{
        var docs=documents();
        assertFalse(docs.get("settings").get("enabled").getAsBoolean());
        assertEquals(GoalRoster.EMPTY,GoalRoster.load(docs::get));
        assertEquals(GoalRoster.EMPTY,GoalRoster.load(k->null));
        assertEquals(GoalRoster.EMPTY,GoalRoster.load(k->{throw new IllegalArgumentException();}));
        docs.get("settings").addProperty("enabled","true");
        assertEquals(GoalRoster.EMPTY,GoalRoster.load(docs::get));
        assertEquals(5,GoalRoster.EMPTY.study(Mode.MINE,empty,present).unknown());
        assertEquals(0,GoalRoster.EMPTY.study(Mode.DIVE,empty,present).size());
        assertEquals(0,GoalRoster.EMPTY.study(Mode.PATH,empty,present).size());
        assertEquals(20,GoalRoster.EMPTY.study(null,empty,present).unknown());
    }
    @Test void eachRealMapIndependentlyProducesOnlyDirectBudgetCandidates()throws Exception{
        var settings=source("settings");
        settings.addProperty("enabled",true);
        for(var entry:GoalRoster.MAPS.entrySet()){
            var k=entry.getKey();
            var docs=Map.of("settings",settings,k,source(k));
            var table=GoalRoster.load(docs::get);
            assertEquals(Set.of(entry.getValue()),table.candidates().keySet(),k);
            var pool=table.candidates().get(entry.getValue());
            assertEquals(Set.of(5),pool.get(BOSS),k);
            assertFalse(pool.containsKey(OTHER));
            assertFalse(pool.containsKey("minecraft:creeper"));
            assertFalse(pool.containsKey("minecraft:cave_spider"));
            assertTrue(pool.containsKey("minecraft:zombie"));
            assertThrows(UnsupportedOperationException.class,()->pool.get(BOSS).add(1));
        }
    }
    @Test void zeroWeightsAbsentTiersAndUnfundedRolesAreNotEvidence()throws Exception{
        var docs=documents();
        docs.get("settings").addProperty("enabled",true);
        var map=source("infested_temple");
        var pair=Map.of("settings",docs.get("settings"),"infested_temple",map);
        var weights=map.getAsJsonArray("tier_weights");
        weights.set(4,new JsonPrimitive(0));
        assertFalse(GoalRoster.load(pair::get).candidates().get(Mode.RUIN).containsKey(BOSS));
        weights.set(4,new JsonPrimitive(1));
        var fifth=map.getAsJsonObject("encounter_budget").getAsJsonObject("5");
        fifth.addProperty("battle_points",1);
        assertFalse(GoalRoster.load(pair::get).candidates().get(Mode.RUIN).containsKey(BOSS));
        fifth.addProperty("battle_points",200);
        var boss=fifth.getAsJsonObject("roles").getAsJsonObject("boss");
        boss.addProperty("cap",0);
        assertFalse(GoalRoster.load(pair::get).candidates().get(Mode.RUIN).containsKey(BOSS));
        boss.addProperty("cap",1);
        boss.addProperty("weight",0);
        assertFalse(GoalRoster.load(pair::get).candidates().get(Mode.RUIN).containsKey(BOSS));
        boss.addProperty("weight",1);
        map.getAsJsonArray("tiers").remove(4);
        assertFalse(GoalRoster.load(pair::get).candidates().get(Mode.RUIN).containsKey(BOSS));
        map.addProperty("target","dungeons_arise:monastery");
        assertEquals(GoalRoster.EMPTY,GoalRoster.load(pair::get));
    }
    @Test void malformedLaterTierDropsOnlyThatMapAndReloadReplacesOldEvidence()throws Exception{
        var settings=source("settings");
        settings.addProperty("enabled",true);
        var map=source("infested_temple");
        var pair=Map.of("settings",settings,"infested_temple",map,"monastery",source("monastery"),
            "greenwood_pub",source("greenwood_pub"));
        var first=GoalRoster.load(pair::get);
        assertEquals(Set.of(Mode.RUIN,Mode.PATH),first.candidates().keySet());
        assertEquals(Set.of(5),first.candidates().get(Mode.RUIN).get(BOSS));
        map.getAsJsonObject("encounter_budget").getAsJsonObject("5").remove("roles");
        var second=GoalRoster.load(pair::get);
        assertEquals(Set.of(Mode.RUIN,Mode.PATH),second.candidates().keySet());
        assertEquals(first.candidates().get(Mode.PATH),second.candidates().get(Mode.PATH));
        assertEquals(Set.of(5),second.candidates().get(Mode.RUIN).get(BOSS));
        assertFalse(second.candidates().get(Mode.RUIN).containsKey("born_in_chaos_v1:skeleton_thrasher"));
        assertTrue(first.candidates().get(Mode.RUIN).containsKey("born_in_chaos_v1:skeleton_thrasher"));
        settings.addProperty("enabled",false);
        assertEquals(GoalRoster.EMPTY,GoalRoster.load(pair::get));
    }
    @Test void unknownNamesAndTiersAreSuppressedUntilPersonalObservation()throws Exception{
        var docs=documents();
        docs.get("settings").addProperty("enabled",true);
        var table=GoalRoster.load(docs::get);
        var hidden=table.study(Mode.RUIN,empty,present);
        assertTrue(hidden.unknown()>0);
        assertTrue(hidden.revisit().isEmpty());
        for(var id:IDS)assertFalse(hidden.toString().contains(id));
        var j=empty.observe(BOSS,14,false,50,50);
        var personal=table.study(Mode.RUIN,j,present);
        assertEquals(1,personal.revisit().size());
        assertEquals(new GoalRoster.Seen(BOSS,Set.of(5)),personal.revisit().get(0));
        var learned=j.observe(BOSS,7,false,50,50);
        var after=table.study(Mode.RUIN,learned,present);
        assertEquals(1,after.done());
        assertTrue(after.revisit().isEmpty());
        assertEquals(0,table.study(Mode.DIVE,j,present).size());
        assertEquals(0,table.study(null,j,Set.of()).size());
        var root=new CompoundTag();
        root.put(LEDGER,learned.write());
        assertEquals(after,table.study(Mode.RUIN,Journal.load(root,owner),present));
        assertThrows(IllegalArgumentException.class,()->Journal.load(root,UUID.randomUUID()));
    }
    @Test void unsupportedCreaturesStayInTheUnassignedIndex(){
        var roster=GoalRoster.EMPTY;
        var j=empty.observe(OTHER,17,false,50,50);
        for(var mode:Mode.values())assertTrue(roster.study(mode,j,present).revisit().isEmpty());
        assertEquals(List.of(new GoalRoster.Seen(OTHER,Set.of())),roster.study(null,j,present).revisit());
        int n=0;
        for(var chapter:Section.values())n+=roster.chapter(chapter,j,present).open();
        assertEquals(20,n);
        assertEquals(0,roster.chapter(Section.GIANTS,j,Set.copyOf(Section.NIGHT.ids)).size());
    }
}
