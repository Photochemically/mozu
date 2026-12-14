package dev.expedition.bridge.portal;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;
import net.minecraft.world.phys.Vec3;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

/** Pure follow-band gates, target choice and the guardian-side link mirror, all tag-level. */
class GuardFollowLogicTest {

    // --- follow bands -------------------------------------------------------

    @Test void followEngagesOnlyBetweenTheStartEdgeAndTheEngageRadius() {
        double start=GuardFollowGoal.START_DISTANCE_SQUARED;
        double engage=GuardFollowGoal.ENGAGE_RADIUS_SQUARED;
        assertFalse(GuardFollowGoal.engage(0));
        assertFalse(GuardFollowGoal.engage(start),"exactly on the start edge is still covered");
        assertTrue(GuardFollowGoal.engage(Math.nextUp(start)));
        assertTrue(GuardFollowGoal.engage((start+engage)/2));
        assertTrue(GuardFollowGoal.engage(engage),"the engage radius boundary is inclusive");
        assertFalse(GuardFollowGoal.engage(Math.nextUp(engage)));
    }

    @Test void followHoldsUntilTheInnerCircleAndDropsLostAllies() {
        double stop=GuardFollowGoal.STOP_DISTANCE_SQUARED;
        double engage=GuardFollowGoal.ENGAGE_RADIUS_SQUARED;
        assertFalse(GuardFollowGoal.withinFollowBand(0));
        assertFalse(GuardFollowGoal.withinFollowBand(stop),"the inner circle boundary stops the follow");
        assertTrue(GuardFollowGoal.withinFollowBand(Math.nextUp(stop)));
        assertTrue(GuardFollowGoal.withinFollowBand(engage));
        assertFalse(GuardFollowGoal.withinFollowBand(Math.nextUp(engage)));
        // Hysteresis: the running follow keeps going between the inner and outer edges.
        assertTrue(GuardFollowGoal.withinFollowBand(GuardFollowGoal.START_DISTANCE_SQUARED));
    }

    // Exercise the actual policy used at idle and during a running goal.
    private static GuardFollowPlan.Ally at(double x) {
        return new GuardFollowPlan.Ally(UUID.randomUUID(),new Vec3(x,0,0));
    }

    @Test void nobodyOutsideTheStartEdgeNeedsFollowing() {
        var plan=new GuardFollowPlan();
        assertNull(plan.choose(Vec3.ZERO,List.of(at(6.5)),false,0));
        assertNull(plan.choose(Vec3.ZERO,List.of(),false,10));
    }

    @Test void aRunningFollowUsesTheInnerStopBand() {
        var plan=new GuardFollowPlan();
        var a=at(7);
        assertNotNull(plan.choose(Vec3.ZERO,List.of(a),false,0));
        assertNotNull(plan.choose(new Vec3(2,0,0),List.of(a),true,10));
        assertNull(plan.choose(new Vec3(3,0,0),List.of(a),true,20));
        assertNull(plan.choose(new Vec3(2,0,0),List.of(a),false,30));
    }

    @Test void alreadyCoveringTwoDoesNotWalkOutOfRangeToFollowTheFartherOne() {
        var plan=new GuardFollowPlan();
        var both=List.of(at(-6),at(7));
        for(int tick=0;tick<=200;tick+=10)
            assertNull(plan.choose(Vec3.ZERO,both,false,tick));
        assertNull(plan.choose(Vec3.ZERO,List.of(at(-8),at(8)),true,210));
    }

    @Test void sharedDestinationRequiresBothAlliesToBeInReachAtTheActualPathEnd() {
        var plan=new GuardFollowPlan();
        var pair=List.of(at(-6),at(12));
        var aim=plan.choose(Vec3.ZERO,pair,false,0);
        assertTrue(aim.shared());
        assertEquals(new Vec3(3,0,0),aim.destination());
        assertFalse(aim.reached(new Vec3(1,0,0)));
        assertTrue(aim.reached(aim.destination()));
        assertNull(plan.choose(aim.destination(),pair,true,10));
        assertTrue(plan.choose(Vec3.ZERO,List.of(at(-5),at(11)),false,20).shared());
    }

    @Test void aBlockedCurrentAllyLosesPriorityEvenInsideTheKeepBand() {
        var plan=new GuardFollowPlan();
        var a=at(7);
        var b=at(11);
        var first=plan.choose(Vec3.ZERO,List.of(a),false,0);
        plan.failed(first,1);
        assertTrue(plan.scanDue(2));
        var next=plan.choose(Vec3.ZERO,List.of(a,b),true,2);
        assertEquals(b,next.first());
        assertFalse(next.shared());
        assertFalse(next.reached(new Vec3(3,0,0)));
        assertTrue(next.reached(new Vec3(7,0,0)));
        assertEquals(b,plan.choose(Vec3.ZERO,List.of(a,b),true,160).first());
        assertTrue(plan.choose(Vec3.ZERO,List.of(a,b),true,161).shared());
    }

