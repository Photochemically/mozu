package dev.expedition.bridge.diagnostics;

import dev.expedition.bridge.domain.BlockBounds;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.diagnostics.CageTrace.*;
import static dev.expedition.bridge.diagnostics.CageTrace.Result.*;

class CageTraceTest {
    private final UUID instance=UUID.randomUUID();
    private final CageTrace trace=new CageTrace(instance,new BlockBounds(-4,0,3,80,64,90),100);
    private final Pos pos=new Pos(10,20,30);
    private Cage cage(){return trace.source(pos,"fixture");}

    @Test void onlySourceBlockAndSelectedInstanceDetermineMembership() {
        assertTrue(trace.matches(null));
        assertTrue(trace.matches(instance));
        assertFalse(trace.matches(UUID.randomUUID()));
        assertNull(trace.source(new Pos(-5,0,3),"outside"));
        assertNull(trace.source(new Pos(80,65,90),"above"));
        assertNotNull(trace.source(new Pos(-4,0,3),"edge"));
        assertNotNull(trace.source(new Pos(80,64,90),"edge"));
        assertSame(cage(),trace.source(new Pos(10,20,30),"fixture"));
        assertEquals(3,trace.size());
    }

    @Test void apotheosisProximityAndRedstoneProduceOneFinalAnswerPerTick() {
        var c=cage();
        c.activation(100,true);
        c.activation(100,false);
        c.activation(101,true);
        c.activation(101,true);
        c.activation(102,false);
        assertEquals(3,c.ticks);
        assertEquals(1,c.activeTicks);
        assertFalse(c.active);
        assertEquals(0,trace.attempts());
        assertTrue(c.json().get("lastObserved").isJsonNull());
        assertFalse(c.json().has("lastPlacement"));
    }

    @Test void resetIsNotASwitchAndOnlyAnObservedChangeCanIntroduceVex() {
        var c=cage();
        String spirit="born_in_chaos_v1:restless_spirit";
        c.observe(spirit,false);
        c.attempt();
        c.check(spirit,false,false,pos,0,0);
        c.resets++;
        c.observe(spirit,false);
        assertEquals(0,c.switches);
        assertEquals(1,c.resets);
        assertFalse(c.outcomes.containsKey("minecraft:vex"));
        c.observe("minecraft:vex",true);
        assertEquals(1,c.switches);
        assertEquals(spirit,c.lastAttempt);
        c.attempt();
        assertTrue(c.customRules);
        assertEquals(2,trace.attempts());
        assertEquals(1,c.placements);
        assertEquals(1,c.outcomes.get(spirit).get(ORIGINAL_DENY));
        assertEquals(Map.of(ATTEMPT,1),c.outcomes.get("minecraft:vex"));
    }

    @Test void distinguishesDefaultEventAndMissingPlacementEvidence() {
        assertEquals(ORIGINAL_DENY,placement(false,false));
        assertEquals(EVENT_DENY,placement(true,false));
        assertEquals(DEFAULT_ALLOW,placement(true,true));
        assertEquals(EVENT_ALLOW,placement(false,true));
        assertEquals(UNKNOWN_DENY,placement(null,false));
        assertEquals(UNKNOWN_ALLOW,placement(null,true));
    }

    @Test void nestedPlacementWithSimilarArgumentsCannotSupplyTheDefaultResult() {
        var type=new Object();
        var level=new Object();
        var rng=new Object();
        var call=new PlacementCall(type,level,pos,rng);
        call.capture(type,level,new Pos(10,20,30),rng,true);
        call.capture(type,level,pos,new Object(),true);
        call.capture(type,new Object(),pos,rng,true);
        call.capture(new Object(),level,pos,rng,true);
        assertNull(call.original());
        call.capture(type,level,pos,rng,false);
        call.capture(type,level,pos,rng,true);
        assertEquals(Boolean.FALSE,call.original());
    }

