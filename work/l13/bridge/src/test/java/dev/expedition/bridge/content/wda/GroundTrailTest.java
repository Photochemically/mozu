package dev.expedition.bridge.content.wda;

import java.util.*;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.content.wda.RewardReceipts.*;
import static dev.expedition.bridge.content.wda.RewardReceipts.Action.*;
import static dev.expedition.bridge.content.wda.RewardReceiptTest.*;
import static dev.expedition.bridge.content.wda.BuildingDiscoveryTest.OVER;

class GroundTrailTest {
    final RewardReceiptTest f=new RewardReceiptTest();
    final UUID a=f.drop,b=UUID.randomUUID(),c=UUID.randomUUID();
    static final String NETHER="minecraft:the_nether",END="minecraft:the_end";
    final RewardReceipts r=f.receipts;
    static void take(RewardReceipts book,UUID id,int n,Action action,UUID who,long tick){
        var g=book.ground(id);int before=book.trail.count(g);
        book.withdraw(g,new GroundTrail.Intake(g.host(),before,before-n,n),action,who,tick);
    }
    Ref spawn(UUID id,int n){
        var ref=f.gift(n);r.add(ground(ref,ITEM,id));return ref;
    }
    void merge(Ref ref,UUID target,int from,int into,int count,int base){
        r.add(new Event(ref,MERGE,0,10,null,target,null,new GroundTrail.Motion(from,into,count,base,OVER)));
    }
    void travel(Ref ref,UUID target,int bundle,int count,String host){
        r.add(new Event(ref,TRAVEL,0,12,null,target,null,new GroundTrail.Motion(bundle,0,count,0,host)));
    }
    RewardReceipts restore(){return BuildingDiscovery.restore(f.d.checkpoint()).rewards.receipts;}
    @Test void twoDropsCanShareOneEntityAndBeSplitAfterReload(){
        var one=spawn(a,3);var two=spawn(b,2);merge(one,a,2,1,2,3);
        assertNull(r.ground(b));assertEquals(5,r.trail.count(r.ground(a)));
        var saved=restore();GroundTrailTest.take(saved,a,4,PICKUP,f.player,21);
        assertEquals(0,saved.remaining(one));assertEquals(1,saved.remaining(two));
        GroundTrailTest.take(saved,a,1,PICKUP,f.other,21);
        assertEquals(2880,saved.earned(f.player,0,4));assertEquals(720,saved.earned(f.other,0,5));
        assertNull(saved.ground(a));assertTrue(saved.report().get(3).getAsJsonObject().has("parts"));
    }
    @Test void fullMixedPickupExcludesLooseUnitsInBothDirections(){
        var one=spawn(a,2);merge(one,c,1,0,2,3);merge(one,c,0,1,4,5);
        var saved=restore();assertEquals(9,saved.trail.count(saved.ground(c)));
        GroundTrailTest.take(saved,c,9,PICKUP,f.player,35);
        assertEquals(1440,saved.earned(f.player,0,4));assertNull(saved.ground(c));
        assertFalse(saved.report().toString().contains(c.toString()));
    }
    @Test void ambiguousPartialPickupQuarantinesAllWithoutDebitingAnyone(){
        var first=spawn(a,2);spawn(b,3);merge(first,a,2,1,3,2);merge(first,a,0,1,4,5);
        GroundTrailTest.take(r,a,2,PICKUP,f.player,20);
        assertNull(restore().ground(a));assertEquals(0,r.earned(f.player,0,5));
        assertTrue(r.report().toString().contains("REVIEW"));
        assertThrows(IllegalArgumentException.class,()->r.add(gain(first,PICKUP,1,f.player)));
    }
    @Test void partialDeviceIntakeDoesNotChargePlayerOrReleaseOriginalAgain(){
        var one=spawn(a,6);GroundTrailTest.take(r,a,2,HOPPER,null,7);
        GroundTrailTest.take(r,a,1,CART,null,8);assertEquals(3,r.remaining(one));
        var saved=restore();GroundTrailTest.take(saved,a,3,PICKUP,f.player,22);
        assertEquals(2160,saved.earned(f.player,0,4));assertNull(saved.ground(a));
        assertThrows(IllegalArgumentException.class,()->saved.add(gain(one,HOPPER,1,null)));
    }
    @Test void twoDimensionHopsSurviveReloadAndReuseOrReplaceTheEntityId(){
        var one=spawn(a,3);travel(one,a,1,3,NETHER);travel(one,c,1,3,END);
        assertNull(r.ground(a));assertEquals(END,restore().ground(c).host());
        assertThrows(IllegalArgumentException.class,()->travel(one,c,1,3,END));
        assertThrows(IllegalArgumentException.class,()->travel(one,a,1,3,OVER));
        assertThrows(IllegalArgumentException.class,()->travel(one,c,1,4,OVER));
        assertThrows(IllegalArgumentException.class,()->travel(one,c,1,3,"dimdoors:limbo"));
        assertThrows(IllegalArgumentException.class,()->merge(one,c,0,1,1,3));
        assertEquals(3,r.size());
    }
    @Test void rejectInvalidRemoteAndMergedAssignmentsBeforeMutation(){
        var one=spawn(a,4);var two=spawn(b,5);
        assertThrows(IllegalArgumentException.class,()->merge(one,a,2,1,3,4));
        assertThrows(IllegalArgumentException.class,()->merge(one,a,7,1,5,4));
        assertThrows(IllegalArgumentException.class,()->merge(one,b,2,1,5,4));
        assertThrows(IllegalArgumentException.class,()->merge(two,a,2,1,5,4));
        assertThrows(IllegalArgumentException.class,()->merge(one,a,0,1,61,4));
        assertThrows(IllegalArgumentException.class,()->travel(one,b,1,4,END));
        assertEquals(one,r.ground(a).ref());assertEquals(two,r.ground(b).ref());
        merge(one,a,2,1,5,4);
        var n=f.d.checkpoint();var last=n.getCompound("SideRewards").getList("Receipts",10).getCompound(2);
        last.getCompound("Motion").putIntArray("Move",new int[]{2,1,5,99});
        assertThrows(IllegalArgumentException.class,()->BuildingDiscovery.restore(n));
    }
    @Test void legacyPartialPickupsCanContinueUntilTheFirstMeasuredTransfer(){
        var one=spawn(a,4);
        r.add(gain(one,PICKUP,1,f.player));
        r.add(gain(one,PICKUP,1,f.other));
        var saved=restore();assertEquals(2,saved.remaining(one));
        take(saved,a,1,PICKUP,f.player,30);
        assertThrows(IllegalArgumentException.class,()->saved.add(gain(one,PICKUP,1,f.other)));
        take(saved,a,1,CART,null,32);
        assertEquals(0,saved.remaining(one));
    }
    @Test void physicalAndTrackedCountsAreIndependentlyCheckedOnRecovery(){
        var one=spawn(a,2);merge(one,c,1,0,2,3);
        assertTrue(r.trail.retired(a));
        assertThrows(IllegalArgumentException.class,()->r.add(gain(one,PICKUP,2,f.player)));
        assertThrows(IllegalArgumentException.class,()->r.withdraw(r.ground(c),new GroundTrail.Intake(END,5,0,5),CART,null,12));
        assertThrows(IllegalArgumentException.class,()->new GroundTrail.Intake(OVER,5,1,3));
        take(r,c,5,CART,null,12);
        var last=restore().report().get(2).getAsJsonObject();
        assertEquals(2,last.get("amount").getAsInt());
        assertEquals(5,last.getAsJsonObject("intake").get("increase").getAsInt());
        var n=f.d.checkpoint();var event=n.getCompound("SideRewards").getList("Receipts",10).getCompound(2);
        event.getCompound("Intake").putIntArray("Delta",new int[]{2,0,2});
        assertThrows(IllegalArgumentException.class,()->BuildingDiscovery.restore(n));
        event.remove("Intake");
        assertThrows(IllegalArgumentException.class,()->BuildingDiscovery.restore(n));
    }
    Event forward(Ref ref,Action action,int receipt,String dim){
        return new Event(ref,action,0,11,null,null,null,
                new GroundTrail.Motion(receipt,0,1,0,dim),new GroundTrail.Intake(dim,1,0,1));
    }
    @Test void relayUsesTheActualHopperReceiptOnlyOnce(){
        var ref=spawn(a,1);take(r,a,1,HOPPER,null,10);
        var event=forward(ref,DISPATCH,2,OVER);
        assertThrows(IllegalArgumentException.class,()->r.add(forward(ref,DISPATCH,1,OVER)));
        assertThrows(IllegalArgumentException.class,()->r.add(forward(ref,DISPATCH,2,NETHER)));
        r.add(event);
        assertTrue(restore().trail.travelling(1));assertEquals(1,r.remaining(ref));
        ride(ref,EJECT,1,c);take(r,c,1,PICKUP,f.player,22);
        assertEquals(720,restore().earned(f.player,0,r.size()));
        assertThrows(IllegalArgumentException.class,()->r.add(event));
        assertEquals(0,r.remaining(ref));
    }
    @Test void onwardInventoryDoesNotProduceExtraCredit(){
        var ref=spawn(a,1);take(r,a,1,HOPPER,null,10);
        r.add(forward(ref,DELIVER,2,OVER));
        var saved=restore();
        assertEquals(0,saved.remaining(ref));assertEquals(0,saved.earned(f.player,0,saved.size()));
        assertThrows(IllegalArgumentException.class,()->saved.add(forward(ref,DISPATCH,2,OVER)));
    }
    @Test void multipleUnitsOrOtherDeviceCannotStartRelay(){
        for(var id:List.of(a,b)){
            int n=id==a?2:1;var ref=spawn(id,n);take(r,id,n,id==a?HOPPER:CART,null,10);
            assertThrows(IllegalArgumentException.class,()->r.add(forward(ref,DELIVER,r.size(),OVER)));
        }
    }
    void ride(Ref ref,Action action,int n,UUID dest){
        r.add(new Event(ref,action,0,11,null,dest,null,new GroundTrail.Motion(1,0,n,0,OVER)));
    }
    static CompoundTag product(String item){
        var n=new CompoundTag();n.putString("id",item);n.putByte("Count",(byte)1);return n;
    }
    static Event travelBelt(Ref ref,Action act,int from,int into,int n,int rest,CompoundTag after){
        return new Event(ref,act,0,12,null,null,after,new GroundTrail.Motion(from,into,n,rest,OVER));
    }
    static void eject(RewardReceipts book,Ref ref,int bundle,int count,UUID entity){
        book.add(new Event(ref,EJECT,0,18,null,entity,null,new GroundTrail.Motion(bundle,0,count,0,OVER)));
    }
    static CompoundTag batch(){
        return new YieldPlan(List.of(new YieldPlan.Output(product("minecraft:oak_planks"),4),
                new YieldPlan.Output(product("minecraft:stick"),3))).save();
    }
    @Test void pauseKeepsOnlyWeakSaveHandlesAndResumeClearsTheOldObjects(){
        var ref=spawn(a,1);ride(ref,BELT,1,null);
        var token=new Object();var run=f.d;
        run.freight.rides.put(token,new Freight.Ride(r.trail.onBelt(1),
                new java.lang.ref.WeakReference<>(null),new java.lang.ref.WeakReference<>(null)));
        run.pause();assertFalse(run.observing());assertTrue(run.freight.rides.containsKey(token));
        var proof=new BeltStamp(run.id,run.epoch(),OVER,15,0,1,r.size(),ref,1);
        assertNull(proof.match(run,OVER,15));
        var loaded=BuildingDiscovery.restore(run.checkpoint());
        run.resume();assertFalse(run.freight.rides.containsKey(token));
        loaded.resume();assertNotNull(proof.consume(loaded,OVER,15,80));
        assertEquals(0,loaded.rewards.receipts.earned(f.player,0,3));
    }
    @Test void onlySameRunAndControllerInNextSessionCanConsumeSavedSlotOnce(){
        var ref=spawn(a,2);ride(ref,BELT,2,null);
        var stamp=new BeltStamp(f.d.id,0,OVER,77,1,1,2,ref,2);
        var proof=BeltStamp.read(stamp.save());assertEquals(stamp,proof);
        assertNull(proof.match(f.d,OVER,77));
        var run=BuildingDiscovery.restore(f.d.checkpoint());
        assertNull(proof.match(run,OVER,77));run.resume();
        assertNull(proof.match(run,END,77));assertNull(proof.match(run,OVER,78));
        assertNull(new BeltStamp(run.id,0,OVER,77,1,1,3,ref,2).match(run,OVER,77));
        assertNull(new BeltStamp(run.id,0,OVER,77,1,1,2,ref,1).match(run,OVER,77));
        assertNull(new BeltStamp("1234567890123456",0,OVER,77,1,1,2,ref,2).match(run,OVER,77));
        assertThrows(IllegalArgumentException.class,()->BeltStamp.unique(List.of(stamp,proof)));
        assertThrows(IllegalArgumentException.class,()->BeltStamp.unique(List.of(stamp,
                new BeltStamp(run.id,0,OVER,77,2,1,2,ref,2))));
        assertEquals(3,proof.consume(run,OVER,77,100).number());
        assertNull(proof.consume(run,OVER,77,101));
        var saved=BuildingDiscovery.restore(run.checkpoint()).rewards.receipts;
        eject(saved,ref,3,2,b);take(saved,b,2,PICKUP,f.other,102);
        assertEquals(1440,saved.earned(f.other,0,5));
    }
    @Test void oldControllerSlotCannotBindAfterEjectionAndReentryOnSameLine(){
        var ref=spawn(a,2);ride(ref,BELT,2,null);
        var stamp=new BeltStamp(f.d.id,0,OVER,77,1,1,2,ref,2);
        eject(r,ref,1,2,b);r.add(travelBelt(ref,BELT,1,0,2,0,null));
        var run=BuildingDiscovery.restore(f.d.checkpoint());run.resume();
        assertNull(stamp.consume(run,OVER,77,90));
        var n=stamp.save();n.remove("Host");
        assertThrows(IllegalArgumentException.class,()->BeltStamp.read(n));
    }
    @Test void sawOutputsKeepTheirOriginalTotalAcrossBranchesHoppersAndReload(){
        var base=spawn(a,1);
        r.add(travelBelt(base,SAW,1,0,1,0,null));
        r.add(travelBelt(base,YIELD,1,3,1,0,batch()));
        assertEquals(0,r.remaining(base));
        var planks=new Ref(1,0,3);var stick=new Ref(1,0,4099);
        assertEquals(4,r.remaining(planks));assertEquals(3,r.remaining(stick));
        r.add(travelBelt(planks,DIVERT,3,4,1,3,null));
        var split=new Ref(1,0,4);
        eject(r,split,4,1,b);take(r,b,1,HOPPER,null,22);
        r.add(new Event(split,DISPATCH,0,23,null,null,null,new GroundTrail.Motion(6,0,1,0,OVER),
                new GroundTrail.Intake(OVER,1,0,1)));
        r.add(travelBelt(split,REJOIN,4,8,1,0,null));
        assertThrows(IllegalArgumentException.class,()->r.add(travelBelt(split,REJOIN,4,9,1,0,null)));
        var saved=restore();
        eject(saved,split,8,1,c);take(saved,c,1,PICKUP,f.player,24);
        assertEquals(102,saved.earned(f.player,0,saved.size()));
        var x=UUID.randomUUID();eject(saved,planks,3,3,x);take(saved,x,3,PICKUP,f.other,25);
        var y=UUID.randomUUID();eject(saved,stick,4099,3,y);take(saved,y,2,PICKUP,f.player,26);
        take(saved,y,1,PICKUP,f.other,27);
        assertEquals(720,saved.earned(f.player,0,saved.size())+saved.earned(f.other,0,saved.size()));
        assertEquals(102,saved.earned(f.player,0,10));
    }
    @Test void feedFromBeltMustConsumeExactlyOneLiveStack(){
        var ref=spawn(a,2);ride(ref,BELT,2,null);
        assertThrows(IllegalArgumentException.class,()->r.add(travelBelt(ref,FEED,1,3,1,1,null)));
        r.add(travelBelt(ref,FEED,1,3,2,0,null));
        assertNull(r.trail.onBelt(1));assertEquals(0,r.earned(f.player,0,3));
        r.add(travelBelt(ref,YIELD,3,4,2,0,batch()));
        var y=restore();assertEquals(4,y.remaining(new Ref(1,0,4)));
        assertEquals(3,y.remaining(new Ref(1,0,4100)));
    }
    @Test void twoMillCyclesKeepSeparateProductsAfterResumeAndRejectPartialCollections(){
        var ref=spawn(a,2);
        r.add(travelBelt(ref,MILL,1,0,2,0,null));
        assertThrows(IllegalArgumentException.class,()->r.add(travelBelt(ref,GRIND,1,3,2,0,batch())));
        r.add(travelBelt(ref,GRIND,1,3,1,1,batch()));
        assertEquals(1,r.remaining(ref));
        assertThrows(IllegalArgumentException.class,()->r.withdraw(r.trail.onBelt(3),new GroundTrail.Intake(OVER,4,1,3),COLLECT,f.player,9));
        var saved=restore();
        for(int i:new int[]{3,4099}){
            int n=saved.trail.count(saved.trail.onBelt(i));
            saved.withdraw(saved.trail.onBelt(i),new GroundTrail.Intake(OVER,n,0,n),COLLECT,f.player,34);
        }
        assertEquals(720,saved.earned(f.player,0,5));
        saved.add(travelBelt(ref,GRIND,1,6,1,0,batch()));
        assertNull(saved.trail.onBelt(1));assertEquals(0,saved.remaining(ref));
        assertEquals(720,saved.earned(f.player,0,6));
        assertEquals(0,saved.earned(f.other,0,6));
    }
    @Test void oneCrushingLotCombinesTwoReceiptsWithoutRepricingOrCountingTwice(){
        var first=spawn(a,2);var second=spawn(b,3);merge(first,a,2,1,3,2);
        r.add(travelBelt(first,CRUSH,1,0,5,0,null));
        assertThrows(IllegalArgumentException.class,()->r.add(travelBelt(first,YIELD,1,5,4,1,batch())));
        r.add(travelBelt(first,YIELD,1,5,5,0,batch()));
        var saved=restore();assertEquals(0,saved.remaining(first)+saved.remaining(second));
        eject(saved,new Ref(1,0,5),5,4,c);take(saved,c,4,PICKUP,f.player,60);
        var id=UUID.randomUUID();
        eject(saved,new Ref(1,0,4101),4101,3,id);take(saved,id,3,PICKUP,f.other,60);
        assertEquals(3600,saved.earned(f.player,0,9)+saved.earned(f.other,0,9));
        assertEquals(0,saved.earned(f.player,0,6));
    }
    @Test void crusherRejectsUntrackedPaddingAndUnprovenTake(){
        var first=spawn(a,2);merge(first,c,1,0,2,1);
        r.add(travelBelt(first,CRUSH,1,0,3,0,null));
        assertThrows(IllegalArgumentException.class,()->r.add(travelBelt(first,YIELD,1,4,3,0,batch())));
        assertEquals(2,r.remaining(first));
        assertThrows(IllegalArgumentException.class,()->r.withdraw(r.trail.onBelt(1),new GroundTrail.Intake(OVER,3,0,3),COLLECT,f.player,45));
    }
    @Test void malformedYieldDoesNotConsumeItsInput(){
        var ref=spawn(a,1);r.add(travelBelt(ref,SAW,1,0,1,0,null));
        var data=batch();data.getList("Products",10).getCompound(1).putInt("Units",0);
        assertThrows(IllegalArgumentException.class,()->r.add(travelBelt(ref,YIELD,1,3,1,0,data)));
        assertThrows(IllegalArgumentException.class,()->r.add(travelBelt(ref,DIVERT,1,3,1,1,null)));
        assertThrows(IllegalArgumentException.class,()->r.add(travelBelt(ref,YIELD,1,3,1,0,new CompoundTag())));
        assertEquals(1,r.remaining(ref));assertEquals(2,r.size());
        r.add(travelBelt(ref,YIELD,1,3,1,0,batch()));assertEquals(3,r.size());
    }
    @Test void perUnitRoundingAlwaysConservesTotal(){
        for(int n=1;n<=1024;n++){
            long value=(n%2==0?65536000000L:37L),total=0;
            for(int i=0;i<n;i++)total+=YieldPlan.share(value,n,i,1);
            assertEquals(value,total);
        }
    }
    @Test void copyConsumesOldIdentityAndPriceFollowsActualProductRecipient(){
        var ref=spawn(a,2);ride(ref,BELT,2,null);
        var hop=travelBelt(ref,SWITCH,1,3,2,0,null);
        r.add(hop);
        assertThrows(IllegalArgumentException.class,()->r.add(hop));
        assertThrows(IllegalArgumentException.class,()->eject(r,ref,1,2,c));
        r.add(travelBelt(ref,PROCESS,3,4,2,0,product("create:iron_sheet")));
        assertNull(r.trail.onBelt(3));assertEquals(0,r.earned(f.player,0,4));
        var saved=restore();
        assertEquals("create:iron_sheet",saved.trail.onBelt(4).identity().getString("id"));
        eject(saved,ref,4,2,c);take(saved,c,1,PICKUP,f.other,22);take(saved,c,1,HOPPER,null,22);
        assertEquals(720,saved.earned(f.other,0,saved.size()));assertEquals(0,saved.earned(f.player,0,saved.size()));
    }
    @Test void pressBranchesCanChangeBeltsMergeAndDeliverWhileTheRemainderStays(){
        var ref=spawn(a,3);ride(ref,BELT,3,null);
        var sheet=product("create:iron_sheet");
        r.add(travelBelt(ref,PROCESS,1,3,1,2,sheet));
        var part=r.trail.onBelt(3).ref();
        assertEquals(3,part.branch());assertEquals(2,r.remaining(ref));
        assertThrows(IllegalArgumentException.class,()->r.add(travelBelt(ref,SWITCH,3,4,1,0,null)));
        r.add(travelBelt(part,SWITCH,3,4,1,0,null));
        r.add(travelBelt(ref,PROCESS,1,5,1,1,sheet));
        var two=r.trail.onBelt(5).ref();
        eject(r,part,4,1,b);eject(r,two,5,1,c);
        merge(part,b,5,4,1,1);
        take(r,b,2,PICKUP,f.player,25);
        var saved=restore();assertEquals(1440,saved.earned(f.player,0,saved.size()));
        assertEquals(1,saved.remaining(ref));assertEquals(0,saved.remaining(part));
        assertEquals(1,saved.trail.count(saved.trail.onBelt(1)));
        assertThrows(IllegalArgumentException.class,()->eject(saved,new Ref(ref.sample(),ref.slot(),77),1,1,a));
    }
    @Test void rejectsUnbalancedTransformOrAmbiguousSplitWithoutChangingTransit(){
        var one=spawn(a,1);spawn(b,2);merge(one,a,2,1,2,1);ride(one,BELT,3,null);
        for(var e:List.of(travelBelt(one,SWITCH,1,5,2,1,null),travelBelt(one,SWITCH,1,6,3,0,null),
                travelBelt(one,PROCESS,1,5,1,2,product("create:iron_sheet")),
                travelBelt(one,PROCESS,1,5,4,0,product("create:iron_sheet")),
                travelBelt(one,PROCESS,1,5,3,0,product("minecraft:air")),
                travelBelt(one,PROCESS,1,5,3,0,product(ITEM))))
            assertThrows(IllegalArgumentException.class,()->r.add(e));
        assertEquals(4,r.size());assertEquals(3,r.trail.count(r.trail.onBelt(1)));
        r.add(travelBelt(one,PROCESS,1,5,3,0,product("create:iron_sheet")));
        eject(r,one,5,3,c);take(r,c,3,PICKUP,f.player,19);
        assertEquals(2160,restore().earned(f.player,0,r.size()));
    }
    @Test void beltDoesNotBecomeIncomeUntilConfirmedDelivery(){
        var ref=spawn(a,3);ride(ref,BELT,3,null);
        assertTrue(r.trail.travelling(1));assertNull(r.ground(a));
        assertTrue(restore().trail.travelling(1));
        assertEquals(0,r.earned(f.player,0,r.size()));
        assertThrows(IllegalArgumentException.class,()->ride(ref,EJECT,3,a));
        assertThrows(IllegalArgumentException.class,()->ride(ref,EJECT,4,c));
        assertThrows(IllegalArgumentException.class,()->ride(ref,BELT,3,null));
        assertThrows(IllegalArgumentException.class,()->travel(ref,c,1,3,END));
        assertThrows(IllegalArgumentException.class,()->merge(ref,b,1,0,3,1));
        assertThrows(IllegalArgumentException.class,()->r.add(gain(ref,PICKUP,3,f.player)));
        ride(ref,EJECT,3,c);
        assertThrows(IllegalArgumentException.class,()->ride(ref,EJECT,3,b));
        take(r,c,1,ENGINEERING,null,13);take(r,c,1,FUNNEL,null,14);take(r,c,1,PICKUP,f.player,15);
        var saved=restore();assertEquals(720,saved.earned(f.player,0,saved.size()));
        assertEquals(0,saved.remaining(ref));
    }
    @Test void partialBeltOutletKeepsTheUnpaidRemainderInTransit(){
        var one=spawn(a,2);var two=spawn(b,3);merge(one,a,2,1,3,2);
        assertThrows(IllegalArgumentException.class,()->r.withdraw(r.ground(a),new GroundTrail.Intake(OVER,5,2,3),BELT_FUNNEL,null,20));
        ride(one,BELT,5,null);
        var g=r.trail.onBelt(1);
        r.withdraw(g,new GroundTrail.Intake(OVER,5,2,3),BELT_FUNNEL,null,20);
        assertNull(r.ground(a));assertEquals(two,restore().trail.onBelt(1).ref());
        assertThrows(IllegalArgumentException.class,()->r.withdraw(g,new GroundTrail.Intake(OVER,5,2,3),BELT_FUNNEL,null,21));
        ride(two,EJECT,2,c);take(r,c,2,PICKUP,f.player,22);
        assertEquals(1440,restore().earned(f.player,0,r.size()));
    }
    @Test void brokenBeltOrAmbiguousDeviceFlowCannotBeReleased(){
        var ref=spawn(a,2);ride(ref,BELT,2,null);
        r.add(new Event(ref,REVIEW,0,14,null,null,null));
        assertFalse(restore().trail.travelling(1));
        assertThrows(IllegalArgumentException.class,()->ride(ref,EJECT,2,c));
        var second=spawn(b,2);merge(second,b,0,4,1,2);
        take(r,b,1,FUNNEL,null,18);
        assertNull(restore().ground(b));assertTrue(r.report().toString().contains("REVIEW"));
    }
    @Test void sameItemDifferentPriceNeverGuessesWhichPartialLineWasTaken(){
        var one=spawn(a,2);var two=line(f.d,GIFT,ITEM,3,800);
        r.add(ground(two,ITEM,b));merge(one,a,2,1,3,2);
        GroundTrailTest.take(r,a,3,HOPPER,null,13);
        assertNull(restore().ground(a));assertEquals(3,r.remaining(two));
    }
}