    @Test void failedMidpointFallsBackToAnAllyWithoutRepeatedMidpointAttempts() {
        var plan=new GuardFollowPlan();
        var a=at(10);
        var b=at(15);
        var pair=List.of(a,b);
        var shared=plan.choose(Vec3.ZERO,pair,false,0);
        plan.failed(shared,0);
        var fallback=plan.choose(Vec3.ZERO,pair,false,2);
        assertFalse(fallback.shared());
        assertEquals(a,fallback.first());
        plan.failed(fallback,4);
        var alt=plan.choose(Vec3.ZERO,pair,false,6);
        assertEquals(b,alt.first());
        plan.failed(alt,6);
        assertNull(plan.choose(Vec3.ZERO,pair,false,8));
        assertTrue(plan.choose(Vec3.ZERO,pair,false,166).shared());
    }

    @Test void separatedTargetsStayStableAndUnloadOrDeathReleasesTheChoice() {
        var plan=new GuardFollowPlan();
        var a=at(-11);
        var b=at(12);
        assertEquals(a,plan.choose(Vec3.ZERO,List.of(a,b),false,0).first());
        assertEquals(a,plan.choose(new Vec3(1,0,0),List.of(b,a),true,10).first());
        assertEquals(b,plan.choose(Vec3.ZERO,List.of(b),true,20).first());
        assertNull(plan.choose(Vec3.ZERO,List.of(),true,30));
        assertNull(plan.choose(Vec3.ZERO,List.of(at(-3),at(20)),false,40));
    }

    @Test void serverTimeControlsScansAndEarlyRepathRatherThanSelectorCallCount() {
        var plan=new GuardFollowPlan();
        var ally=at(9);
        plan.choose(Vec3.ZERO,List.of(ally),false,100);
        assertTrue(plan.pathDue(ally.pos(),100));
        plan.requested(ally.pos(),100);
        for(long tick=101;tick<110;tick++)assertFalse(plan.scanDue(tick));
        assertTrue(plan.scanDue(110));
        assertFalse(plan.pathDue(ally.pos(),119));
        assertTrue(plan.pathDue(ally.pos(),120));
        assertFalse(plan.pathDue(new Vec3(14,0,0),103));
        assertFalse(plan.pathDue(new Vec3(13,0,0),104));
        assertTrue(plan.pathDue(new Vec3(14,0,0),104));
        plan.requested(ally.pos(),120);
        var single=plan.choose(Vec3.ZERO,List.of(ally),true,120);
        plan.failed(single,120);
        assertNull(plan.choose(Vec3.ZERO,List.of(ally),false,122));
        assertNotNull(plan.choose(Vec3.ZERO,List.of(ally),false,140));
    }

    @Test void acceptedButStalledRouteCannotLockMovementForever() {
        var plan=new GuardFollowPlan();
        for(int i=0;i<60;i++) {
            if(i%20==0)plan.requested(new Vec3(11,0,0),i);
            assertFalse(plan.stalled(Vec3.ZERO,i));
        }
        assertTrue(plan.stalled(Vec3.ZERO,60));
        plan.invalidatePath();
        assertFalse(plan.stalled(Vec3.ZERO,61));
        assertFalse(plan.stalled(new Vec3(1,0,0),120));
        assertFalse(plan.stalled(new Vec3(1,0,0),121));
    }

    @Test void cadenceAndPriorityConstantsKeepTheGoalOutOfTheWay() {
        assertEquals(3,GuardFollowGoal.PRIORITY,"below BiC melee goals (1), above sun/stroll (4/5)");
        assertTrue(GuardFollowGoal.SCAN_INTERVAL>=5,"ally scans are rate-limited");
        assertTrue(GuardFollowGoal.PATH_INTERVAL>=10,"path recomputes are rate-limited");
        assertTrue(GuardFollowGoal.STOP_DISTANCE<GuardFollowGoal.START_DISTANCE);
        assertTrue(GuardFollowGoal.START_DISTANCE<GuardFollowGoal.KEEP_DISTANCE);
        assertTrue(GuardFollowGoal.KEEP_DISTANCE<GuardFollowGoal.ENGAGE_RADIUS);
        assertTrue(GuardFollowGoal.ENGAGE_RADIUS>MechanicState.GUARD_RADIUS,
                "the follow radius extends beyond the protection band so reunions happen");
    }

