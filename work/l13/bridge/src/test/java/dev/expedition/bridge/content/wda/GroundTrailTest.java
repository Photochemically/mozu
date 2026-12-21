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
    @Test void sameItemDifferentPriceNeverGuessesWhichPartialLineWasTaken(){
        var one=spawn(a,2);var two=line(f.d,GIFT,ITEM,3,800);
        r.add(ground(two,ITEM,b));merge(one,a,2,1,3,2);
        GroundTrailTest.take(r,a,3,HOPPER,null,13);
        assertNull(restore().ground(a));assertEquals(3,r.remaining(two));
    }
}
