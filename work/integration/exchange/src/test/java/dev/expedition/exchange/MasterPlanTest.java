package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.MidGoods.*;
import static dev.expedition.exchange.MasterGoods.*;
import static dev.expedition.exchange.MasterCraft.*;
import static dev.expedition.exchange.MasterPlan.*;

class MasterPlanTest {
    private static Stock supply(Map<String,Integer> bag){
        return new Stock(bag,EnumSet.allOf(MasterCraft.class),EQUIPMENT,
                Map.of(ForgePlan.CRIMSON,"电弧炉",ForgeSupply.AZURE,"加热搅拌"),false);
    }
    private static Plan plan(Stock s,String...keys){return choices(s,Set.of(keys)).get(0);}
    @Test void existingRewardKeepsAlternativesSeparate() throws Exception {
        var original=Catalog.read(null,CatalogTest.choices());
        assertEquals(List.of(Track.INDUSTRY),MasterDesk.enabled(original));
        assertEquals(List.of(Track.INDUSTRY,Track.ARCANA),MasterDesk.enabled(original.withRoutes(CatalogTest.routes())));
        assertEquals(List.of(),MasterDesk.enabled(Catalog.EMPTY));
        assertFalse(Track.INDUSTRY.matches(List.of(List.of("sheet","woven"),List.of("alloy"))));
        for(var branch:Track.values()){
            assertTrue(branch.matches(branch.keys.stream().map(List::of).toList()));
            for(String key:branch.keys){
                var criterion=com.google.gson.JsonParser.parseString(
                    "{\"trigger\":\"minecraft:inventory_changed\",\"conditions\":{\"items\":[{\"items\":"+
                    new com.google.gson.Gson().toJson(GOALS.get(key))+"}]}}").getAsJsonObject();
                assertTrue(MidGoal.agrees(key,criterion),key);
                criterion.getAsJsonObject("conditions").getAsJsonArray("items").get(0).getAsJsonObject()
                    .addProperty("nbt","{Extra:1}");
                assertFalse(MidGoal.agrees(key,criterion),key);
            }
        }
    }
    @Test void introductionNeverRechargesCompletedTargets(){
        assertTrue(plan(supply(Map.of())).done());
        for(var goal:GOALS.entrySet())for(var item:goal.getValue()){
            var q=plan(supply(Map.of(item,1)),goal.getKey());
            assertEquals(Set.of(item),q.held());
            assertFalse(q.done());
            assertTrue(q.steps().isEmpty() && q.input().isEmpty());
        }
        assertThrows(IllegalArgumentException.class,()->plan(supply(Map.of()),"unsupported"));
    }
    @Test void seeThenSpendTheSameStarFiber(){
        var q=plan(supply(Map.of(STAR,1,FABRIC_ID,2,STEEL,1)),"woven","focus");
        assertEquals(Map.of(STAR,1,FABRIC_ID,2,STEEL,1),q.input());
        assertTrue(q.missing().isEmpty() && q.shareFiber());
        assertEquals(List.of(FIBER,WOVEN),q.steps().stream().map(Step::product).toList());
        assertEquals(Map.of(WOVEN,1),q.leftover());
        var wire=plan(supply(Map.of(STAR,1,THREAD,8,WIRE,1)),"woven","focus");
        assertEquals(Map.of(FIBER,1),wire.leftover());
        assertEquals(Map.of(STAR,1,THREAD,8,WIRE,1),wire.input());
        assertTrue(wire.shareFiber());
    }
    @Test void preMilestoneFloorProtectsBothMaterials(){
        for(int count=0;count<=6;count++){
            var s=new Stock(Map.of(FABRIC_ID,count,THREAD,20,STAR,1),Set.of(STAR_LOOM),EQUIPMENT,Map.of(),true);
            assertEquals(Math.max(0,2-Math.max(0,count-4)),plan(s,"focus").missing().getOrDefault(FABRIC_ID,0));
            var direct=new Stock(s.items(),Set.of(DIRECT),EQUIPMENT,Map.of(),true);
            assertEquals(Math.max(0,8+Math.max(0,4-count)*4-20),plan(direct,"focus").missing().getOrDefault(THREAD,0));
        }
        assertTrue(plan(supply(Map.of(FABRIC_ID,2,STAR,1)),"focus").missing().isEmpty());
    }
    @Test void oneSlateBatchCoversTwoSigilsAndItsDustIsNotFree(){
        var q=plan(supply(Map.of(BASE,8,DUST,9,MYTHIC,1,"minecraft:dragon_breath",1,"minecraft:amethyst_shard",1)),
                    "socket","refine");
        assertTrue(q.missing().isEmpty());
        assertEquals(9,q.input().get(DUST));
        assertEquals(1,q.leftover().get(SLATE)); // three for socketing, four for enhancement
        assertEquals(2,q.leftover().get(SOCKET));
        assertEquals(3,q.leftover().get(REFINE));
        assertEquals(1,q.steps().stream().filter(a->a.product().equals(SLATE)).count());
    }
    @Test void blanksAndSlatesAreNeverDoubleSpent(){
        for(int n=0;n<=7;n++){
            var s=new Stock(Map.of(BLANK,n,SLATE,2),Set.of(HOLE_AUTO,UPGRADE_AUTO,PRESS,SLATES),EQUIPMENT,Map.of(),false);
            var q=plan(s,"refine","socket");
            assertEquals(n,q.input().getOrDefault(BLANK,0));
            assertEquals(Math.min(2,7-n),q.input().getOrDefault(SLATE,0));
            assertEquals(n<5?9:8,q.input().get(DUST));
        }
    }
    @Test void finishedSimpleTableAvoidsTwoMoreDust(){
        var base=Map.of(EPIC,2,NETHER,1,START,1,"minecraft:nether_bricks",3);
        var q=plan(supply(base),"refine");
        assertEquals(base,q.input());
        assertEquals(TABLE,q.steps().get(0).product());
        assertEquals(2,plan(new Stock(Map.of(),Set.of(REFORGE,SIMPLE),EQUIPMENT,Map.of(),false),"refine").missing().get(DUST));
    }
    @Test void pearlCanSpareDustOrBlazePowder(){
        var s=Map.of(EVIL,2,EM,1,CRY,1,ENDER,1,DUST,1);
        assertEquals(s,plan(supply(s),"focus").input());
        assertEquals(2,plan(new Stock(Map.of(),Set.of(MAGIC),EQUIPMENT,Map.of(),false),"focus").input().get(BLAZE));
    }
    @Test void sheetStillRequiresFluidAndTwoPresses(){
        var q=plan(supply(Map.of(POWDER,1)),"sheet");
        assertEquals(500,q.lava());
        assertTrue(q.missing().isEmpty());
        var off=plan(new Stock(Map.of(),Set.of(),Set.of(),Map.of(),false),"sheet","socket");
        assertEquals(Set.of(SHEET,SOCKET),off.direct());
        assertTrue(off.steps().isEmpty());
    }
    @Test void alloyChoicesPriceActualInputsOnly(){
        var bag=Map.of("silentgear:azure_silver_ingot",4,"minecraft:gold_ingot",2,ENDER,1);
        var q=plan(supply(bag),"alloy");
        assertEquals(bag,q.input());
        assertEquals(ForgeSupply.AZURE,q.steps().get(0).product());
        assertEquals(Map.of(),plan(supply(bag),"alloy").missing());
        assertFalse(plan(supply(bag),"alloy","focus").missing().isEmpty());
    }
    @Test void tripNetIsAFilteredSubsetOfUsedStock(){
        var haul=new HaulPlan(Map.of(),Map.of(),Map.of(),
                Map.of(HaulPlan.unit(STAR),3,HaulPlan.unit(DUST),4,HaulPlan.unit(THREAD),8),List.of(),Map.of());
        var bill=Map.of(STAR,1,DUST,9,THREAD,12,WIRE,1,STEEL,2);
        var missing=Map.of(DUST,7,THREAD,1);
        assertEquals(Map.of(STAR,1,DUST,2,THREAD,8),MasterReturn.match(haul,bill,missing));
        assertTrue(MasterReturn.match(haul,bill,bill).isEmpty());
        assertEquals(4,haul.raw(DUST));
    }
    @Test void everySubsetKeepsBoundedPositiveBills(){
        var keys=GOALS.keySet().stream().sorted().toList();
        for(int mask=0;mask<64;mask++){
            var goals=new HashSet<String>();
            for(int i=0;i<keys.size();i++)if((mask&(1<<i))!=0)goals.add(keys.get(i));
            var all=choices(supply(Map.of()),goals);
            // Two alloys, four weaves, three fiber inputs, two sockets, three upgrades and three focus methods.
            assertTrue(all.size()<=2*4*3*2*3*3 && !all.isEmpty());
            for(var q:all){
                assertEquals(goals,q.pending());
                assertEquals(q.input(),q.missing());
                assertTrue(q.input().values().stream().allMatch(n->n>0));
                assertTrue(ORDER.compare(all.get(0),q)<=0);
            }
        }
    }
}
