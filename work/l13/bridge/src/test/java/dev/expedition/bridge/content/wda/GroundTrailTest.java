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
