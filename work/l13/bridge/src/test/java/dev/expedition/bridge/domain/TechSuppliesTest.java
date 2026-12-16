package dev.expedition.bridge.domain;

import com.google.gson.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TechSuppliesTest {
    static final String CAMP="dungeons_arise:merchant_campsite", TOWER="dungeons_arise:thornborn_towers",
            MONASTERY="dungeons_arise:monastery";
    static final Path PACK=Path.of("../tech-loot/pilot-pack/data/expedition_bridge/expedition_tech/pilot.json");
    static JsonObject config() throws Exception {return JsonParser.parseString(Files.readString(PACK)).getAsJsonObject();}
    static List<TechSupplies.Site> sites(String id,String suffix,int n) {
        var name=id.split(":")[1];var sites=new ArrayList<TechSupplies.Site>();
        for(int i=0;i<n;i++)sites.add(new TechSupplies.Site(i-7,80,i,"dungeons_arise:chests/"+name+"/"+name+"_"+suffix));
        return sites;
    }

    @Test void allReviewedMapsUseTheOriginalTablesAndExcludeMapsAndTreasure() throws Exception {
        var rules=TechSupplies.read(config());
        assertTrue(TechSupplies.eligible(CAMP,sites(CAMP,"supply",1).get(0).table()));
        assertTrue(TechSupplies.eligible(MONASTERY,sites(MONASTERY,"bridges",1).get(0).table()));
        assertTrue(TechSupplies.eligible(TOWER,sites(TOWER,"top_rooms",1).get(0).table()));
        assertTrue(rules.plan(CAMP,4,1,sites(CAMP,"map",9)).isEmpty());
        assertTrue(rules.plan(MONASTERY,5,1,sites(MONASTERY,"map",3)).isEmpty());
        assertTrue(rules.plan(TOWER,5,1,sites(TOWER,"top_treasure",5)).isEmpty());
        assertTrue(rules.plan(TOWER,5,1,sites(CAMP,"supply",10)).isEmpty());
        assertFalse(TechSupplies.eligible(CAMP,"minecraft:chests/village/village_weaponsmith"));
        assertEquals(0,rules.cap("dimdoors:dungeon/chain_t",2));
    }

    @Test void assignmentStableAcrossChunkOrderingAndDuplicateWrites() throws Exception {
        var rules=TechSupplies.read(config());var candidates=sites(TOWER,"barrels",33);
        var a=rules.plan(TOWER,5,55,candidates);
        Collections.reverse(candidates);candidates.addAll(List.copyOf(candidates));
        assertEquals(a,rules.plan(TOWER,5,55,candidates));
        assertEquals(3,a.size());
        assertEquals(3,a.stream().map(TechSupplies.Award::site).distinct().count());
        assertNotEquals(a,rules.plan(TOWER,5,56,candidates));
        candidates.add(sites(TOWER,"rooms",1).get(0));
        assertTrue(rules.plan(TOWER,5,55,candidates).isEmpty());
    }

    @Test void buildingCapsAndTierCeilingsHoldAcrossSeeds() throws Exception {
        var rules=TechSupplies.read(config());
        var seen=new HashSet<String>();
        for(int tier=1;tier<=5;tier++) {
            assertEquals(List.of(1,1,1,2,2).get(tier-1),rules.cap(CAMP,tier));
            assertEquals(List.of(1,1,2,2,2).get(tier-1),rules.cap(MONASTERY,tier));
            assertEquals(List.of(1,2,2,3,3).get(tier-1),rules.cap(TOWER,tier));
            var candidates=sites(TOWER,"rooms",20);
            for(int seed=0;seed<1000;seed++) {
                var awards=rules.plan(TOWER,tier,seed,candidates);
                assertEquals(rules.cap(TOWER,tier),awards.size());
                int premium=0;
                for(var award:awards) {
                    assertTrue(TechSupplies.accepts(award.item(),award.count(),tier));
                    if(!TechSupplies.accepts(award.item(),award.count(),3))premium++;
                    seen.add(award.item());
                }
                assertTrue(premium<=1);
            }
        }
        assertEquals(14,seen.size());
        assertEquals(1,rules.plan(TOWER,5,23,sites(TOWER,"barrels",1)).size());
    }

    @Test void pilotTableAllowlistMatchesTheOriginalContainerEvidence() throws Exception {
        var maps=JsonParser.parseString(Files.readString(Path.of("../tech-loot/sources.json")))
                .getAsJsonObject().getAsJsonObject("maps");
        int matched=0,excluded=0;
        for(var entry:maps.entrySet())for(var table:entry.getValue().getAsJsonObject().getAsJsonObject("byTable").entrySet()) {
            var counts=table.getValue().getAsJsonObject();
            int slots=counts.get("chest").getAsInt()+counts.get("barrel").getAsInt();
            boolean protectedTable=table.getKey().endsWith("_map") || table.getKey().endsWith("_top_treasure");
            assertEquals(!protectedTable,TechSupplies.eligible(entry.getKey(),table.getKey()));
            if(protectedTable)excluded+=slots;else matched+=slots;
        }
        assertEquals(37,matched);
        assertEquals(3,excluded);
    }

    @Test void malformedPackNeverBroadensScope() throws Exception {
        for(String item:List.of("create:sturdy_sheet","immersiveengineering:plate_steel","minecraft:diamond","create:creative_motor")) {
            var root=config();root.getAsJsonArray("tiers").get(0).getAsJsonArray().get(0).getAsJsonObject().addProperty("item",item);
            assertThrows(IllegalArgumentException.class,()->TechSupplies.read(root));
        }
        var root=config();var options=root.getAsJsonArray("tiers").get(2).getAsJsonArray();
        options.add(options.get(0).deepCopy());
        assertThrows(IllegalArgumentException.class,()->TechSupplies.read(root));
        options.remove(options.size()-1);
        options.get(0).getAsJsonObject().addProperty("weight",0);
        assertThrows(IllegalArgumentException.class,()->TechSupplies.read(root));
        var changed=config();changed.getAsJsonObject("limits").getAsJsonArray(TOWER).add(4);
        assertThrows(IllegalArgumentException.class,()->TechSupplies.read(changed));
        assertFalse(TechSupplies.accepts("create:electron_tube",1,3));
        assertFalse(TechSupplies.accepts("create:sturdy_sheet",1,4));
        assertFalse(TechSupplies.accepts("create:sturdy_sheet",2,5));
        assertFalse(TechSupplies.accepts("create:zinc_ingot",0,5));
    }
}