    @Test void coversAnAcuteTriangleAndDoesNotChaseWhenAllThreeAreSafe() {
        var plan=new GuardFollowPlan();
        var a=at(-8);
        var b=at(8);
        var c=new GuardFollowPlan.Ally(UUID.randomUUID(),new Vec3(0,0,14));
        var team=List.of(a,b,c);
        var aim=plan.choose(Vec3.ZERO,team,false,0);
        assertEquals(c,aim.third());
        assertTrue(aim.reached(aim.destination()));
        assertFalse(aim.reached(Vec3.ZERO));
        assertTrue(aim.sameTargets(plan.choose(Vec3.ZERO,team,true,10)));
        assertNull(plan.choose(aim.destination(),team,true,20));
        assertFalse(aim.sameTargets(new GuardFollowPlan.Aim(a,b)));
    }

    @Test void collinearGroupDegradesToStablePairsAndNeverOscillatesForAThird() {
        var plan=new GuardFollowPlan();
        var group=List.of(at(1),at(8),at(21));
        var aim=plan.choose(Vec3.ZERO,group,false,0);
        assertEquals(new Vec3(11,0,0),aim.destination());
        assertTrue(aim.reached(aim.destination()));
        plan.failed(aim,1);
        assertNull(plan.choose(Vec3.ZERO,group,false,2),"keep the two already in range");
        var blocked=List.of(at(-8),at(8),at(23));
        assertNull(plan.choose(Vec3.ZERO,blocked,false,10));
        var regained=plan.choose(Vec3.ZERO,group,false,161);
        assertNotNull(regained.third());
    }

    @Test void blockedTripleThenPairBacksOffIndependentlyAndLosesUnloadedTargets() {
        var plan=new GuardFollowPlan();
        var group=List.of(at(11),at(14),at(18));
        var triple=plan.choose(Vec3.ZERO,group,false,0);
        assertNotNull(triple.third());
        plan.failed(triple,1);
        var nearby=plan.choose(Vec3.ZERO,group,false,2);
        assertTrue(nearby.shared());
        assertNull(nearby.third());
        plan.failed(nearby,3);
        var alternative=plan.choose(Vec3.ZERO,group,false,4);
        assertTrue(alternative.shared());
        assertFalse(nearby.sameTargets(alternative));
        assertEquals(group.get(1),plan.choose(Vec3.ZERO,List.of(group.get(1)),false,14).first());
        assertNotNull(plan.choose(Vec3.ZERO,group,false,161).third());
    }

    // --- guardian-side mirror ------------------------------------------------

    private static CompoundTag boundGuardianState(UUID unit,UUID portal,List<String> ids,int nativeSlots) {
        var state=new CompoundTag();
        state.putUUID("Portal",portal);
        state.putUUID("Unit",unit);
        state.putInt("Native",nativeSlots);
        var list=new ListTag();
        for(var id:ids)list.add(StringTag.valueOf(id));
        state.put("Ids",list);
        return state;
    }

    @Test void guardianMirrorRecordsEachAllyOnceAndCapsAtThree() {
        var guardianId=UUID.randomUUID();
        var allyA=UUID.randomUUID();
        var allyB=UUID.randomUUID();
        var allyC=UUID.randomUUID();
        var state=boundGuardianState(guardianId,UUID.randomUUID(),List.of(MechanicState.GUARD),1);
        assertEquals(0,MechanicState.guardedUnits(state).size(),"no mirror before any link is recorded");
        assertTrue(MechanicState.addGuardedUnit(state,guardianId,allyA));
        assertFalse(MechanicState.addGuardedUnit(state,guardianId,allyA),"duplicate links collapse");
        assertEquals(List.of(allyA),MechanicState.guardedUnits(state));
        assertTrue(MechanicState.addGuardedUnit(state,guardianId,allyB));
        assertEquals(List.of(allyA,allyB),MechanicState.guardedUnits(state));
        assertTrue(MechanicState.addGuardedUnit(state,guardianId,allyC));
        assertFalse(MechanicState.addGuardedUnit(state,guardianId,UUID.randomUUID()));
        assertEquals(3,MechanicState.guardedUnits(state).size());
        // Reload round-trip keeps the mirror.
        var reloaded=state.copy();
        assertEquals(List.of(allyA,allyB,allyC),MechanicState.guardedUnits(reloaded));
    }

