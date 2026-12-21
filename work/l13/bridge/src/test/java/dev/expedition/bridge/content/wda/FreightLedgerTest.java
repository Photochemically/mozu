package dev.expedition.bridge.content.wda;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.content.wda.RewardReceipts.*;
import static dev.expedition.bridge.content.wda.RewardReceipts.Action.*;
import static dev.expedition.bridge.content.wda.RewardReceiptTest.*;
import static dev.expedition.bridge.content.wda.GroundTrailTest.*;
import static dev.expedition.bridge.content.wda.BuildingDiscoveryTest.OVER;

class FreightLedgerTest {
    final RewardReceiptTest f=new RewardReceiptTest();
    final RewardReceipts r=f.receipts;
    Ref drop(int n){
        var ref=f.gift(n);r.add(ground(ref,ITEM,UUID.randomUUID()));return ref;
    }
    Event motion(Ref ref,Action action,int from,int into,int n,int base){
        return travelBelt(ref,action,from,into,n,base,null);
    }
    Event draw(Ref ref,Action action,int from,int n,int base,UUID id){
        return new Event(ref,action,0,14,null,id,null,new GroundTrail.Motion(from,r.size()+1,n,base,OVER));
    }
    Event drained(Ref ref,List<Integer> ids,int plain,int count){
        return new Event(ref,DRAIN,0,19,null,null,new DrainPlan(ids,plain).save(),null,
                new GroundTrail.Intake(OVER,count,0,count));
    }
    Event relay(Ref ref,int load,int left){
        return new Event(ref,RELAY,0,19,null,null,null,
                new GroundTrail.Motion(load,r.size()+1,1,left,OVER),new GroundTrail.Intake(OVER,left+1,left,1));
    }
    @Test void beltExitMustNotRetireAPartiallyCollectedDrop(){
        var id=UUID.randomUUID();var a=f.gift(4);r.add(ground(a,ITEM,id));
        r.withdraw(r.ground(id),new GroundTrail.Intake(OVER,4,2,2),HOPPER,null,17);
        var residual=r.ground(id);assertNotNull(residual);
        r.add(relay(a,2,1));
        var out=UUID.randomUUID();
        r.add(new Event(r.trail.onBelt(3).ref(),EJECT,0,20,null,out,null,new GroundTrail.Motion(3,0,1,0,OVER)));
        assertSame(residual,r.ground(id));
        r.withdraw(r.ground(id),new GroundTrail.Intake(OVER,2,0,2),PICKUP,f.player,21);
        r.withdraw(r.ground(out),new GroundTrail.Intake(OVER,1,0,1),PICKUP,f.player,22);
        assertEquals(2160,r.earned(f.player,0,r.size()));
        assertEquals(r.report(),BuildingDiscovery.restore(f.d.checkpoint()).rewards.receipts.report());
    }
    @Test void consecutiveRelayIsBoundToTheOriginalInterval(){
        var id=UUID.randomUUID();var a=f.gift(4);r.add(ground(a,ITEM,id));
        r.withdraw(r.ground(id),new GroundTrail.Intake(OVER,4,1,3),HOPPER,null,17);
        r.withdraw(r.ground(id),new GroundTrail.Intake(OVER,1,0,1),PICKUP,f.player,18);
        assertThrows(IllegalArgumentException.class,()->r.add(relay(a,2,1)));
        r.add(relay(a,2,2));
        assertThrows(IllegalArgumentException.class,()->r.add(drained(a,List.of(2),0,3)));
        r.add(relay(a,2,1));r.add(relay(a,2,0));
        assertThrows(IllegalArgumentException.class,()->r.add(relay(a,2,0)));
        assertEquals(720,r.earned(f.player,0,r.size()));
        for(int i=4;i<=6;i++)MixPlanTest.collect(r,i,f.player);
        assertEquals(2880,r.earned(f.player,0,r.size()));
        assertEquals(r.report(),BuildingDiscovery.restore(f.d.checkpoint()).rewards.receipts.report());
    }
    @Test void pullCanFeedABeltAndSplitMustReconcileAllUnits(){
        var a=drop(2);r.add(motion(a,BASIN,1,0,2,0));
        r.withdraw(r.trail.onBelt(1),new GroundTrail.Intake(OVER,2,1,1),PULL,null,17);
        r.withdraw(r.trail.onBelt(1),new GroundTrail.Intake(OVER,1,0,1),PULL,null,18);
        r.add(relay(a,3,0));MixPlanTest.collect(r,5,f.player);
        var delta=new GroundTrail.Intake(OVER,4,0,4);
        assertThrows(IllegalArgumentException.class,()->r.add(new Event(a,DRAIN,0,45,null,null,
                new DrainPlan(List.of(4),3,List.of(1,2)).save(),null,delta)));
        r.add(new Event(a,DRAIN,0,45,null,null,new DrainPlan(List.of(4),3,List.of(1,3)).save(),null,delta));
        assertThrows(IllegalArgumentException.class,()->r.add(relay(a,4,0)));
        assertEquals(720,r.earned(f.player,0,r.size()));
        assertEquals(r.report(),BuildingDiscovery.restore(f.d.checkpoint()).rewards.receipts.report());
    }
    @Test void twoDropsMixInOneInputThenPartialExtractionReturnsToGround(){
        var a=drop(2);r.add(motion(a,BASIN,1,0,2,0));var b=drop(1);
        r.add(motion(b,JOIN,3,1,1,2));
        var g=r.trail.onBelt(4);assertEquals(3,r.trail.count(g));assertNull(r.trail.onBelt(1));
        var id=UUID.randomUUID();
        r.add(draw(g.ref(),DRAW_IE,4,1,2,id));
        assertEquals(2,r.trail.count(g));assertEquals(1,r.trail.count(r.ground(id)));
        assertThrows(IllegalArgumentException.class,()->r.add(draw(g.ref(),DRAW_IE,4,1,1,id)));
        assertEquals(2,r.trail.count(g));
        var next=BuildingDiscovery.restore(f.d.checkpoint()).rewards.receipts;
        assertEquals(r.report(),next.report());
        assertEquals(0,next.earned(f.player,0,5));
        next.withdraw(next.ground(id),new GroundTrail.Intake(OVER,1,0,1),PICKUP,f.player,15);
        MixPlanTest.collect(next,4,f.other);
        assertEquals(720,next.earned(f.player,0,7));assertEquals(1440,next.earned(f.other,0,7));
    }
    @Test void requireSameIdentityDimensionAndCountsAndRefuseUnrelatedDestination(){
        var a=drop(2);r.add(motion(a,BASIN,1,0,2,0));
        var b=drop(2);var c=line(f.d,BOOK,"patchouli:guide_book",1,100);
        r.add(ground(c,"patchouli:guide_book",UUID.randomUUID()));
        for(var bad:List.of(motion(c,JOIN,4,1,1,2),motion(b,JOIN,3,1,2,1),motion(b,JOIN,3,4,2,1),
                new Event(b,JOIN,0,10,null,null,null,new GroundTrail.Motion(3,1,2,2,"minecraft:the_nether"))))
            assertThrows(IllegalArgumentException.class,()->r.add(bad));
        assertEquals(2,r.remaining(a));assertEquals(2,r.remaining(b));
        r.add(motion(b,JOIN,3,1,2,2));assertEquals(4,r.trail.count(r.trail.onBelt(5)));
    }
    @Test void millFeedsMayJoinButNotImpersonateABasin(){
        var a=drop(1);r.add(motion(a,MILL,1,0,1,0));var b=drop(1);
        assertThrows(IllegalArgumentException.class,()->r.add(motion(b,JOIN,3,1,1,1)));
        r.add(motion(b,MILL_JOIN,3,1,1,1));
        var pile=r.trail.onBelt(4);assertEquals(2,r.trail.count(pile));
        assertThrows(IllegalArgumentException.class,()->r.add(motion(pile.ref(),RESUME_BASIN,4,5,2,0)));
        r.add(motion(pile.ref(),RESUME_MILL,4,5,2,0));
        MixPlanTest.collect(r,5,f.player);assertEquals(1440,r.earned(f.player,0,6));
    }
    @Test void rejectOverstackAndFalseAutomationSource(){
        var a=drop(64);r.add(motion(a,BASIN,1,0,64,0));var b=drop(1);
        assertThrows(IllegalArgumentException.class,()->r.add(motion(b,JOIN,3,1,1,64)));
        r.add(motion(b,BELT,3,0,1,0));
        assertThrows(IllegalArgumentException.class,()->r.add(draw(b,DRAW_CREATE,3,1,0,UUID.randomUUID())));
        assertThrows(IllegalArgumentException.class,()->r.add(draw(a,DRAW_IE,1,2,62,UUID.randomUUID())));
        var id=UUID.randomUUID();r.add(draw(a,DRAW_CREATE,1,64,0,id));
        assertNull(r.trail.onBelt(1));assertEquals(64,r.trail.count(r.ground(id)));
    }
    @Test void severalHopperLoadsReachOneBoxWithoutBillingAgain(){
        var a=drop(3);r.add(motion(a,BASIN,1,0,3,0));
        r.withdraw(r.trail.onBelt(1),new GroundTrail.Intake(OVER,3,2,1),PULL,null,16);
        r.withdraw(r.trail.onBelt(1),new GroundTrail.Intake(OVER,2,1,1),PULL,null,17);
        assertThrows(IllegalArgumentException.class,()->r.add(drained(a,List.of(3,4),5,6)));
        assertThrows(IllegalArgumentException.class,()->r.add(drained(a,List.of(3,5),5,7)));
        r.add(drained(a,List.of(3,4),5,7));
        assertEquals(0,r.earned(f.player,0,5));assertEquals(1,r.remaining(a));
        var next=BuildingDiscovery.restore(f.d.checkpoint()).rewards.receipts;
        assertEquals(r.report(),next.report());
        assertThrows(IllegalArgumentException.class,()->next.add(drained(a,List.of(4),0,1)));
        MixPlanTest.collect(next,1,f.player);assertEquals(720,next.earned(f.player,0,6));
    }
    @Test void hopperAndLegacyDispatchCannotUseOneReceiptTwice(){
        var id=UUID.randomUUID();var a=f.gift(1);r.add(ground(a,ITEM,id));
        var once=new GroundTrail.Intake(OVER,1,0,1);
        r.withdraw(r.ground(id),once,HOPPER,null,17);
        r.add(drained(a,List.of(2),1,2));assertNull(r.trail.candidate(2));
        assertThrows(IllegalArgumentException.class,()->r.add(new Event(a,DISPATCH,0,20,null,null,null,
                new GroundTrail.Motion(2,0,1,0,OVER),once)));
        assertThrows(IllegalArgumentException.class,()->new DrainPlan(List.of(2,2),0));
        assertThrows(IllegalArgumentException.class,()->new DrainPlan(List.of(3,2),0));
        var forged=new DrainPlan(List.of(2),0).save();forged.putInt("Extra",1);
        assertThrows(IllegalArgumentException.class,()->DrainPlan.read(forged));
    }
}