    @Test void naturalSpawnAtIdenticalCoordinatesCannotClaimCageAdmission() {
        record FakeMob(Pos pos){}
        var natural=new FakeMob(pos);
        var spawned=new FakeMob(pos);
        assertEquals(natural,spawned);
        var pending=new PendingByIdentity<FakeMob,Cage>();
        pending.put(spawned,cage());
        assertNull(pending.get(natural));
        assertNull(pending.take(natural));
        assertSame(cage(),pending.take(spawned));
        assertNull(pending.take(spawned));
        pending.finishTick((entity,row)->fail("double counted admission"));
    }

    @Test void unconfirmedObjectsExpireAtTickBoundary() {
        var pending=new PendingByIdentity<Object,Cage>();
        var mob=new Object();
        pending.put(mob,cage());
        pending.finishTick((entity,row)->row.count("fixture",addition(null,true,false,false)));
        pending.finishTick((entity,row)->fail("double counted expiration"));
        assertNull(pending.take(mob));
        assertEquals(Map.of(ADD_UNCONFIRMED,1),cage().outcomes.get("fixture"));
    }

    @Test void finalAdmissionTakesPriorityAndNeverConfusesOutOfBoundsWithSuccessInside() {
        assertEquals(ADDED_INSIDE,addition(true,true,false,false));
        assertEquals(ADDED_OUTSIDE,addition(true,false,true,true));
        assertEquals(JOIN_CANCELLED,addition(false,true,true,false));
        assertEquals(FINALIZE_CANCELLED,addition(null,true,false,true));
        assertEquals(ADD_FAILED,addition(false,true,false,false));
        assertEquals(ADD_UNCONFIRMED,addition(null,true,false,false));
    }

    @Test void snapshotsSeparateTwoCagesWithSameMobAndPreserveUnknownLight() {
        var a=cage();
        var b=trace.source(new Pos(10,27,30),"apoth");
        a.check("skeleton",true,false,new Pos(10,20,31),-1,-1);
        b.check("skeleton",true,true,new Pos(11,27,30),2,0);
        b.count("skeleton",POSITION_REJECT);
        var before=trace.snapshot(110);
        b.count("skeleton",POSITION_PASS);
        var rows=before.getAsJsonArray("cages");
        assertEquals(2,rows.size());
        var bottom=rows.get(0).getAsJsonObject();
        assertEquals(-1,bottom.getAsJsonObject("lastPlacement").get("blockLight").getAsInt());
        assertEquals(1,bottom.getAsJsonObject("byEntity").getAsJsonObject("skeleton").size());
        var top=rows.get(1).getAsJsonObject().getAsJsonObject("byEntity").getAsJsonObject("skeleton");
        assertTrue(top.has("POSITION_REJECT"));
        assertFalse(top.has("ADDED_INSIDE"));
        assertFalse(top.has("POSITION_PASS"));
        assertFalse(top.has("EVENT_DENY"));
    }

    @Test void boundedRowsAndOverflowRetainExistingCounts() {
        var first=cage();
        for(int i=0;i<MAX_CAGES;i++)trace.source(new Pos(i,1,4),"test");
        assertEquals(MAX_CAGES,trace.size());
        assertTrue(trace.snapshot(111).get("truncated").getAsBoolean());
        assertSame(first,cage());
        for(int i=0;i<MAX_TYPES+10;i++)first.count("test:"+i,POSITION_PASS);
        first.count("test:0",POSITION_REJECT);
        assertTrue(first.json().get("typesTruncated").getAsBoolean());
        assertEquals(MAX_TYPES+1,first.outcomes.size());
        assertEquals(10,first.outcomes.get("other").get(POSITION_PASS));
        assertEquals(1,first.outcomes.get("test:0").get(POSITION_REJECT));
    }

    @Test void closedWindowRetainsFirstReasonAndDoesNotAcceptMoreCages() {
        cage().activation(101,true);
        trace.stop(100+MAX_TICKS,"timeout");
        var frozen=trace.snapshot(7000);
        trace.stop(8100,"operator");
        assertFalse(trace.running());
        assertNull(cage());
        assertEquals(frozen,trace.snapshot(9100));
        assertEquals(6100,frozen.get("throughTick").getAsLong());
        assertEquals("timeout",frozen.get("stopReason").getAsString());
    }
}
