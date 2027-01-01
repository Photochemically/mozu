package dev.expedition.exchange;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.MidGoods.*;
import static dev.expedition.exchange.MidRecipe.*;
import static dev.expedition.exchange.MidPlan.*;
import static dev.expedition.exchange.MidPlan.Way.*;
import dev.expedition.exchange.MidPlan.Stock;
import static dev.expedition.exchange.FieldRation.*;

class MidPlanTest {
    private static final Set<MidRecipe> ALL=EnumSet.allOf(MidRecipe.class);
    private static Stock bag(Set<String> devices,Object... pairs){
        var map=new HashMap<String,Integer>();
        for(int i=0;i<pairs.length;i+=2)map.put((String)pairs[i],(Integer)pairs[i+1]);
        var recipes=new ArrayList<Meal>();
        for(var food:FieldRation.values())for(var route:FieldRation.Route.values())recipes.add(new Meal(food,route));
        return new Stock(map,map.getOrDefault(FABRIC_ID,0),devices,ALL,recipes,EnumSet.allOf(FieldRation.class));
    }
    private static Quote first(Way way,Stock stock,String... missing){
        return best(options(way,Set.of(missing),stock,false,null));
    }
    @Test void catalogUsesOnlyLiveBranchesAndSharedRequirement() throws Exception {
        var original=Catalog.read(null,CatalogTest.choices());
        assertEquals(Set.of(BASE,INDUSTRY),MidDesk.enabled(original,true));
        var links=new com.google.gson.JsonObject();
        links.addProperty("schema",1);
        links.addProperty("craft",FieldPath.BASE+"handwork");
        links.addProperty("works",FieldPath.BASE+"provision");
        var full=original.withRoutes(CatalogTest.routes()).withFieldPath(links,true);
        assertEquals(EnumSet.allOf(Way.class),MidDesk.enabled(full,true));
        assertEquals(Set.of(BASE,INDUSTRY,ARCANA),MidDesk.enabled(full,false));
        assertEquals(Set.of(),MidDesk.enabled(Catalog.EMPTY,true));
        assertFalse(ARCANA.matches(List.of(List.of("pearl","table"))));
        assertFalse(INDUSTRY.matches(List.of(List.of("tube"),List.of("tube"))));
        assertTrue(TRIP.matches(List.of(List.of("cloth"),List.of("ration"),List.of("casing"))));
    }
    @Test void changingAnObjectiveUnderTheSameNameDisablesTheEstimate(){
        var raw="""
            {"trigger":"minecraft:inventory_changed","conditions":{"player":null,
              "items":[{"items":["born_in_chaos_v1:dark_metal_ingot"],"nbt":null,"count":null},
                       {"items":["dimdoors:stable_fabric"],"count":{"min":4},"durability":null}]}}
            """;
        var goal=com.google.gson.JsonParser.parseString(raw).getAsJsonObject();
        assertTrue(MidGoal.agrees("materials",goal));
        var rows=goal.getAsJsonObject("conditions").getAsJsonArray("items");
        rows.get(1).getAsJsonObject().getAsJsonObject("count").addProperty("min",5);
        assertFalse(MidGoal.agrees("materials",goal));
        var swap=com.google.gson.JsonParser.parseString("""
            {"trigger":"minecraft:inventory_changed","conditions":{"items":[
              {"items":["immersiveengineering:component_steel","immersiveengineering:component_iron"]}]}}
            """).getAsJsonObject();
        assertTrue(MidGoal.agrees("component",swap));
        assertFalse(MidGoal.agrees("tube",swap));
        swap.getAsJsonObject("conditions").addProperty("player","not a default player");
        assertFalse(MidGoal.agrees("component",swap));
        var eat=com.google.gson.JsonParser.parseString("""
            {"trigger":"minecraft:consume_item","conditions":{"item":{"count":null,"items":[
               "kubejs:expedition_ration_path","kubejs:expedition_ration_mine",
               "kubejs:expedition_ration_dive","kubejs:expedition_ration_ruin"]}}}
            """).getAsJsonObject();
        assertTrue(MidGoal.agrees("ration",eat));
        eat.getAsJsonObject("conditions").getAsJsonObject("item").getAsJsonArray("items").remove(0);
        assertFalse(MidGoal.agrees("ration",eat));
        assertFalse(MidGoal.agrees("ration",new com.google.gson.JsonObject()));
    }

    @Test void combinedChoiceCreditsReusedFabricWithoutMakingAllThreeBranchesMandatory(){
        var s=bag(Set.of(LOOM),THREAD,16,"minecraft:ender_pearl",1,DARK,1);
        var choices=new EnumMap<Way,List<Quote>>(Way.class);
        choices.put(BASE,options(BASE,BASE.criteria,s,false,null));
        choices.put(INDUSTRY,options(INDUSTRY,Set.of("tube"),s,false,null));
        choices.put(ARCANA,options(ARCANA,Set.of("pearl"),s,false,null));
        var both=closest(choices,s);
        assertTrue(both.prepared());
        assertEquals(ARCANA,both.way());
        assertEquals(Map.of(THREAD,16,"minecraft:ender_pearl",1),both.total());
        choices.remove(ARCANA);
        assertEquals(INDUSTRY,closest(choices,s).way());
        assertFalse(closest(choices,s).prepared());
    }

