package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.MasterCraft.*;
import static dev.expedition.exchange.MasterGoods.*;
import static dev.expedition.exchange.MidGoods.*;
import static dev.expedition.exchange.WorkFloor.*;
import static dev.expedition.exchange.WorkFloorTest.*;
import static dev.expedition.exchange.ForgeGuide.*;

class WorkOrderTest {
    static final WorkFloor tables=floor(Map.of(origin,block(BENCH),new At(1,0,0),block(LOOM)));
    private static WorkOrder.Action study(WorkFloor floor,Map<String,Integer> stock,Set<MasterCraft> recipes,boolean protect,String... pending){
        var input=new MasterPlan.Stock(stock,recipes,floor.equipment(),Map.of(),protect);
        var work=new WorkOrder(floor);
        work.research(MasterPlan.choices(input,Set.of(pending)).get(0));
        return work.best();
    }
    @Test void oneBatchThenRecomputeWithActualInventory(){
        var recipes=Set.of(STAR_LOOM,WIRE_LOOM);
        var a=study(tables,Map.of(FABRIC_ID,2,STAR,1,WIRE,1),recipes,false,"focus","woven");
        assertEquals(FIBER,a.product());
        assertEquals(2,a.units());
        assertEquals(1,a.batches());
        assertEquals(Map.of(FABRIC_ID,2,STAR,1),a.inputs());
        assertTrue(a.note().contains("登记"));
        var b=study(tables,Map.of(FIBER,2,WIRE,1),recipes,false,"focus","woven");
        assertTrue(b.held());
        assertEquals(FIBER,b.product());
        var c=study(tables,Map.of(FIBER,2,WIRE,1),recipes,false,"woven");
        assertEquals(WOVEN,c.product());
        assertEquals(Map.of(FIBER,1,WIRE,1),c.inputs());
        assertNull(study(tables,Map.of(),recipes,false));
    }
    @Test void neverUseProtectedFoundationFabric(){
        for(int n=0;n<=7;n++){
            var a=study(tables,Map.of(FABRIC_ID,n,STAR,1),Set.of(STAR_LOOM),true,"focus");
            assertEquals(n>=6,a.gap().isEmpty());
            assertEquals(Math.min(2,Math.max(0,6-n)),a.gap().getOrDefault(FABRIC_ID,0));
        }
    }
    @Test void cannotConsumeAnIntermediateStillOnPaper(){
        var a=study(tables,Map.of(DUST,4,BASE,8,"minecraft:dragon_breath",1,"minecraft:amethyst_shard",1),
                Set.of(SLATES,HOLE),false,"socket");
        assertEquals(SLATE,a.product());
        assertEquals(8,a.units());
        assertEquals(Map.of(DUST,1,BASE,8),a.inputs());
        var b=study(tables,Map.of(SLATE,3,DUST,4,"minecraft:dragon_breath",1,"minecraft:amethyst_shard",1),
                Set.of(SLATES,HOLE),false,"socket");
        assertEquals(SOCKET,b.product());
        assertEquals(3,b.units());
    }
    @Test void oneRealBatchIsEnoughForPressingEvenWhenOrderIsShort(){
        var line=floor(Map.of(origin,block(RAM),origin.down(2),block(DEPOT)));
        var a=study(line,Map.of(SLATE,2),Set.of(PRESS,HOLE_AUTO),false,"socket");
        assertEquals(BLANK,a.product());
        assertEquals(1,a.units());
        assertEquals(2,a.batches());
        assertTrue(a.gap().isEmpty());
        assertEquals(Level.READY,a.site().level());
    }
    @Test void visibleLiveMixerBeatsPackedLoomAndReversesWhenTurnedOff(){
        var heat=new WorkFloor(Map.of(origin,block(MIXER),origin.down(2),basin(1)),Set.of(LOOM));
        var stock=Map.of(FABRIC_ID,2,STAR,1);
        var recipes=Set.of(STAR_LOOM,STAR_MIX);
        assertEquals("加热搅拌",study(heat,stock,recipes,false,"focus").site().station());
        assertEquals("维度门织机",study(tables,stock,recipes,false,"focus").site().station());
    }
    @Test void heldProductsAlwaysComeBeforeAConsumingStep(){
        var a=study(tables,Map.of(SHEET,1,STAR,1,FABRIC_ID,2),Set.of(STURDY,STAR_LOOM),false,"sheet","focus");
        assertTrue(a.held());
        assertEquals(SHEET,a.product());
    }
    @Test void missingRecipeAndMissingIngredientAreDistinct(){
        assertNull(study(tables,Map.of(),Set.of(),false,"focus"));
        var a=study(tables,Map.of(STAR,1,FABRIC_ID,1),Set.of(STAR_LOOM),false,"focus");
        assertEquals(0,a.batches());
        assertEquals(Map.of(FABRIC_ID,1),a.gap());
    }
    private static WorkOrder.Action armor(Map<String,Integer> stock,boolean reserve,boolean allowOre){
        var plan=ForgePlan.plan(List.of(PARTS.get(0)),stock,List.of(new ForgePlan.Route(Map.of(),0)),List.of(),reserve,true);
        var allocation=ForgeSupply.allocate(plan,stock,s->allowOre?List.of(new ForgeSupply.Machine("高炉",100,0)):List.of());
        var order=new WorkOrder(floor(Map.of(origin,block(BENCH),new At(1,1,0),block(FURNACE))));
        order.forge(plan,allocation);
        return order.best();
    }
    @Test void repairFloorAndFirstRelicAreNeverSpent(){
        String key=PARTS.get(0).spare();
        var one=armor(Map.of(INGOT,5,ForgePlan.MECHANISM,1,key,1),true,true);
        assertEquals(Map.of(ForgePlan.MECHANISM,1),one.gap());
        var two=armor(Map.of(INGOT,5,ForgePlan.MECHANISM,1,key,2),true,true);
        assertTrue(two.gap().isEmpty());
        assertEquals(Map.of(INGOT,5,key,1),two.inputs());
    }
    @Test void smeltOnlyTheBalanceAndOnlyOnTheSelectedRoute(){
        var stock=Map.of(INGOT,2,ForgeSupply.ORE,20,ForgePlan.MECHANISM,2);
        var input=armor(stock,true,true);
        assertEquals(INGOT,input.product());
        assertEquals(3,input.batches());
        assertEquals("高炉",input.site().station());
        assertEquals(Level.VERIFY,input.site().level());
        assertEquals(Map.of(INGOT,3),armor(stock,true,false).gap());
    }
    @Test void everyArmorSlotHonorsAllThreeRestrictions(){
        for(int extra=0;extra<=2;extra++)for(int care=0;care<=3;care++)for(int keep=0;keep<=1;keep++)
            for(int owned=0;owned<=7;owned++)for(var part:PARTS){
                var p=new ForgePlan.Plan(0,0,Map.of(part,part.supply()),Map.of(
                        INGOT,new ForgePlan.Use(part.cost(),0,0,0,8),part.supply(),new ForgePlan.Use(1,extra,care,keep,owned)),0,0);
                var o=new WorkOrder(tables);
                o.forge(p,ForgeSupply.allocate(p,Map.of(),s->List.of()));
                assertEquals(owned>extra+care+keep,o.best().batches()==1);
            }
    }
    @Test void alloyUsesOnlyVerifiedStationsAndTheAvailableHeat(){
        var mix=floor(Map.of(origin,block(MIXER),origin.down(2),basin(1),new At(0,1,0),block(ARC)));
        var stock=new MasterPlan.Stock(Map.of("silentgear:crimson_iron_ingot",4,"minecraft:magma_cream",1,
                "minecraft:blaze_rod",2),Set.of(),Set.of(),Map.of(ForgePlan.CRIMSON,"加热搅拌或电弧炉"),false);
        var plan=MasterPlan.choices(stock,Set.of("alloy")).get(0);
        var work=new WorkOrder(mix);
        work.research(plan);
        assertEquals(Level.READY,work.best().site().level());
        assertEquals("加热搅拌",work.best().site().station());
        var cold=new WorkOrder(floor(Map.of(origin,block(MIXER),origin.down(2),basin(0),new At(0,1,0),block(ARC))));
        cold.research(plan);
        assertEquals("电弧炉",cold.best().site().station());
        assertEquals(Level.VERIFY,cold.best().site().level());
    }
    @Test void overviewPrefersRegistrationThenWorkThenConditionalChecks(){
        var r=new WorkOrder(tables);
        assertEquals(4,WorkOrder.progress(r.best()));
        r.sheet(1);
        assertEquals(3,WorkOrder.progress(r.best()));
        r.side(ForgeProjects.EYE,Map.of(ForgePlan.MECHANISM,1));
        assertEquals(1,WorkOrder.progress(r.best()));
        r.register(ForgePlan.CRIMSON);
        assertEquals(0,WorkOrder.progress(r.best()));
        var furnace=armor(Map.of(ForgeSupply.ORE,1),true,true);
        assertEquals(2,WorkOrder.progress(furnace));
        assertEquals(4,WorkOrder.progress(armor(Map.of(),false,false)));
    }
    @Test void castPlateCanBePreparedBeforeBootsButIsNotInStock(){
        var press=new At(2,0,0);
        var f=floor(Map.of(origin,block(SPOUT),origin.down(2),block(DEPOT),press,block(RAM),
                press.down(2),block(DEPOT),new At(1,0,0),block(BENCH)));
        var o=new WorkOrder(f);
        var stock=Map.of(INGOT,4);
        var p=ForgePlan.plan(List.of(PARTS.get(3)),stock,List.of(new ForgePlan.Route(Map.of(),0)),List.of(),false,true);
        o.forge(p,ForgeSupply.allocate(p,stock,s->List.of()));
        assertEquals(Map.of(SHEET,1),o.best().gap());
        o.sheet(1);
        assertEquals(SHEET,o.best().product());
        assertEquals(Map.of(POWDER,1),o.best().inputs());
        assertEquals(Level.VERIFY,o.best().site().level());
        assertEquals(1,p.use().get(SHEET).shortfall());
    }
    @Test void tyrianBatchesDoNotConsumeTheSteelReservedForLeggings(){
        var stock=new HashMap<String,Integer>();
        var alloy=ForgeSupply.STEPS.stream().filter(s->s.product().equals(ForgePlan.TYRIAN)).findFirst().orElseThrow();
        for(var feed:alloy.feeds())stock.put(feed.id(),feed.count());
        var p=ForgePlan.plan(List.of(PARTS.get(1),PARTS.get(2)),stock,List.of(new ForgePlan.Route(Map.of(),0)),List.of(),false,true);
        var o=new WorkOrder(floor(Map.of(origin,block(ARC))));
        o.forge(p,ForgeSupply.allocate(p,stock,s->s==alloy?List.of(new ForgeSupply.Machine("电弧炉",200,64000)):List.of()));
        assertEquals(ForgePlan.TYRIAN,o.best().product());
        assertEquals(Map.of(ForgePlan.CRIMSON,1),o.best().gap());
        assertEquals(0,o.best().batches());
    }
    @Test void noInventoryCombinationCanSpendForecastInputs(){
        for(int powder=0;powder<=6;powder++)for(int stone=0;stone<=10;stone++)
            for(int slate=0;slate<=4;slate++)for(int blanks=0;blanks<=4;blanks++){
                var held=Map.of(DUST,powder,BASE,stone,SLATE,slate,BLANK,blanks,
                        "minecraft:dragon_breath",1,"minecraft:amethyst_shard",1);
                var a=study(tables,held,Set.of(SLATES,HOLE,HOLE_AUTO,PRESS),false,"socket");
                assertNotNull(a);
                for(var item:a.inputs().entrySet()){
                    int available=held.getOrDefault(item.getKey(),0);
                    assertTrue(item.getValue()*a.batches()<=available);
                    assertEquals(Math.max(0,item.getValue()-available),a.gap().getOrDefault(item.getKey(),0));
                }
            }
    }
    @Test void outstandingDemandAndAvailableBatchesAreSeparate(){
        for(int runs=0;runs<=12;runs++)for(int stock=0;stock<=16;stock++){
            var work=new WorkOrder(tables);
            work.smelt(SourceBill.METALS.get(0),runs,stock,true,false);
            if(runs==0 || stock==0){assertNull(work.best());continue;}
            var step=work.best();
            assertEquals(runs,step.planned());
            assertEquals(Math.min(runs,stock),step.batches());
            assertEquals(runs==1?" ×1":" · 每批 1 件 · 计划 "+runs+" 批，现料够 "+Math.min(runs,stock)+" 批",step.quantity());
        }
    }
    @Test void onlyAnObservedStudyCanBeFinished(){
        var job=SupplyJob.master("both");
        var work=new WorkOrder(tables);
        assertFalse(WorkDesk.finished(job,work));
        work.track(Set.of("woven"));
        assertFalse(WorkDesk.finished(job,work));
        work.track(Set.of());
        assertTrue(WorkDesk.finished(job,work));
        assertFalse(WorkDesk.finished(SupplyJob.forge("helmet","").study(),work));
        work.register(FIBER);
        assertEquals("",work.best().quantity());
        assertFalse(WorkDesk.finished(job,work));
    }
    @Test void recipesForRawOresAreIndependent(){
        var order=new WorkOrder(floor(Map.of(origin,block(OVEN),new At(0,2,0),block(FURNACE))));
        for(var metal:SourceBill.METALS){
            order.smelt(metal,2,2,false,false);
            assertNull(order.best());
        }
        order.smelt(SourceBill.METALS.get(0),2,2,false,true);
        assertEquals("高炉",order.best().site().station());
        assertEquals(2,order.best().batches());
    }
}
