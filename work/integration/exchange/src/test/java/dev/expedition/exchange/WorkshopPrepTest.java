package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.MidGoods.*;
import static dev.expedition.exchange.MidPlan.*;
import static dev.expedition.exchange.MidPlan.Way.*;
import static dev.expedition.exchange.MidWorkshopTest.*;
import static dev.expedition.exchange.WorkFloor.*;
import static dev.expedition.exchange.WorkshopNext.Kind.*;
import static dev.expedition.exchange.WorkshopPrep.*;

class WorkshopPrepTest {
    private static final String PAPER="minecraft:paper",DUST="immersiveengineering:dust_wood",CANE="minecraft:sugar_cane",
        WHEAT="minecraft:wheat", BREAD="minecraft:bread",LOG="minecraft:oak_log",ROD="#forge:rods/wooden",WRAP=FieldRation.WRAP;
    private static List<Route> recipes(String id){
        return switch(id){
            case BOARD -> List.of(new Route("minecraft:oak_planks",4,HAND,Map.of(LOG,1)));
            case ROD -> List.of(new Route("minecraft:stick",4,HAND,Map.of(BOARD,2)));
            case BENCH -> List.of(new Route(BENCH,1,HAND,Map.of(BOARD,4)));
            case IRON -> List.of(new Route("create:iron_sheet",1,RAM,Map.of(IRON_BAR,1)));
            case "minecraft:iron_nugget" -> List.of(new Route(id,9,HAND,Map.of(INGOT,1)));
            case PAPER -> List.of(new Route(id,3,BENCH,Map.of(CANE,3)),
                new Route(id,2,PRESS_LINE,Map.of(DUST,4),"水",1000),new Route(id,2,PRESS_LINE,Map.of(WRAP,4),"水",1000));
            case BREAD -> List.of(new Route(id,1,BENCH,Map.of(WHEAT,3)));
            case "create:sweet_roll" -> List.of(new Route(id,1,SPOUT,Map.of(BREAD,1),"牛奶",250));
            case "create:bar_of_chocolate" -> List.of(new Route(id,1,PRESS_LINE,Map.of(),"液态巧克力",100));
            default -> List.of();
        };
    }
    private static final Map<At,Node> press=Map.of(A,node(RAM),B,node(BASIN));
    private static Quote need(String id,int n,Map<String,Integer> held){
        var bill=new HashMap<>(held);
        bill.put(id,n);
        return new Quote(INDUSTRY,List.of(),bill,Map.of(id,n),Set.of(),List.of(),null,0,2,Level.READY);
    }
    private static Step prepare(Stock s,Quote q){return new WorkshopPrep(s,WorkshopPrepTest::recipes).plan(q);}
    private static WorkshopNext next(Stock s,Way way,String... goals){
        var pending=Set.of(goals);
        return WorkshopNext.choose(s,options(way,pending,s,true,FieldRation.MINE),pending,true,new WorkshopPrep(s,WorkshopPrepTest::recipes));
    }
    @Test void kitInsteadOfASecondTripForTheBench(){
        var bag=Map.of(HEMP,8,ROD,1,BOARD,4);
        var s=stock(bag,Map.of());
        var n=next(s,TRIP,"cloth");
        assertEquals(PREPARE,n.kind());
        assertEquals(BENCH,n.prep().route().output());
        assertEquals(Map.of(BOARD,4),n.prep().costs());
        assertEquals(Level.PLACE,next(stock(bag,Map.of(),BENCH),TRIP,"cloth").job().site().level());
        assertEquals(Level.READY,next(stock(bag,Map.of(A,node(BENCH))),TRIP,"cloth").job().site().level());
    }
    @Test void treeToTableToFoodNoForecastCredit(){
        var bag=new HashMap<>(Map.of(WRAP,1,FieldRation.MINE.hand,1,WHEAT,3,LOG,1));
        var s=stock(bag,Map.of());
        var a=next(s,TRIP,"ration");
        assertEquals("minecraft:oak_planks",a.prep().route().output());
        assertEquals(0,s.count(BREAD));
        bag.remove(LOG);bag.put(BOARD,4);
        assertEquals(BENCH,next(stock(bag,Map.of()),TRIP,"ration").prep().route().output());
        bag.remove(BOARD);
        var blocks=Map.of(A,node(BENCH),B,node(SPOUT),B.down(2),node(DEPOT));
        assertEquals(BREAD,next(stock(bag,blocks),TRIP,"ration").prep().route().output());
        bag.remove(WHEAT);bag.put(BREAD,1);
        var milk=next(stock(bag,blocks),TRIP,"ration").prep();
        assertEquals(250,milk.route().mb());assertEquals(Level.VERIFY,milk.site().level());
        bag.remove(BREAD);bag.put(FieldRation.MINE.food,1);
        assertEquals(MAKE,next(stock(bag,blocks),TRIP,"ration").kind());
        bag.put(FieldRation.MINE.item,1);
        assertEquals(EAT,next(stock(bag,blocks),TRIP,"ration").kind());
    }
    @Test void lastWheatIsARealShortageNotAnAvailableBatch(){
        var s=stock(Map.of(WHEAT,2,WRAP,1,FieldRation.MINE.hand,1),Map.of(A,node(BENCH)));
        var step=next(s,TRIP,"ration").prep();
        assertEquals(Map.of(WHEAT,1),step.gap());
        assertEquals(0,step.made());assertTrue(step.shortBatch());
        assertEquals(FieldRation.MINE.food,step.goal());
        assertEquals(BREAD,step.route().output());
    }
    @Test void rationFiberAndTextileSurplusAreNotDoubleSpent(){
        var q=need(PAPER,3,Map.of(HEMP,8,WRAP,1));
        for(int tag=0;tag<=10;tag++)for(int hemp=0;hemp<=22;hemp++){
            var s=stock(Map.of(HEMP,tag,WRAP,hemp),press);
            var step=prepare(s,q);
            int free=Math.max(0,hemp-1-Math.max(0,8-tag));
            assertEquals(Math.min(2,free/4),step==null?0:step.runs());
            if(step!=null&&!step.shortBatch())assertTrue(step.costs().get(WRAP)<=free);
        }
    }
    @Test void paperRequiresTheRightPressAndShowsLiquidEvenWithTurningKinetics(){
        var q=need(PAPER,3,Map.of());
        var bag=Map.of(DUST,8);
        var step=prepare(stock(bag,press),q);
        assertEquals(4,step.made());assertEquals(2000,step.runs()*step.route().mb());
        assertEquals(Level.VERIFY,step.site().level());
        assertEquals(Level.ADJUST,prepare(stock(bag,Map.of(A,node(RAM),B,node(DEPOT))),q).site().level());
        var partial=prepare(stock(Map.of(DUST,7),press),q);
        assertEquals(2,partial.made());assertEquals(Map.of(DUST,4),partial.costs());
    }
    @Test void caneWinsOverWaterAndSharedBlueprintCopperIsKept(){
        var s=stock(Map.of(IRON,2,COPPER,2,IRON_BAR,1,ALUMINUM,1,BLUE_DYE,3,CANE,3,DUST,8),
            Map.of(A,node(RAM),B,node(BASIN),new At(2,0,0),node(BENCH),new At(3,0,0),node(WORKBENCH)));
        var kit=options(INDUSTRY,Set.of("component"),s,true,null).stream()
            .filter(q->q.jobs().stream().anyMatch(j->j.product().equals(PRINT))).findFirst().orElseThrow();
        var step=prepare(s,kit);
        assertEquals(Map.of(CANE,3),step.costs());
        assertEquals(2,kit.total().get(COPPER));assertEquals(3,kit.missing().get(PAPER));
        assertEquals(0,s.count(PAPER));
    }
    @Test void noRawMaterialCanBeBothAnExactAndTaggedInput(){
        var s=stock(Map.of(INGOT,1,IRON_BAR,1),Map.of(A,node(RAM),B,node(DEPOT)));
        assertNull(prepare(s,need(IRON,1,Map.of(INGOT,1))));
        assertNull(prepare(s,need("minecraft:iron_nugget",1,Map.of(IRON_BAR,1))));
        assertEquals(Level.READY,prepare(s,need(IRON,1,Map.of())).site().level());
        assertNull(prepare(stock(Map.of(INGOT,1),Map.of()),need("minecraft:iron_nugget",1,Map.of())));
    }
    @Test void preservePlanksAlreadyAllocatedToTheGemTable(){
        var q=need(ROD,1,Map.of(BOARD,4));
        assertNull(prepare(stock(Map.of(BOARD,4),Map.of()),q));
        assertEquals(Map.of(BOARD,1),prepare(stock(Map.of(BOARD,5),Map.of()),q).gap());
        assertEquals(4,prepare(stock(Map.of(BOARD,6),Map.of()),q).made());
        assertEquals(Map.of(LOG,1),prepare(stock(Map.of(BOARD,4,LOG,1),Map.of()),q).costs());
    }
    @Test void pressingAndFillingAreIndependentAndCarriedSupportIsRecognized(){
        var spout=new WorkFloor(Map.of(A,node(SPOUT),B,node(DEPOT)),Set.of());
        assertEquals(Level.VERIFY,spout.site(Tool.POUR).level());
        assertEquals(Level.ADJUST,spout.site(Tool.FILL).level());
        var spare=new WorkFloor(Map.of(A,node(RAM)),Set.of(DEPOT,BASIN));
        assertTrue(spare.site(Tool.PRESS).reason().contains("随身置物台"));
        assertTrue(spare.site(Tool.COMPACT).reason().contains("随身工作盆"));
        var bag=new WorkFloor(Map.of(),Set.of(SPOUT,DEPOT));
        assertTrue(bag.site(Tool.POUR).reason().contains("随身置物台"));
        assertEquals(Level.PLACE,bag.site(Tool.POUR).level());
        assertEquals(Level.FIND,bag.site(Tool.COMPACT).level());
    }
    @Test void liquidOnlyNeverLooksLikeFreeProduction(){
        var step=prepare(stock(Map.of(),press),need(FieldRation.PATH.food,2,Map.of()));
        assertTrue(step.costs().isEmpty());assertEquals(200,step.route().mb()*step.runs());
        assertEquals(Level.VERIFY,step.site().level());
        assertThrows(IllegalArgumentException.class,()->new Route(PAPER,1,HAND,Map.of()));
    }
    @Test void installedFurnaceDoesNotSatisfyTheBlastFurnaceIngredient(){
        var oven=new Route(FURNACE,1,BENCH,Map.of(OVEN,1,STONE,3,INGOT,5));
        var q=need(FURNACE,1,Map.of());
        var s=stock(Map.of(STONE,3,INGOT,5,IRON_BAR,5),Map.of(A,node(BENCH),B,node(OVEN)));
        var prep=new WorkshopPrep(s,id->id.equals(FURNACE)?List.of(oven):List.of());
        assertEquals(Map.of(OVEN,1),prep.plan(q).gap());
    }
    @Test void cyclesInvalidRecipesAndEmptySnapshotsDoNotCreateWork(){
        var s=stock(Map.of(),Map.of());
        var seen=new HashSet<String>();
        var prep=new WorkshopPrep(s,key->{
            assertTrue(seen.add(key));
            return List.of(new Route(key,1,HAND,Map.of(key.equals("a")?"b":"a",1)));
        });
        var q=need("a",2,Map.of());
        assertNull(prep.plan(q));assertNull(prep.plan(q));assertEquals(Set.of("a","b"),seen);
        assertNull(new WorkshopPrep(s,k->List.of()).plan(q));
        assertNull(prepare(new Stock(Map.of(DUST,4),0,Set.of(),Set.of(),List.of(),Set.of()),need(PAPER,1,Map.of())));
    }
    @Test void hiddenFutureProductsCannotEnableTheWrongRation(){
        var s=stock(Map.of(FieldRation.MINE.item,1,FieldRation.DIVE.item,1),Map.of());
        var goals=Set.of("ration");
        var list=options(TRIP,goals,s,true,FieldRation.DIVE);
        var a=WorkshopNext.choose(s,list,goals,true,new WorkshopPrep(s,k->fail()));
        assertEquals(FieldRation.DIVE.item,a.item());
        assertNull(WorkshopNext.choose(s,options(TRIP,Set.of(),s,true,null),Set.of(),true,new WorkshopPrep(s,k->fail())));
    }
    @Test void heldMilestonesAndOldRestrictionsPrecedeOptionalProduction(){
        var s=stock(Map.of(FABRIC_ID,4,DARK,1),Map.of());
        assertEquals(RECORD,next(s,Way.BASE,"materials").kind());
        var split=new Stock(s.items(),2,s.devices(),s.methods(),s.meals(),s.edible(),s.sites());
        assertEquals(MERGE,next(split,Way.BASE,"materials").kind());
        var early=stock(Map.of(FABRIC_ID,4,"minecraft:ender_pearl",1),Map.of(A,node(LOOM)));
        var goals=Set.of("pearl");
        assertEquals(WorkshopNext.Kind.BASE,WorkshopNext.choose(early,options(ARCANA,goals,early,false,null),goals,false,
            new WorkshopPrep(early,WorkshopPrepTest::recipes)).kind());
    }
    @Test void oneConversionCanSubstituteForAnAbsentPressButNotForTwoGaps(){
        var n="minecraft:iron_nugget";
        var blocks=Map.of(A,node(WORKBENCH));
        for(int ingots=0;ingots<=3;ingots++){
            var s=stock(Map.of(IRON_BAR,ingots,INGOT,ingots,COPPER,1),blocks,PRINT);
            var goals=Set.of("component");
            var choices=options(INDUSTRY,goals,s,true,null);
            assertTrue(best(choices).missing().containsKey(IRON));
            var choice=next(s,INDUSTRY,"component");
            if(ingots<2)assertNull(choice.other());
            else {
                assertEquals(PREPARE,choice.kind());
                assertEquals(n,choice.prep().route().output());
                assertEquals(18,choice.prep().made());
                assertEquals(Map.of(n,18),choice.other().missing());
                assertEquals(Map.of(INGOT,2),choice.prep().costs());
            }
        }
        assertNull(next(stock(Map.of(IRON_BAR,2,INGOT,2),blocks,PRINT),INDUSTRY,"component").other());
        assertNull(next(stock(Map.of(IRON_BAR,2,INGOT,2,COPPER,1),blocks),INDUSTRY,"component").other());
    }
    @Test void doNotSubstituteAForecastIntermediateOrSwitchDestinations(){
        var s=stock(Map.of(WHEAT,3),Map.of(A,node(BENCH)));
        var first=new Quote(TRIP,List.of(),Map.of(),Map.of(),Set.of(SPOUT),List.of(),FieldRation.MINE,0,3,Level.FIND);
        var second=new Quote(TRIP,List.of(),Map.of(FieldRation.MINE.food,1),Map.of(FieldRation.MINE.food,1),
            Set.of(),List.of(),FieldRation.MINE,0,3,Level.READY);
        var remote=new Quote(TRIP,List.of(),Map.of(BREAD,1),Map.of(BREAD,1),Set.of(),List.of(),FieldRation.DIVE,0,3,Level.READY);
        // A packed station keeps the main plan first while the competing plan is still a step short.
        var primary=new Quote(TRIP,List.of(),Map.of(),Map.of(),Set.of(),List.of(),FieldRation.MINE,0,3,Level.PLACE);
        var choices=List.of(primary,first,second,remote);
        assertSame(primary,best(choices));
        var next=WorkshopNext.choose(s,choices,Set.of("ration"),true,new WorkshopPrep(s,WorkshopPrepTest::recipes));
        assertNull(next.other());
    }
    @Test void avoidRebuildingAnInstalledGemStationEvenIfIngredientsAreAvailable(){
        var bag=Map.of(STONE,2,BOARD,4,"minecraft:shears",1,"apotheosis:gem_dust",1);
        assertEquals(TABLE,next(stock(bag,Map.of(A,node(BENCH),B,node(CUTTER))),ARCANA,"table").kind());
        assertEquals(MAKE,next(stock(bag,Map.of(A,node(BENCH))),ARCANA,"table").kind());
    }
    @Test void alternativeJobCannotSilentlyChangeTheTargetOrSpendAnAbsentBatch(){
        var s=stock(Map.of(STEEL,4,COPPER,1),Map.of(A,node(BENCH)));
        var iron=new Job(IRON_ID,1,BENCH,Map.of(IRON,1));
        var steel=new Job(STEEL_ID,1,BENCH,Map.of(STEEL,4,COPPER,1));
        var primary=new Quote(INDUSTRY,List.of(iron),iron.bill(),iron.bill(),Set.of(),List.of(),null,1,2,Level.READY);
        var fallback=new Quote(INDUSTRY,List.of(steel),steel.bill(),Map.of(POLISHED,1,IRON,1),Set.of(),List.of(),null,1,2,Level.READY);
        var choice=WorkshopNext.choose(s,List.of(primary,fallback),Set.of("component"),true,new WorkshopPrep(s,k->fail()));
        assertEquals(SUBSTITUTE,choice.kind());assertSame(fallback,choice.other());
        assertEquals(STEEL_ID,choice.job().job().product());
    }
    @Test void partialAndFullyAvailableRoutesStaySeparateAcrossRechecks(){
        for(int cane=0;cane<=9;cane++)for(int dust=0;dust<=12;dust++){
            var s=stock(Map.of(CANE,cane,DUST,dust),Map.of(A,node(RAM),B,node(BASIN),new At(1,2,3),node(BENCH)));
            var p=new WorkshopPrep(s,WorkshopPrepTest::recipes);
            var q=need(PAPER,3,Map.of());
            var step=p.plan(q);
            assertEquals(step,p.plan(q));
            if(cane>=3)assertEquals(Map.of(CANE,3),step.costs());
            else if(dust>=4)assertEquals(Math.min(2,dust/4),step.runs());
            else assertTrue(step==null||step.shortBatch());
        }
    }
    @Test void commandPathsPreserveAllDestinationsAndExistingProcurement(){
        var d=new com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack>();
        d.register(MidDesk.commands());
        var paths=new ArrayList<>(List.of("mid","mid cancel","mid industry buy","mid trip buy"));
        for(var w:Way.values()){
            var key=WorkshopDesk.path(w,null).substring(5);
            paths.add(key);paths.add(key+" more");
        }
        for(var r:FieldRation.values()){
            var key=WorkshopDesk.path(TRIP,r).substring(5);
            paths.add(key);paths.add(key+" more");paths.add(key+" buy");
        }
        for(String key:paths){
            var result=d.parse(key,(net.minecraft.commands.CommandSourceStack)null);
            assertFalse(result.getReader().canRead(),key);
            assertNotNull(result.getContext().getCommand(),key);
        }
    }
}
