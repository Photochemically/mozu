package dev.expedition.bridge.portal;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.portal.CombatCue.*;

class CombatCueTest {
    private static final UUID GUARD=UUID.randomUUID();
    private static MechanicView.Snapshot sample(String id,boolean guarded,boolean active,double pool,
                                                 boolean warned,boolean pending,boolean fired,boolean locked,boolean ready) {
        boolean protecting=id.equals("guard");
        var units=protecting?List.of(new MechanicView.GuardedUnit(UUID.randomUUID(),true,active)):List.<MechanicView.GuardedUnit>of();
        return new MechanicView.Snapshot(id.isEmpty()?List.of():List.of(id),guarded,guarded?GUARD:null,guarded && active,
                units.stream().map(MechanicView.GuardedUnit::id).toList(),units,id.equals("armor"),pool<=0,pool,10,
                warned,fired,pending,100,locked,ready,locked?UUID.randomUUID():null,200,id.equals("tough")?1.5:1,
                false,null,false,false,List.of(),0);
    }
    private static CombatCue armor(double pool) {
        return from(sample("armor",false,false,pool,false,false,false,false,false),false,false,false);
    }

    @Test void ordinaryEntitiesDoNotGetBuffsFromUnrelatedSignals() {
        var view=sample("",false,false,10,true,true,true,true,true);
        assertEquals(EMPTY,from(view,true,true,true));
        assertFalse(shouldSend(EMPTY,EMPTY,0));
    }
    @Test void armorHandlesTheKnown16Health6PoolSampleAndBrokenAndTinyPools() {
        assertEquals(60,armor(6).armor());
        assertEquals(100,armor(30).armor());
        assertEquals(1,armor(0.01).armor());
        assertEquals(EMPTY,armor(0));
        assertEquals(EMPTY,armor(-1));
    }
    @Test void guardAndAllyKeepSeparateBadgesAndLoseTheLinkWhenSeparatedOrUnloaded() {
        var guard=from(sample("guard",false,true,0,false,false,false,false,false),false,false,false);
        assertTrue(guard.guard() && guard.projecting());
        var inside=sample("",true,true,0,false,false,false,false,false);
        var outside=sample("",true,false,0,false,false,false,false,false);
        var linked=from(inside,false,false,true);
        assertEquals(GUARD,linked.activeGuard());
        assertTrue(linked.protectedAlly());
        assertEquals(EMPTY,from(inside,false,false,false));
        var separated=from(outside,false,false,true);
        assertNull(separated.activeGuard());
        assertTrue(separated.protectedAlly());
    }
    @Test void frenzyWarningAndPendingAreDistinctFromAConsumedAbility() {
        assertEquals(Stage.READY,from(sample("frenzy",false,false,0,false,false,false,false,false),true,false,false).frenzy());
        for(var warned:List.of(true,false))
            assertEquals(Stage.WARNING,from(sample("frenzy",false,false,0,warned,!warned,false,false,false),false,false,false).frenzy());
        var triggered=sample("frenzy",false,false,0,true,false,true,false,false);
        assertEquals(Stage.ACTIVE,from(triggered,true,false,false).frenzy());
        assertEquals(Stage.SPENT,from(triggered,false,false,false).frenzy());
    }
    @Test void strikeLockAndWindowAreDistinctAndNeverIncludeTargetIdentity() {
        for(var state:List.of(Stage.READY,Stage.WARNING,Stage.ACTIVE)) {
            var v=sample("strong",false,false,0,false,false,false,state!=Stage.READY,state==Stage.ACTIVE);
            var cue=from(v,false,false,false);
            assertEquals(state,cue.strike());
            assertNull(cue.activeGuard());
        }
    }
    @Test void toughnessOnlyReportsHalfHealthForAnAssignedMob() {
        var view=sample("tough",false,false,0,false,false,false,false,false);
        assertTrue(from(view,false,false,false).tough());
        assertFalse(from(view,false,false,false).wounded());
        assertTrue(from(view,false,true,false).wounded());
    }