    @Test void fourInOneStackAndDarkMetalAreAPossessionCheck() {
        var bag=new Stock(Map.of(FABRIC_ID,5,DARK,1),3,Set.of(),ALL,List.of(),Set.of());
        var quote=first(BASE,bag,"materials");
        assertTrue(quote.prepared());
        assertFalse(quote.done());
        assertTrue(quote.notes().stream().anyMatch(s->s.contains("一叠")));
        assertTrue(quote.total().isEmpty());
        assertTrue(first(BASE,bag(Set.of())).done());
        assertFalse(first(BASE,bag(Set.of(),FABRIC_ID,4,DARK,1),"materials").done());
    }
    @Test void weavingUsesRealConstructionCostsOnlyOnce() {
        for(int n=0;n<=4;n++)for(boolean hasBlack:List.of(true,false))for(boolean hasLoom:List.of(true,false)){
            var bag=bag(hasLoom?Set.of(LOOM):Set.of(BENCH),FABRIC_ID,n,DARK,1,BLACK,hasBlack?1:0);
            var base=options(BASE,BASE.criteria,bag,false,null);
            var arc=options(ARCANA,Set.of("pearl"),bag,false,null);
            var total=together(base,arc,bag);
            int build=hasLoom?0:hasBlack?3:7;
            assertEquals(4*(4-n)+build,total.total().getOrDefault(THREAD,0),total.toString());
            assertEquals(hasLoom?0:1,total.jobs().stream().filter(j->j.product().equals(LOOM)).count());
            assertEquals(1,total.total().get("minecraft:ender_pearl"));
            assertFalse(total.total().containsKey(FABRIC_ID));
            assertFalse(total.total().containsKey(LOOM));
            assertTrue(total.total().values().stream().allMatch(k->k>0));
        }
    }
    @Test void noIdleLoomTaxWhenPressIsReadyAndPearlAlreadyEarned() {
        var s=bag(Set.of(BASIN,RAM),DARK,1,THREAD,16);
        var q=first(BASE,s,"materials");
        assertEquals(Map.of(THREAD,16),q.total());
        assertTrue(q.prepared());
        assertEquals(PRESS_LINE,q.jobs().get(0).station());
        assertEquals(4,q.jobs().get(0).runs());
        assertTrue(first(ARCANA,s).total().isEmpty());
        assertEquals(4,first(BASE,bag(Set.of(LOOM),DARK,1,FABRIC_ID,3),"materials").total().get(THREAD));
    }
    @Test void eachDarkMetalMethodDebitsJustOneSource() {
        var s=bag(Set.of(FURNACE,BENCH),FABRIC_ID,4,HEAP,1);
        assertEquals(Map.of(HEAP,1),first(BASE,s,"materials").total());
        var pieces="born_in_chaos_v1:pieceofdarkmetal";
        var nuggets="born_in_chaos_v1:dark_metal_nugget";
        for(var item:List.of(pieces,nuggets)){
            var q=first(BASE,bag(Set.of(FURNACE,BENCH),FABRIC_ID,4,item,9),"materials");
            assertEquals(Map.of(item,9),q.total());
            assertTrue(q.prepared());
        }
    }
    @Test void oneSharedPlateAcrossTwoBillsCannotBeSpentTwice() {
        var s=bag(Set.of(BENCH),IRON,4,COPPER,1,POLISHED,1);
        var q=first(INDUSTRY,s,"tube","component");
        assertEquals(5,q.total().get(IRON));
        assertEquals(Map.of(IRON,1),q.missing());
        assertFalse(q.prepared());
        var auto=first(INDUSTRY,bag(Set.of(CRAFTER),IRON,4,COPPER,1,POLISHED,1),"tube","component");
        assertTrue(auto.prepared());
        assertEquals(4,auto.total().get(IRON));
        var old=first(INDUSTRY,s,"component");
        assertTrue(old.prepared());
        assertEquals(4,old.total().get(IRON));
        assertFalse(old.total().containsKey(POLISHED));
    }
    @Test void foundMachinesChangeThePreferredRouteButNeedTheRightBlueprint() {
        for(String plate:List.of(IRON,STEEL)){
            for(var pair:Map.of(BENCH,4,CRAFTER,3,WORKBENCH,2).entrySet()){
                var devices=pair.getKey().equals(WORKBENCH)?Set.of(WORKBENCH,PRINT):Set.of(pair.getKey());
                var q=first(INDUSTRY,bag(devices,plate,pair.getValue(),COPPER,1),"component");
                assertEquals(Map.of(plate,pair.getValue(),COPPER,1),q.total());
                assertTrue(q.prepared());
            }
        }
        var stock=bag(Set.of(WORKBENCH),IRON,2,COPPER,1);
        assertFalse(first(INDUSTRY,stock,"component").prepared());
        var scrap=first(INDUSTRY,bag(Set.of(WORKBENCH,PRINT),"minecraft:iron_nugget",18,COPPER,1),"component");
        assertEquals(Map.of("minecraft:iron_nugget",18,COPPER,1),scrap.total());
    }
    @Test void aTableAlreadyAcquiredNeverGetsAnotherBill() {
        assertTrue(first(ARCANA,bag(Set.of()),"table").jobs().stream().noneMatch(j->j.product().equals(PEARL_ID)));
        var held=first(ARCANA,bag(Set.of(),SALVAGE,1),"table");
        assertTrue(held.jobs().isEmpty());
        assertFalse(held.done());
        var salvage=bag(Set.of(BENCH),COPPER,3,"minecraft:smithing_table",1,"minecraft:iron_pickaxe",1,
                "minecraft:iron_axe",1,"minecraft:lava_bucket",1,"apotheosis:gem_dust",2);
        assertEquals(SALVAGE,first(ARCANA,salvage,"table").jobs().get(0).product());
    }
    @Test void noCreditForRemovedRecipesOrMissingTools() {
        var missing=new Stock(Map.of(THREAD,64),0,Set.of(),Set.of(),List.of(),Set.of());
        assertEquals(Map.of(FABRIC_ID,4,DARK,1),first(BASE,missing,"materials").missing());
        assertEquals(Map.of(IRON_ID,1,TUBE_ID,1),first(INDUSTRY,missing,"tube","component").missing());
        assertFalse(first(TRIP,missing,"ration").prepared());
        assertThrows(IllegalArgumentException.class,()->first(ARCANA,missing,"unknown"));
    }
    @Test void mealAndClothShareOnlyUnspentHemp() {
        for(int n=0;n<=10;n++){
            var s=bag(Set.of(BENCH),WRAP,n,"#forge:rods/wooden",1,MINE.food,1,MINE.hand,1);
            var q=best(options(TRIP,Set.of("cloth","ration"),s,false,MINE));
            assertEquals(Math.max(0,9-n),q.units());
            assertEquals(n>=9,q.prepared());
        }
        var substitute=bag(Set.of(BENCH),HEMP,9,"#forge:rods/wooden",1,DIVE.food,1,DIVE.hand,1);
        assertEquals(Map.of(WRAP,1),best(options(TRIP,Set.of("cloth","ration"),substitute,false,DIVE)).missing());
    }
    @Test void tripMayUseAnyEdibleRationOrOneSpecificDestination() {
        for(var ration:FieldRation.values()){
            var s=bag(Set.of(BASIN,MIXER),ration.food,2,ration.basin,1,WRAP,1);
            var q=first(TRIP,s,"ration");
            assertEquals(ration,q.meal());
            assertTrue(q.prepared());
            assertEquals(MIX_LINE,q.jobs().get(0).station());
            var held=bag(Set.of(),ration.item,1);
            var step=first(TRIP,held,"ration");
            assertEquals(ration,step.meal());
            assertTrue(step.total().isEmpty());
            assertFalse(step.done());
            assertTrue(first(TRIP,held).done());
            var chosen=best(options(TRIP,Set.of("ration"),held,false,DIVE));
            assertEquals(DIVE,chosen.meal());
            assertEquals(ration==DIVE,chosen.prepared());
        }
    }
    @Test void earnedAndReadyPathsAvoidDuplicateWorkAndPrematurePearls() {
        var s=bag(Set.of(LOOM),FABRIC_ID,3,"minecraft:ender_pearl",1,MINE.item,1);
        var base=first(BASE,s,"materials");
        assertEquals(BASE,suggest(List.of(base,first(ARCANA,s,"pearl"))));
        assertEquals(TRIP,suggest(List.of(base,first(TRIP,s,"ration"))));
        assertEquals(BASE,suggest(List.of(base,first(INDUSTRY,s),first(TRIP,s,"ration"))));
        assertEquals(ARCANA,suggest(List.of(first(BASE,s),first(ARCANA,s,"pearl"))));
    }
    @Test void marketAdviceOnlyProtectsTheCommonMaterials() {
        var r=MidReserve.before(3,12);
        assertEquals(3,r.fabric());
        assertEquals(4,r.threads());
        assertEquals(2,r.left(THREAD,12,4,3));
        assertEquals(0,r.left(FABRIC_ID,3,2,1));
        assertEquals(3,r.left("minecraft:leather",12,4,3));
        assertEquals(1,MidReserve.before(6,20).left(FABRIC_ID,6,2,3));
        assertEquals(0,MidReserve.before(0,2).left(THREAD,2,2,1));
        assertEquals(3,MidReserve.NONE.left(THREAD,12,4,3));
        assertEquals(0,MidReserve.before(4,64).threads());
    }
}
