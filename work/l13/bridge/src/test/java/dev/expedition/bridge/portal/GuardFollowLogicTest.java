package dev.expedition.bridge.portal;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import org.junit.jupiter.api.Test;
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

    // --- target choice ------------------------------------------------------

    @Test void nobodyOutsideTheStartEdgeNeedsFollowing() {
        double inside=GuardFollowGoal.START_DISTANCE_SQUARED/2;
        assertEquals(-1,GuardFollowGoal.pickFollowTarget(new double[]{inside,inside,0},-1,-1,0,0));
        assertEquals(-1,GuardFollowGoal.pickFollowTarget(new double[0],-1,-1,0,0));
    }

    @Test void nearestNeedyAllyWinsAndTheCurrentOneStaysWhileCloseEnough() {
        double needy=GuardFollowGoal.START_DISTANCE_SQUARED+1;
        double far=needy*2;
        assertEquals(1,GuardFollowGoal.pickFollowTarget(new double[]{far,needy},-1,-1,0,0));
        // A current ally inside the keep radius is kept even if another ally is nearer.
        assertEquals(0,GuardFollowGoal.pickFollowTarget(new double[]{needy,needy+2},0,-1,0,0));
        // Beyond the keep radius the current ally loses its preference.
        double keep=GuardFollowGoal.KEEP_DISTANCE_SQUARED;
        assertEquals(1,GuardFollowGoal.pickFollowTarget(new double[]{keep+1,needy},0,-1,0,0));
    }

    @Test void anUnreachableNearestAllyIsSkippedForTheAlternativeAndRetriedLater() {
        double needy=GuardFollowGoal.START_DISTANCE_SQUARED+1;
        long now=1000;
        long failedAt=now-40;
        assertEquals(1,GuardFollowGoal.pickFollowTarget(new double[]{needy,needy+2},-1,0,failedAt,now));
        // No alternative: the failed ally is still followed rather than standing still.
        assertEquals(0,GuardFollowGoal.pickFollowTarget(new double[]{needy},-1,0,failedAt,now));
        // After the retry window the failed ally becomes eligible again.
        assertEquals(0,GuardFollowGoal.pickFollowTarget(new double[]{needy,needy+2},-1,0,
                failedAt-GuardFollowGoal.UNREACHABLE_RETRY,now));
        // Current-ally stability applies before the failure penalty.
        assertEquals(1,GuardFollowGoal.pickFollowTarget(new double[]{needy+2,needy},1,0,failedAt,now));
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

    @Test void guardianMirrorRecordsEachAllyOnceAndCapsAtTwo() {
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
        assertFalse(MechanicState.addGuardedUnit(state,guardianId,allyC));
        assertEquals(2,MechanicState.guardedUnits(state).size(),"a guardian protects at most two allies");
        // Reload round-trip keeps the mirror.
        var reloaded=state.copy();
        assertEquals(List.of(allyA,allyB),MechanicState.guardedUnits(reloaded));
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
