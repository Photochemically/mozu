package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.MasterGoods.*;
import static dev.expedition.exchange.MasterCraft.*;
import static dev.expedition.exchange.MidGoods.*;
import static dev.expedition.exchange.StudyRoute.*;
import static dev.expedition.exchange.WorkFloor.*;
import static dev.expedition.exchange.RepairRosterTest.*;

class StudyRouteTest {
    static final SourceBill.Metal RED=SourceBill.METALS.get(0), BLUE=SourceBill.METALS.get(1);
    static WorkFloor floor(String... blocks){
        var map=new LinkedHashMap<At,Node>();
        for(int i=0;i<blocks.length;i++){
            var id=blocks[i];
            map.put(new At(i+1,2,0),new Node(id,Power.TURNING,0,"north"));
            if(id.equals(RAM)||id.equals(MIXER))map.put(new At(i+1,0,0),new Node(BASIN,Power.UNKNOWN,1,""));
        }
        return new WorkFloor(map,Set.of());
    }
    static Budget budget(WorkFloor floor,Map<String,Integer> items,boolean protect,Map<String,Integer> routine,
                         Map<SourceBill.Metal,Ore> ore){
        var stock=new MasterPlan.Stock(items,EnumSet.allOf(MasterCraft.class),floor.equipment(),
                Map.of(ForgePlan.CRIMSON,"电弧炉或加热搅拌",ForgeSupply.AZURE,"电弧炉"),protect);
        return new Budget(stock,floor,ore,Map.of(),routine,false);
    }
    static Cost first(WorkFloor floor,Map<String,Integer> items,String... goals){
        return budget(floor,items,false,Map.of(),Map.of()).rank(Set.of(goals)).get(0);
    }
    @Test void onlyScarcePhysicalPlainStockIsSetAsideAtOrBelowTwentyPercent(){
        var care=StudyCare.plan(List.of(plain("手",399),advanced("胸",400)),Map.of(PART,1,GOOD,20),Set.of(),false);
        assertEquals(Map.of(PART.id(),1),care.urgent());
        assertTrue(care.routine().isEmpty());
        var held=care.exclude(Map.of(PART.id(),2));
        assertEquals(0,MasterPlan.remaining(held,PART.id(),2));
        assertEquals(2,MasterPlan.remaining(held,PART.id(),3));
        assertEquals(Map.of(PART.id(),1),care.urgent());
        var optional=StudyCare.plan(List.of(plain("手",399),advanced("胸",400)),Map.of(PART,1,GOOD,20),Set.of("胸"),true);
        assertEquals(Map.of(PART.id(),1),optional.routine());
        assertTrue(optional.urgent().isEmpty());
        assertTrue(optional.limited());
        assertEquals(StudyCare.NONE,StudyCare.plan(List.of(plain("胸",420)),Map.of(PART,10),Set.of("胸"),false));
    }
    @Test void unrecognizedRepairsNeverCreateAnImaginaryBill(){
        var care=StudyCare.plan(List.of(new RepairRoster.Job("手",10,10,List.of())),Map.of(PART,20),Set.of(),false);
        assertTrue(care.limited());assertTrue(care.urgent().isEmpty());assertTrue(care.routine().isEmpty());
    }
    @Test void reservedPartSatisfiesPossessionButNotConsumption(){
        var care=new StudyCare(Map.of(STEEL_ID,1),Map.of(),false);
        var mid=new MidPlan.Stock(Map.of(),0,Set.of(),Set.of(),List.of(),Set.of(),Map.of(),care);
        assertTrue(mid.owns(STEEL_ID));
        assertFalse(mid.has(STEEL_ID));
        var q=MidPlan.best(MidPlan.options(MidPlan.Way.INDUSTRY,Set.of("component"),mid,true,null));
        assertTrue(q.prepared());assertTrue(q.jobs().isEmpty());
        var stock=new MasterPlan.Stock(Map.of(WIRE,1),Set.of(WIRE_LOOM),Set.of(LOOM),Map.of(),false,Set.of(FIBER));
        var path=new Budget(stock,floor(LOOM),Map.of(),Map.of(FIBER,1),Map.of(),false)
                .rank(Set.of("focus","woven")).get(0);
        assertTrue(path.plan().held().contains(FIBER));
        assertEquals(Map.of(FIBER,1),path.shortage());
    }
    @Test void oneFabricAndFourThreadsUseOneRealBatchThenWaitForCollection(){
        var f=floor(LOOM);
        var c=first(f,Map.of(FABRIC_ID,1,THREAD,4,STAR,1,WIRE,1),"focus","woven");
        assertEquals(0,c.gaps());assertTrue(c.plan().shareFiber());
        assertEquals(List.of(WEAVE_BASE,STAR_LOOM,WIRE_LOOM),c.plan().steps().stream().map(MasterPlan.Step::recipe).toList());
        assertEquals(Map.of(FABRIC_ID,1),StudyView.intermediates(c.plan()));
        assertEquals(1,StudyView.visits(c.plan(),f).size());
        var order=new WorkOrder(f);
        order.research(c.plan());
        assertEquals(FABRIC_ID,order.best().product());assertEquals(1,order.best().batches());
        assertEquals(Map.of(THREAD,4),order.best().inputs());
        assertEquals(FIBER,first(f,Map.of(FABRIC_ID,2,STAR,1,WIRE,1),"woven").plan().steps().get(0).product());
    }
    @Test void basinPressDoesNotRequireADepotAndHotMixerCanSkipFabric(){
        var f=floor(RAM,LOOM);
        var stock=new MasterPlan.Stock(Map.of(FABRIC_ID,1,THREAD,4,STAR,1,WIRE,1),
            Set.of(COMPACT_BASE,STAR_LOOM,WIRE_LOOM),f.equipment(),Map.of(),false);
        var c=new Budget(stock,f,Map.of(),Map.of(),Map.of(),false).rank(Set.of("woven")).get(0);
        assertEquals(0,c.gaps());assertTrue(c.plan().equipment().isEmpty());
        assertEquals(COMPACT_BASE,c.plan().steps().get(0).recipe());
        assertEquals(2,StudyView.visits(c.plan(),f).size());
        var direct=first(floor(MIXER),Map.of(THREAD,8,STAR,1,WIRE,1),"woven");
        assertEquals(0,direct.gaps());assertEquals(DIRECT,direct.plan().steps().get(0).recipe());
    }
    @Test void neverBorrowEarlierFabricOrWeaveFromPartialOrUnverifiedSupplies(){
        var f=floor(LOOM);
        var a=budget(f,Map.of(FABRIC_ID,5,THREAD,3,STAR,1,WIRE,1),true,Map.of(),Map.of());
        assertTrue(a.rank(Set.of("woven")).stream().allMatch(c->c.gaps()>0));
        var b=budget(f,Map.of(FABRIC_ID,5,THREAD,4,STAR,1,WIRE,1),true,Map.of(),Map.of());
        assertEquals(0,b.rank(Set.of("woven")).get(0).gaps());
        var stock=new MasterPlan.Stock(b.stock().items(),Set.of(STAR_LOOM,WIRE_LOOM),Set.of(LOOM),Map.of(),true);
        var c=new Budget(stock,f,Map.of(),Map.of(),Map.of(),false).rank(Set.of("woven")).get(0);
        assertEquals(Map.of(FABRIC_ID,1),c.shortage());
    }
    @Test void protectAnOptionalRepairOnlyWhenAlternativesAreComparable(){
        var f=floor(LOOM);
        var b=budget(f,Map.of(FIBER,2,WIRE,1,STEEL,1),false,Map.of(WIRE,1),Map.of());
        var ranked=b.rank(Set.of("woven"));
        assertEquals(PLATE_LOOM,ranked.get(0).plan().steps().get(0).recipe());
        assertTrue(ranked.get(0).tradeoff().isEmpty());
        var wire=budget(f,Map.of(FIBER,1,WIRE,1),false,Map.of(WIRE,1),Map.of()).rank(Set.of("woven")).get(0);
        assertEquals(0,wire.gaps());
        assertEquals(Map.of(WIRE,1),wire.tradeoff());
        assertTrue(budget(f,Map.of(FIBER,1,WIRE,2),false,Map.of(WIRE,1),Map.of())
                .rank(Set.of("woven")).get(0).tradeoff().isEmpty());
    }
    @Test void workshopAndStudyShareOreOnceAcrossSmeltingAndBlasting(){
        var ore=Map.of(RED,new Ore(5,true,true),BLUE,new Ore(2,false,true));
        var gaps=Map.of(RED.ingot(),3,BLUE.ingot(),3);
        var allocation=allocate(ore,gaps);
        assertEquals(Map.of(RED.raw(),3,BLUE.raw(),2),allocation.smelt());
        assertEquals(Map.of(BLUE.ingot(),1),allocation.missing());
        var rest=allocation.remaining();
        assertEquals(Map.of(RED,new Ore(2,true,true)),rest);
        var f=floor(FURNACE,MIXER);
        var b=budget(f,Map.of("minecraft:blaze_rod",2,"minecraft:magma_cream",1),false,Map.of(),rest);
        var cost=b.rank(Set.of("alloy")).get(0);
        assertEquals(Map.of(RED.ingot(),2),cost.shortage());
        assertEquals(Map.of(RED.raw(),2),cost.smelt());
        assertEquals(0,cost.barriers());assertEquals(1,cost.pendingChecks());
        assertEquals(4,cost.plan().missing().get(RED.ingot()));
        var finalBill=SourceBill.price(gaps,Map.of(),0,cost.plan(),Map.of(RED.raw(),5,BLUE.raw(),2));
        assertEquals(Map.of(RED.ingot(),2,BLUE.ingot(),1),finalBill.missing());
        assertEquals(Map.of(RED.raw(),5,BLUE.raw(),2),finalBill.smelt());
        assertThrows(IllegalArgumentException.class,()->new Ore(1,false,false));
    }
    @Test void usableOreChangesWhichAlloyToStudyButCannotFeedTheMixerYet(){
        var f=floor(OVEN,MIXER,ARC);
        var items=Map.of("minecraft:blaze_rod",2,"minecraft:magma_cream",1,
                BLUE.ingot(),3,"minecraft:gold_ingot",2,ENDER,1);
        assertTrue(first(f,items,"alloy").plan().input().containsKey(BLUE.ingot()));
        var b=budget(f,items,false,Map.of(),Map.of(RED,new Ore(4,true,false)));
        var c=b.rank(Set.of("alloy")).get(0);
        assertEquals(0,c.gaps());assertEquals(Map.of(RED.raw(),4),c.smelt());
        var order=new WorkOrder(f);
        order.research(c.plan());order.smelt(RED,4,4,true,false);
        assertEquals(RED.ingot(),order.best().product());assertEquals(OVEN,Tool.SMELT.block);
        assertEquals(Tool.SMELT.label,order.best().site().station());
    }
    @Test void preferOneVisitWhenTwoWorkshopsAreEquallyReady(){
        var f=floor(LOOM,MIXER);
        var stock=new MasterPlan.Stock(Map.of(FABRIC_ID,2,STAR,1,WIRE,1),
                Set.of(STAR_LOOM,STAR_MIX,WIRE_MIX),f.equipment(),Map.of(),false);
        var ranked=new Budget(stock,f,Map.of(),Map.of(),Map.of(),false).rank(Set.of("woven"));
        assertEquals(STAR_MIX,ranked.get(0).plan().steps().get(0).recipe());
        assertEquals(1,ranked.get(0).visits());
        assertEquals(2,ranked.get(1).visits());
    }
    @Test void fullSetOfGoalsHasAStableChoiceEvenWhenThereIsNoStockOrWorkstation(){
        var f=floor();
        var b=budget(f,Map.of(),true,Map.of(),Map.of());
        var ranked=b.rank(MasterGoods.GOALS.keySet());
        assertFalse(ranked.isEmpty());
        assertEquals(ranked.get(0),b.rank(MasterGoods.GOALS.keySet()).get(0));
        for(var option:ranked){
            assertTrue(option.gaps()>0);
            assertEquals(option.visits(),StudyView.visits(option.plan(),f).size());
            assertTrue(option.smelt().isEmpty());
        }
        var complete=b.rank(Set.of()).get(0);
        assertTrue(complete.plan().done());assertEquals(0,complete.gaps());
    }
    @Test void existingSimpleTableAndSlateBypassEarlierRecipes(){
        var f=floor(BENCH);
        var upgrade=first(f,Map.of(START,1,NETHER,1,EPIC,2,"minecraft:nether_bricks",3),"refine");
        assertEquals(Map.of(START,1),StudyView.intermediates(upgrade.plan()));
        assertEquals(1,upgrade.plan().steps().size());assertEquals(TABLE,upgrade.plan().steps().get(0).product());
        var socket=first(f,Map.of(SLATE,3,DUST,4,"minecraft:dragon_breath",1,"minecraft:amethyst_shard",1),"socket");
        assertEquals(0,socket.gaps());assertEquals(Map.of(SLATE,3),StudyView.intermediates(socket.plan()));
        assertEquals(1,socket.plan().steps().size());
    }
    @Test void allForgeTargetsHaveConcreteCommandsWithoutArbitraryTrackNames(){
        var tree=new com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack>();
        tree.register(ForgeDesk.commands());
        for(String scope:List.of("care","all","fill","helmet","chestplate","leggings","boots"))
            for(String extra:List.of("","eye","sight","both"))
                for(String track:List.of("industry","arcana","both")){
                    var job=SupplyJob.forge(scope,extra).study(track);
                    for(String path:List.of(job.detail(),job.command(),job.command()+" next",job.command()+" pin",
                            job.command()+" check",job.command()+" take")){
                        var parsed=tree.parse(path,(net.minecraft.commands.CommandSourceStack)null);
                        assertFalse(parsed.getReader().canRead(),path);
                        assertNotNull(parsed.getContext().getCommand(),path);
                    }
                }
        assertThrows(IllegalArgumentException.class,()->SupplyJob.forge("care","").study("all"));
    }
}
