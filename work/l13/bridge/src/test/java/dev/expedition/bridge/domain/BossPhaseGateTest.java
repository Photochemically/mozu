package dev.expedition.bridge.domain;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Pure gates for the managed Bonescaller phase transition and its recovery schedule. */
class BossPhaseGateTest {
    private static final String CALLER=BossEncounter.CALLER;
    private static final String STAGE_TWO=BossEncounter.STAGE_TWO;

    @Test void trackedCallerRequiresDungeonTypeAndRootTogether() {
        assertTrue(BossPhaseGate.trackedCaller(true,CALLER,CALLER));
        assertFalse(BossPhaseGate.trackedCaller(false,CALLER,CALLER),"other dimensions never run the managed phase");
        assertFalse(BossPhaseGate.trackedCaller(true,STAGE_TWO,CALLER),"the second phase is not the caller");
        assertFalse(BossPhaseGate.trackedCaller(true,CALLER,STAGE_TWO),"an untracked root never runs the managed phase");
        assertFalse(BossPhaseGate.trackedCaller(true,"minecraft:zombie",CALLER));
        assertFalse(BossPhaseGate.trackedCaller(true,null,CALLER));
        assertFalse(BossPhaseGate.trackedCaller(true,CALLER,null));
    }

    @Test void firstPhaseLethalDamagePreservesThePhaseThreshold() {
        assertTrue(BossPhaseGate.transitionEligible(15f),"exactly the threshold starts the swap");
        assertTrue(BossPhaseGate.transitionEligible(14.9f));
        assertTrue(BossPhaseGate.transitionEligible(1f),"lethal overkill stays eligible for stage two");
        assertFalse(BossPhaseGate.transitionEligible(15.1f),"healthy callers never transition");
        assertFalse(BossPhaseGate.transitionEligible(65f));
    }

    @Test void refusedAdmissionKeepsTheOriginalAndRetriesAfterTheCooldown() {
        long now=1000;
        assertFalse(BossPhaseGate.retryBlocked(0,now),"no schedule means the first attempt runs");
        assertTrue(BossPhaseGate.retryBlocked(BossPhaseGate.nextRetry(now),now),"an attempt schedules the next one");
        assertTrue(BossPhaseGate.retryBlocked(BossPhaseGate.nextRetry(now)-1,now),"the window stays closed one tick early");
        assertFalse(BossPhaseGate.retryBlocked(BossPhaseGate.nextRetry(now),BossPhaseGate.nextRetry(now)),
                "the cooldown expires exactly at the scheduled tick");
        assertFalse(BossPhaseGate.retryBlocked(BossPhaseGate.nextRetry(now),BossPhaseGate.nextRetry(now)+1));
        assertEquals(now+BossPhaseGate.RETRY_TICKS,BossPhaseGate.nextRetry(now));
        // Recovery chain: fail at T, fail at T+20 (admission refused again), succeed at T+40.
        long t1=BossPhaseGate.nextRetry(now),t2=BossPhaseGate.nextRetry(t1);
        assertTrue(BossPhaseGate.retryBlocked(t1,now));
        assertFalse(BossPhaseGate.retryBlocked(t1,t1));
        assertTrue(BossPhaseGate.retryBlocked(t2,t1));
        assertFalse(BossPhaseGate.retryBlocked(t2,t2));
        assertEquals(t1+20,t2);
    }

    @Test void onlyTheActuallyDeadLastPhaseCompletes() {
        assertFalse(BossPhaseGate.terminal(CALLER,CALLER,true,true),"stage one never completes the encounter");
        assertTrue(BossPhaseGate.terminal(CALLER,STAGE_TWO,true,true),"the last phase completes");
        assertFalse(BossPhaseGate.terminal(CALLER,STAGE_TWO,false,true),"a cancelled death never completes");
        assertFalse(BossPhaseGate.terminal(CALLER,STAGE_TWO,true,false),"an unload or discard never completes");
        assertFalse(BossPhaseGate.terminal(CALLER,"minecraft:zombie",true,true));
        assertTrue(BossPhaseGate.terminal("born_in_chaos_v1:fallen_chaos_knight",
                "born_in_chaos_v1:fallen_chaos_knight",true,true),"single-stage bosses complete on their own death");
        assertFalse(BossPhaseGate.terminal("born_in_chaos_v1:fallen_chaos_knight",STAGE_TWO,true,true));
        assertFalse(BossPhaseGate.terminal("minecraft:zombie","minecraft:zombie",true,true),"non-boss roots never complete");
        assertFalse(BossPhaseGate.terminal(null,null,true,true));
    }
}