    @Test void mirrorRefusesSelfLinksAndMechanicFreeGuardians() {
        var guardianId=UUID.randomUUID();
        var guardState=boundGuardianState(guardianId,UUID.randomUUID(),List.of(MechanicState.GUARD),1);
        assertFalse(MechanicState.addGuardedUnit(guardState,guardianId,guardianId),"never mirrors itself");
        assertFalse(MechanicState.addGuardedUnit(guardState,guardianId,null));
        assertEquals(0,MechanicState.guardedUnits(guardState).size());

        var plain=boundGuardianState(guardianId,UUID.randomUUID(),List.of(),1);
        assertFalse(MechanicState.addGuardedUnit(plain,guardianId,UUID.randomUUID()));
        assertEquals(0,MechanicState.guardedUnits(plain).size(),"only a paid guard mechanic mirrors links");
    }

    @Test void oldSavesWithoutMirrorReadAsEmptyAndProtectsUsesTheVictimSideBinding() {
        var guardianId=UUID.randomUUID();
        var allyId=UUID.randomUUID();
        var portal=UUID.randomUUID();
        var guardianState=boundGuardianState(guardianId,portal,List.of(MechanicState.GUARD),1);
        assertEquals(0,MechanicState.guardedUnits(guardianState).size(),"pre-mirror saves expose an empty mirror");

        var allyState=boundGuardianState(allyId,portal,List.of(),0);
        allyState.putUUID("Guardian",guardianId);
        // The victim-side binding alone is enough for the tag-level link predicate.
        assertTrue(MechanicState.linked(guardianState,allyState));
        assertEquals(guardianId,allyState.getUUID("Guardian"));
    }

    @Test void oldSaveRecoversSecondReturningAllyWithoutReplacingTheFirstOrAddingSlots() {
        var self=UUID.randomUUID();
        var a=UUID.randomUUID();
        var b=UUID.randomUUID();
        var saved=boundGuardianState(self,UUID.randomUUID(),List.of(MechanicState.GUARD),1);
        assertTrue(MechanicState.addGuardedUnit(saved,self,a));
        var afterReload=saved.copy();
        assertFalse(MechanicState.addGuardedUnit(afterReload,self,a));
        assertTrue(MechanicState.addGuardedUnit(afterReload,self,b));
        assertEquals(List.of(a,b),MechanicState.guardedUnits(afterReload));
        assertEquals(2,MechanicState.slots(afterReload));
        var c=UUID.randomUUID();
        assertTrue(MechanicState.addGuardedUnit(afterReload,self,c));
        assertEquals(List.of(a,b,c),MechanicState.guardedUnits(afterReload.copy()));
        assertEquals(2,MechanicState.slots(afterReload));
        assertFalse(MechanicState.addGuardedUnit(afterReload,self,UUID.randomUUID()));
    }

    @Test void invalidMirrorEntriesCannotCrashOrExceedThePaidLimit() {
        var self=UUID.randomUUID();
        var a=UUID.randomUUID();
        var b=UUID.randomUUID();
        var state=boundGuardianState(self,UUID.randomUUID(),List.of(MechanicState.GUARD),1);
        var stale=new ListTag();
        stale.add(new net.minecraft.nbt.IntArrayTag(new int[]{1}));
        var c=UUID.randomUUID();
        for(var id:List.of(self,a,a,b,c,UUID.randomUUID()))stale.add(NbtUtils.createUUID(id));
        state.put("GuardedUnits",stale);
        assertEquals(List.of(a,b,c),MechanicState.guardedUnits(state));
        assertFalse(MechanicState.addGuardedUnit(state,UUID.randomUUID(),a));
    }

    @Test void nbtRoundTripKeepsTheMirrorListShape() {
        var state=new CompoundTag();
        state.putUUID("Portal",UUID.randomUUID());
        state.putUUID("Unit",UUID.randomUUID());
        state.putInt("Native",1);
        var ids=new ListTag();
        ids.add(StringTag.valueOf(MechanicState.GUARD));
        state.put("Ids",ids);
        var units=new ListTag();
        units.add(NbtUtils.createUUID(UUID.randomUUID()));
        units.add(NbtUtils.createUUID(UUID.randomUUID()));
        state.put("GuardedUnits",units);
        var copy=state.copy();
        assertEquals(2,copy.getList("GuardedUnits",Tag.TAG_INT_ARRAY).size());
        assertEquals(net.minecraft.nbt.NbtUtils.loadUUID(copy.getList("GuardedUnits",Tag.TAG_INT_ARRAY).get(0)),
                net.minecraft.nbt.NbtUtils.loadUUID(state.getList("GuardedUnits",Tag.TAG_INT_ARRAY).get(0)));
    }
}