    @Test void observerDeltasDoNotReplayImpactsOnLateJoinOrRangeExit() {
        var full=armor(10);
        var low=armor(6);
        assertTrue(shouldSend(EMPTY,full,0));
        assertFalse(shouldSend(full,full,0));
        assertTrue(shouldSend(full,low,0));
        assertTrue(shouldSend(low,EMPTY,0));
        assertTrue(shouldSend(low,low,ABSORB));
        assertEquals(0,pulses(ABSORB,EMPTY,true));
        assertEquals(0,pulses(BREAK,low,false));
        assertEquals(BREAK|STRIKE,pulses(ABSORB|BREAK|STRIKE,low,true));
    }

    @Test void allWireStatesRoundTripIncludingClearAndGuardUuid() {
        for(var state:Stage.values())for(var id:Arrays.asList(GUARD,null)) {
            var cue=new CombatCue(true,true,true,id,60,state,Stage.WARNING,true,true);
            verify(cue,BREAK|STRIKE);
        }
        verify(EMPTY,0);
    }
    private static CombatCue pair(boolean linked,List<Double> resistances) {
        return from(new MechanicView.Snapshot(List.of("symbiosis","adaptation"),false,null,false,
                List.of(),List.of(),false,false,0,0,false,false,false,0,false,false,null,0,1,
                true,GUARD,linked,true,resistances,0.35),false,false,false);
    }
    @Test void orderMatchesTheSavedSchoolsAndOnlyTwoActualResistancesAreShown() {
        assertEquals(School.MELEE.ordinal(),MechanicDamage.MELEE);
        assertEquals(School.PROJECTILE.ordinal(),MechanicDamage.PROJECTILE);
        assertEquals(School.EXPLOSION.ordinal(),MechanicDamage.EXPLOSION);
        assertEquals(School.FIRE.ordinal(),MechanicDamage.FIRE);
        assertEquals(School.MAGIC.ordinal(),MechanicDamage.MAGIC);
        assertEquals(School.OTHER.ordinal(),MechanicDamage.OTHER);
        assertEquals(List.of(new Resistance(School.FIRE,35),new Resistance(School.PROJECTILE,12)),
                strongest(List.of(.10,.124,.01,.35,.123,.124)));
        assertEquals(List.of(new Resistance(School.OTHER,1)),
                strongest(List.of(0.,0.,Double.NaN,-.1,0.,.001,1.)));
        assertTrue(strongest(List.of()).isEmpty());
    }
    @Test void sharedAndUnlinkedAndUnchargedPacketsRoundTrip() {
        var active=pair(true,List.of(.20,.13,.03));
        var separated=pair(false,List.of());
        assertEquals(GUARD,active.activePartner());
        assertTrue(separated.symbiont() && separated.adapting());
        assertNull(separated.activePartner());
        assertTrue(separated.highest().isEmpty());
        assertTrue(shouldSend(active,separated,0));
        assertFalse(shouldSend(active,pair(true,List.of(.199,.129,.04)),0));
        verify(active,SHARE|ADAPT,46);
        verify(separated,0,25);
        verify(pair(true,List.of()),0,41);
    }
    @Test void malformedPercentAndOversizeListAreRejected() {
        assertThrows(IllegalArgumentException.class,()->new Resistance(School.FIRE,100));
        var out=new FriendlyByteBuf(Unpooled.buffer());
        try {
            new CombatCueChannel.Update(2,GUARD,pair(false,List.of()),0).encode(out);
            out.setByte(out.writerIndex()-1,3);
            assertThrows(IllegalArgumentException.class,()->CombatCueChannel.Update.decode(out));
        } finally { out.release(); }
    }
    private static void verify(CombatCue cue,int pulse) { verify(cue,pulse,42); }
    private static void verify(CombatCue cue,int pulse,int max) {
        var update=new CombatCueChannel.Update(15000,UUID.randomUUID(),cue,pulse);
        var out=new FriendlyByteBuf(Unpooled.buffer());
        try {
            update.encode(out);
            assertTrue(out.readableBytes()<=max);
            assertEquals(update,CombatCueChannel.Update.decode(out));
            assertEquals(0,out.readableBytes());
        } finally { out.release(); }
    }
}
