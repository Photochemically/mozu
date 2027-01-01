package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.MasterGoods.*;
import static dev.expedition.exchange.SourceMap.*;
import static dev.expedition.exchange.SourceMap.Place.WORKSHOP;
import static dev.expedition.exchange.SourceMap.Place.OTHER;
import static dev.expedition.exchange.SourceMap.Place.END;
import static dev.expedition.exchange.SourceMap.Place.DOORS;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.ForgeSupply.ORE;

class SourceMapTest {
    @Test void specialDropsAreConditionalAndNotAChestGuarantee(){
        var order=rank(Map.of(STAR,2,EVIL,2,ORE,1));
        assertEquals(END,order.get(0).place());
        assertEquals(Set.of(STAR),order.get(0).drops());
        assertEquals(Set.of(ORE),order.get(0).chances());
        assertEquals(Place.WITHER,order.get(1).place());
        assertNull(order.get(1).kit());
        assertTrue(order.stream().allMatch(s->s.place().hint.contains("诅咒")));
    }
    @Test void foundationReserveDoesNotAbsorbRepeatedBarrelWithdrawals(){
        var inputs=Map.of(MidGoods.THREAD,4,MidGoods.FABRIC_ID,1,STAR,1);
        var quote=SourceBill.price(inputs,Map.of(),0,null,Map.of());
        assertEquals(inputs,quote.protect(false).eligible());
        assertEquals(Map.of(STAR,1),quote.protect(true).eligible());
        assertEquals(inputs,quote.protect(true).missing());
    }
    @Test void pinnedBiomesRecipesAndDungeonLootExist() throws Exception {
        for(var metal:SourceBill.METALS){
            String dim=metal.key().equals("crimson_iron")?"nether":"end";
            var inject=MidRecipeTest.source("silentgear:"+dim+"_ores","forge/biome_modifier");
            assertEquals("#minecraft:is_"+dim,inject.get("biomes").getAsString());
            assertEquals("silentgear:"+metal.key()+"_ore",inject.get("features").getAsString());
            assertEquals("underground_ores",inject.get("step").getAsString());
            var ore=MidRecipeTest.source(inject.get("features").getAsString(),"worldgen/placed_feature");
            assertTrue(ore.has("feature"));
            for(boolean blast:List.of(false,true)){
                var r=MidRecipeTest.source(metal.recipe(blast),"recipes");
                assertEquals(blast?"minecraft:blasting":"minecraft:smelting",r.get("type").getAsString());
                assertEquals(blast?100:200,r.get("cookingtime").getAsInt());
                assertEquals(metal.ingot(),r.get("result").getAsString());
                assertEquals(metal.raw(),MidRecipeTest.key(r.getAsJsonObject("ingredient")));
            }
        }
        var dd=MidRecipeTest.source("dimdoors:dungeon_chest","loot_tables");
        assertTrue(dd.getAsJsonArray("pools").toString().contains(MidGoods.THREAD));
    }
    @Test void oneRawOreCanOnlyReplaceOneIngotAcrossBothProjects(){
        var iron=SourceBill.METALS.get(0);
        var industry=new MasterPlan.Plan(Map.of(),Map.of(iron.ingot(),4),Set.of(),List.of(),Map.of(),Set.of(),Set.of(),Set.of(),false,500);
        for(int have=0;have<=12;have++){
            var q=SourceBill.price(Map.of(iron.ingot(),4),Map.of(ENDER,1),2,industry,Map.of(iron.raw(),have));
            assertEquals(Math.min(8,have),q.smelt().getOrDefault(iron.raw(),0));
            assertEquals(Math.max(0,8-have),q.missing().getOrDefault(iron.ingot(),0));
            assertEquals(1,q.eligible().get(ENDER));
            assertEquals(2,q.manual());
            assertTrue(q.equipment());
        }
    }
    @Test void returnEvidenceOnlyUsesMaterialsAlreadyAppliedAndNeverReducesTheGapAgain(){
        var metal=SourceBill.METALS.get(1);
        var study=new MasterPlan.Plan(Map.of(DUST,5,FE,4,metal.ingot(),4),Map.of(DUST,3,metal.ingot(),4),
            Set.of(),List.of(),Map.of(),Set.of(),Set.of(),Set.of(),false,0);
        var q=SourceBill.price(Map.of(ORE,2),Map.of(),0,study,Map.of(metal.raw(),3));
        var combined=q.withWorkshop(Map.of(DUST,1,ORE,1,"other:untrusted",2));
        assertEquals(Map.of(metal.raw(),3,DUST,3,ORE,1),combined.applied());
        assertEquals(Map.of(ORE,2,DUST,3,metal.ingot(),1),combined.missing());
        assertEquals(q.eligible(),combined.eligible());
    }
    @Test void neverMergeDirectAndProcessedViews(){
        var target=new ForgePlan.Plan(0,0,Map.of(),Map.of(ForgeGuide.INGOT,new ForgePlan.Use(6,0,0,0,1)),5,0);
        var owned=Map.of(ForgeGuide.INGOT,1,ORE,3);
        var raw=ForgeSupply.expand(target,owned,s->List.of(new ForgeSupply.Machine("炉",1,0)));
        var parts=ForgeSupply.expand(target,owned,s->List.of());
        assertEquals(Map.of(ORE,2),SupplyChoice.shortages(raw));
        assertEquals(Map.of(ForgeGuide.INGOT,5),SupplyChoice.shortages(parts));
        assertTrue(SourceBill.limit(SupplyChoice.shortages(raw),SupplyChoice.shortages(parts)).isEmpty());
    }
    @Test void aLargeRandomStackDoesNotOutrankAConcreteMiningGoal(){
        var list=rank(Map.of(ORE,48,"minecraft:netherite_scrap",1,ForgePlan.MECHANISM,1,"other:unknown",1));
        assertEquals(List.of(WORKSHOP,Place.NETHER,END,OTHER),list.stream().map(Stop::place).toList());
        assertEquals(Mode.MINE,list.get(1).kit());
        assertEquals(Mode.PATH,list.get(2).kit());
        assertEquals(Set.of(ORE),list.get(2).chances());
        assertNull(list.get(0).kit());
        assertNull(list.get(3).kit());
        assertTrue(rank(Map.of()).isEmpty());
    }
    @Test void oneDestinationForSeveralMaterialsDoesNotImplyOneLootTable(){
        var shell="minecraft:shulker_shell";
        var azure="silentgear:azure_silver_ingot";
        var list=rank(Map.of(ORE,1,shell,2,azure,5,"minecraft:blaze_rod",8,MidGoods.THREAD,9,"minecraft:dragon_breath",1));
        assertEquals(4,list.size());
        assertEquals(END,list.get(0).place());
        assertEquals(Set.of(shell),list.get(0).drops());
        assertEquals(Set.of(ORE),list.get(0).chances());
        assertEquals(1,list.get(0).reliable());
        assertEquals(Mode.MINE,rank(Map.of(azure,1)).get(0).kit());
        assertEquals(Mode.RUIN,rank(Map.of(BLAZE,4)).get(0).kit());
        assertEquals(DOORS,list.get(3).place());
        assertEquals(Mode.PATH,list.get(3).kit());
    }
    @Test void everyDeficitRetainsItsIdentityAndAmount(){
        var gap=new HashMap<String,Integer>();
        int n=1;
        for(var id:SourceBill.STOCK)gap.put(id,n++);
        gap.put(BASE,2);gap.put(EM,10);
        var read=new TreeMap<String,Integer>();
        for(var stop:rank(gap))stop.items().forEach((id,count)->assertNull(read.put(id,count)));
        assertEquals(gap,read);
        var eligible=SourceBill.price(gap,Map.of(),0,null,Map.of()).eligible();
        assertFalse(eligible.containsKey(BASE));
        assertFalse(eligible.containsKey(EM));
        assertEquals(SourceBill.STOCK,eligible.keySet());
    }
}
