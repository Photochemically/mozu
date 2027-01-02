package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.WorkReceipt.*;
import static dev.expedition.exchange.WorkFloor.*;
import static dev.expedition.exchange.MasterGoods.*;

class WorkReceiptTest {
    private static final Target slate=new Target(SLATE,8,Map.of(BASE,8,DUST,1),Map.of(),Signal.CRAFT);
    private static Stock stock(int output,int rock,int powder){
        return new Stock(output,Map.of(BASE,rock,DUST,powder));
    }
    private static final Baseline before=new Baseline(slate,stock(3,32,5),Set.of("socket","focus"));
    private static Check result(Stock now,boolean took){return before.compare(now,before.pending(),took);}
    private static WorkOrder.Action at(Tool tool,String item){
        return new WorkOrder.Action(item,1,1,1,Map.of(),Map.of(),new Site(tool.label,Level.VERIFY,null,""),"",0);
    }

    @Test void deliveryIncludesOriginalNeedAndPhysicalRemainingOnly(){
        var end=stock(11,24,4);
        var receipt=Delivery.of(slate,3,2,result(end,true),end);
        assertEquals(new Delivery(24,8,16,0,1,Map.of(BASE,24,DUST,4)),receipt);
        assertEquals(0,Delivery.of(slate,3,2,result(end,false),end).matched());
        assertEquals(0,Delivery.of(slate,3,0,result(end,true),end).matched());
        assertThrows(IllegalArgumentException.class,()->Delivery.of(slate,2,3,result(end,true),end));
    }
    @Test void partialAndExtraStockAreNotAdditionalConfirmedBatches(){
        var partial=stock(8,24,4);
        assertEquals(11,Delivery.of(slate,2,2,result(partial,true),partial).outstanding());
        var end=stock(27,8,2);
        var extra=Delivery.of(slate,2,2,result(end,true),end);
        assertEquals(8,extra.excess());
        assertEquals(0,extra.matched());
        assertEquals(0,extra.outstanding());
        var empty=stock(35,0,1);
        assertEquals(0,Delivery.of(slate,4,4,result(empty,true),empty).remaining().get(BASE));
    }
    @Test void callbackOrPaymentAloneNeverConfirmsDelivery(){
        assertFalse(result(before.start(),true).changed());
        assertFalse(result(stock(3,24,4),true).changed());
        assertFalse(result(stock(2,24,4),true).changed());
        assertFalse(before.addedStock(stock(3,48,10)));
    }
    @Test void actualSingleTakeUsesDeltasNotTheExistingStack(){
        var r=result(stock(11,24,4),true);
        assertEquals(8,r.gained());
        assertEquals(1,r.batches());
        assertTrue(r.registered().isEmpty());
    }
    @Test void quickMoveCanMatchMultipleWholeBatches(){
        var r=result(stock(27,8,2),true);
        assertEquals(24,r.gained());
        assertEquals(3,r.batches());
    }
    @Test void chestOrTradeGivesStockButNoManufacturingCredit(){
        var r=result(stock(11,32,5),false);
        assertTrue(r.changed());
        assertEquals(0,r.batches());
        assertEquals(0,result(stock(11,24,4),false).batches());
        assertEquals(0,result(stock(11,32,5),true).batches());
    }
    @Test void rejectPartialOrConcurrentFeedChanges(){
        for(var end:List.of(stock(10,24,4),stock(12,24,4),stock(11,23,4),stock(11,24,5),
                stock(11,24,3),stock(11,25,4),stock(19,24,4))){
            assertTrue(result(end,true).changed());
            assertEquals(0,result(end,true).batches());
        }
    }
    @Test void exactEvidenceIsRequiredAcrossTheQuantityGrid(){
        int verified=0;
        for(int output=0;output<=32;output++)for(int rock=0;rock<=32;rock++)for(int dust=0;dust<=5;dust++){
            int actual=result(stock(3+output,32-rock,5-dust),true).batches();
            assertEquals(output==rock && rock==dust*8?dust:0,actual);
            if(actual>0)verified++;
        }
        assertEquals(4,verified);
    }
    @Test void actualProgressCanOutliveAnAlreadyUsedProduct(){
        var r=before.compare(stock(0,20,1),Set.of("socket"),false);
        assertEquals(Set.of("focus"),r.registered());
        assertTrue(r.changed());
        assertEquals(0,r.gained());
        assertEquals(0,r.batches());
    }
    @Test void noFabricatedProgressFromRevocationOrRepeatedEvent(){
        var after=new Baseline(slate,stock(11,24,4),Set.of("socket"));
        assertFalse(after.compare(after.start(),Set.of("socket","focus"),true).changed());
        assertFalse(after.compare(after.start(),after.pending(),false).changed());
        assertTrue(before.compare(before.start(),Set.of(),false).registered().containsAll(before.pending()));
    }
    @Test void onlyTargetedAdvancementAndCriterionMatch(){
        assertTrue(before.relevant(Track.ARCANA.id,"focus"));
        assertFalse(before.relevant(Track.INDUSTRY.id,"focus"));
        assertFalse(before.relevant(Track.ARCANA.id,"refine"));
        assertFalse(before.relevant("other:progression/mysticism","socket"));
        for(var key:GOALS.keySet())assertFalse(label(key).isBlank());
    }
    @Test void partialTopUpTriggersOncePerSatisfiedIngredient(){
        var a=new Target(SLATE,8,slate.inputs(),Map.of(BASE,6,DUST,1),Signal.CRAFT);
        var b=new Baseline(a,stock(0,2,0),Set.of());
        assertFalse(b.addedStock(stock(0,7,0)));
        assertTrue(b.compare(stock(0,8,0),Set.of(),false).supplied());
        assertTrue(b.compare(stock(0,2,1),Set.of(),false).supplied());
        assertFalse(b.compare(stock(8,2,1),Set.of(),false).supplied());
    }
    @Test void protectedMaterialsCannotBeCertifiedByAnEvent(){
        var a=new Target(SLATE,8,slate.inputs(),Map.of(DUST,1),Signal.CRAFT);
        var b=new Baseline(a,stock(0,8,1),Set.of());
        assertEquals(0,b.compare(stock(8,0,0),Set.of(),true).batches());
    }
    @Test void pressingMixingAndWeavingNeverInheritCraftOrSmeltEvents(){
        for(var tool:List.of(Tool.WEAVE,Tool.FILL,Tool.GRID,Tool.HEAT,Tool.SUPER,Tool.PRESS,Tool.COMPACT,Tool.ARC_FURNACE)){
            var a=Target.from(at(tool,FIBER));
            for(var signal:Signal.values())assertFalse(a.accepts(signal,FIBER));
        }
        assertTrue(slate.accepts(Signal.CRAFT,SLATE));
        assertFalse(slate.accepts(Signal.CRAFT,BLANK));
        assertFalse(slate.accepts(Signal.SMELT,SLATE));
    }
    @Test void ordinaryAndBlastFurnacesMatchOnlyTheCorrectIngot(){
        for(var t:List.of(Tool.SMELT,Tool.BLAST)){
            var a=Target.from(at(t,ForgeGuide.INGOT));
            assertTrue(a.accepts(Signal.SMELT,ForgeGuide.INGOT));
            assertFalse(a.accepts(Signal.CRAFT,ForgeGuide.INGOT));
            assertFalse(a.accepts(Signal.SMELT,ForgePlan.CRIMSON));
        }
    }
    @Test void ambiguousShelfGridAndHeldProductRemainConservative(){
        var target=Target.from(at(Tool.TABLE,"apotheosis:sightshelf"));
        var b=new Baseline(target,stock(0,0,0),Set.of());
        assertEquals(0,b.compare(stock(1,0,0),Set.of(),true).batches());
        var order=new WorkOrder(new WorkFloor(Map.of(),Set.of()));
        order.register(SHEET);
        assertEquals(Signal.OTHER,Target.from(order.best()).signal());
    }
    @Test void fixedManufacturingBillsStopAndFillCanContinue(){
        var check=result(stock(11,24,4),true);
        var next=at(Tool.TABLE,REFINE);
        for(var piece:ForgeGuide.PARTS){
            var t=Target.from(at(Tool.TABLE,piece.item()));
            assertFalse(continueAfter(SupplyJob.forge(piece.slot(),""),t,check,next));
            assertFalse(continueAfter(SupplyJob.forge("all",""),t,check,next));
            assertTrue(continueAfter(SupplyJob.forge("fill",""),t,check,next));
        }
        assertFalse(continueAfter(SupplyJob.master("both"),slate,check,null));
    }
    @Test void sideProjectsDoNotRecommendASecondEyeOrShelf(){
        var job=SupplyJob.forge("fill","both");
        for(String id:List.of(ForgeProjects.EYE,"apotheosis:sightshelf_t2"))
            assertTrue(Target.from(at(Tool.TABLE,id)).stopAfterGain(job));
        assertFalse(Target.from(at(Tool.TABLE,"apotheosis:sightshelf")).stopAfterGain(job));
    }
    @Test void unresolvedGridNeverAuthorizesEquipmentOrInfersUse(){
        assertThrows(IllegalArgumentException.class,()->new Target(SLATE,0,Map.of(),Map.of(),Signal.CRAFT));
        assertThrows(IllegalArgumentException.class,()->new Target(SLATE,1,Map.of(),Map.of(DUST,1),Signal.CRAFT));
        assertThrows(IllegalArgumentException.class,()->new Stock(-1,Map.of()));
        assertThrows(IllegalArgumentException.class,()->new Stock(1,Map.of(DUST,-1)));
    }
    @Test void overlapRemovalDoesNotCountAsAnEarnedCriterion(){
        var pending=new TreeSet<>(Set.of("sheet","alloy"));
        var order=new WorkOrder(new WorkFloor(Map.of(),Set.of()));
        order.track(pending);
        pending.removeAll(MasterPlan.shared(pending,Set.of(SHEET)).keySet());
        assertEquals(Set.of("alloy"),pending);
        assertEquals(Set.of("sheet","alloy"),order.pending());
        var b=new Baseline(slate,stock(0,0,0),order.pending());
        assertFalse(b.compare(b.start(),order.pending(),false).changed());
    }
    @Test void noCrossTalkBetweenSnapshotsAndNoRepeatedNoticeOnStableStock(){
        var other=new Baseline(slate,stock(11,24,4),Set.of());
        assertTrue(before.addedStock(other.start()));
        assertFalse(other.addedStock(other.start()));
        assertFalse(other.compare(other.start(),Set.of(),true).changed());
        assertTrue(other.pending().isEmpty());
        assertEquals(2,before.pending().size());
    }
    private static WorkOrder.Action helmet(int ore,int ingots,int mechanisms){
        var bag=Map.of(ForgeSupply.ORE,ore,ForgeGuide.INGOT,ingots,ForgePlan.MECHANISM,mechanisms);
        var plan=ForgePlan.plan(ForgePlan.select("helmet",Set.of()),bag,List.of(new ForgePlan.Route(Map.of(),0)),
                List.of(),true,true);
        var order=new WorkOrder(WorkOrderTest.tables);
        order.forge(plan,ForgeSupply.allocate(plan,bag,s->List.of(new ForgeSupply.Machine("高炉",100,0))));
        return order.best();
    }
    @Test void partialOreTakeReplansRemainingIngotsAndProtectsTheLastMechanism(){
        var first=helmet(5,0,2);
        assertEquals(5,first.batches());
        var b=new Baseline(Target.from(first),new Stock(0,Map.of(ForgeSupply.ORE,5)),Set.of());
        assertTrue(b.target().accepts(Signal.SMELT,ForgeGuide.INGOT));
        var half=b.compare(new Stock(2,Map.of(ForgeSupply.ORE,3)),Set.of(),true);
        assertEquals(2,half.batches());
        var second=helmet(3,2,2);
        assertEquals(3,second.batches());
        assertTrue(continueAfter(SupplyJob.forge("helmet",""),b.target(),half,second));
        var finalStep=helmet(0,5,2);
        assertEquals(ForgeGuide.PARTS.get(0).item(),finalStep.product());
        assertTrue(finalStep.gap().isEmpty());
        assertEquals(Map.of(ForgePlan.MECHANISM,1),helmet(0,5,1).gap());
        var taken=new Baseline(Target.from(finalStep),new Stock(0,Map.of(ForgeGuide.INGOT,5,ForgePlan.MECHANISM,2)),Set.of());
        var done=taken.compare(new Stock(1,Map.of(ForgePlan.MECHANISM,1)),Set.of(),true);
        assertEquals(1,done.batches());
        assertFalse(continueAfter(SupplyJob.forge("helmet",""),taken.target(),done,helmet(0,0,1)));
    }
    private static WorkOrder socket(Map<String,Integer> bag,Set<String> pending){
        var floor=WorkOrderTest.tables;
        var raw=new MasterPlan.Stock(bag,Set.of(MasterCraft.SLATES,MasterCraft.HOLE),floor.equipment(),Map.of(),false);
        var order=new WorkOrder(floor);
        order.track(pending);
        order.research(MasterPlan.choices(raw,pending).get(0));
        return order;
    }
    @Test void slateToSigilRequiresARealGrantBeforeShowingCompletion(){
        var pending=Set.of("socket");
        var initial=socket(Map.of(BASE,8,DUST,5,"minecraft:dragon_breath",1,"minecraft:amethyst_shard",1),pending);
        assertEquals(slate,Target.from(initial.best()));
        var first=new Baseline(slate,stock(0,8,5),initial.pending());
        var cast=first.compare(stock(8,0,4),pending,true);
        assertEquals(1,cast.batches());
        assertTrue(cast.registered().isEmpty());
        var next=socket(Map.of(SLATE,8,DUST,4,"minecraft:dragon_breath",1,"minecraft:amethyst_shard",1),pending);
        assertEquals(SOCKET,next.best().product());
        assertEquals(3,next.best().units());
        var holding=socket(Map.of(SOCKET,3),pending);
        assertTrue(holding.best().held());
        var last=new Baseline(Target.from(holding.best()),new Stock(3,Map.of()),holding.pending());
        assertFalse(last.compare(last.start(),pending,false).changed());
        var finalOrder=socket(Map.of(),Set.of());
        assertNull(finalOrder.best());
        assertEquals(pending,last.compare(new Stock(0,Map.of()),finalOrder.pending(),false).registered());
    }
    @Test void windowsAreBoundedAndNeverRenewOnAutomaticUpdates(){
        var w=Window.start(100);
        assertFalse(w.valid(99));
        assertTrue(w.valid(12099));
        assertFalse(w.next().valid(12100));
        for(int i=0;i<8;i++){assertTrue(w.valid(101+i));w=w.next();}
        assertFalse(w.valid(109));
    }
    @Test void doNotSampleUntilTheMenuAndCursorAreSettled(){
        int changed=0,idle=0;
        for(int i=0;i<40;i++){
            assertFalse(due(i,false,true));
            if(due(i,true,true))changed++;
            if(due(i,true,false))idle++;
        }
        assertEquals(4,changed);
        assertEquals(1,idle);
    }
}
