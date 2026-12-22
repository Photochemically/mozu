package dev.expedition.bridge.domain;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.domain.TravelRoute.*;

class TransitGuardTest {
    private final UUID a=UUID.randomUUID(),b=UUID.randomUUID(),player=UUID.randomUUID();
    private final PortalRecord.Site door=new PortalRecord.Site("minecraft:overworld",-5,61,18);
    private final PortalRecord.Site exit=new PortalRecord.Site("dimdoors:dungeon_pockets",37,6,90);
    private final TravelLedger ledger=new TravelLedger();

    @Test void landingBlocksEvenAnOlderPendingRouteUntilOneTickAndClear(){
        var draws=new AtomicInteger();
        var pending=ledger.begin(player,a,EXPLORATION_ENTER,door,door,draws::getAndIncrement);
        var landed=ledger.begin(player,b,GOLD_EXIT,exit,door,draws::getAndIncrement);
        landed.bindLanding(door);landed.landed(12);
        assertSame(landed,ledger.begin(player,b,GOLD_EXIT,exit,door,draws::getAndIncrement));
        assertThrows(TravelLedger.ArrivalNotClearedException.class,
                ()->ledger.begin(player,a,EXPLORATION_ENTER,door,door,draws::getAndIncrement));
        assertFalse(ledger.releaseIfClear(player,true,12));
        assertFalse(ledger.releaseIfClear(player,false,13));
        assertTrue(ledger.releaseIfClear(player,true,13));
        assertNull(ledger.owned(player,landed.id()));
        assertSame(pending,ledger.begin(player,a,EXPLORATION_ENTER,door,door,draws::getAndIncrement));
        assertEquals(TravelOperation.Outcome.LIMBO,pending.outcome());
        assertEquals(1,draws.get());
    }

    @Test void switchingExitsDoesNotRerollOrStealAnotherPlayersRoute(){
        UUID other=UUID.randomUUID();
        var first=ledger.begin(player,a,UNSTABLE_EXIT,exit,door,()->299);
        var second=ledger.begin(other,a,UNSTABLE_EXIT,exit,door,()->300);
        assertNull(ledger.owned(other,first.id()));
        var alternate=new PortalRecord.Site(exit.dimension(),1,2,3);
        assertSame(first,ledger.begin(player,a,UNSTABLE_EXIT,alternate,door,()->fail("reroll")));
        assertEquals(TravelOperation.Outcome.DESTINATION,second.outcome());
        first.bindLanding(new PortalRecord.Site("dimdoors:limbo",0,12,0));first.landed(0);
        assertNull(ledger.pending(player,a,UNSTABLE_EXIT));
        assertThrows(TravelLedger.ArrivalNotClearedException.class,
                ()->ledger.begin(player,a,UNSTABLE_EXIT,alternate,door,()->0));
        assertSame(second,ledger.pending(other,a,UNSTABLE_EXIT));
        assertFalse(ledger.hasLanded(other));
    }

    @Test void duplicateIdsOrAlternateExitsCannotPoisonTheIndex(){
        var op=ledger.begin(player,a,EXPLORATION_EXIT,exit,door,()->200);
        assertThrows(IllegalArgumentException.class,()->ledger.restore(new TravelOperation(
                op.id(),b,a,op.route(),exit,door,op.outcome(),op.state(),null,0)));
        assertThrows(IllegalArgumentException.class,()->ledger.restore(new TravelOperation(
                UUID.randomUUID(),player,a,op.route(),new PortalRecord.Site(exit.dimension(),1,1,1),door,
                op.outcome(),op.state(),null,0)));
        assertSame(op,ledger.pending(player,a,op.route()));
        assertNull(ledger.pending(b,a,op.route()));
        assertEquals(List.of(op),ledger.operations());
    }

    @Test void repeatedEntranceCallbacksCoalesceOnlySuccessfulUnchangedWrites() throws IOException {
        var p=new PortalRecord(a,PortalKind.EXPLORATION,3,door,9);
        var op=ledger.begin(player,a,EXPLORATION_ENTER,door,door,()->700);
        var writes=new AtomicInteger();
        for(int tick=0;tick<600;tick++)op.checkpointEntry(p,writes::incrementAndGet);
        assertEquals(1,writes.get());
        p.visits().disconnected(player);
        assertThrows(IOException.class,()->op.checkpointEntry(p,()->{throw new IOException("full");}));
        op.checkpointEntry(p,writes::incrementAndGet);
        assertEquals(2,writes.get());
        p.bindReturnAnchor(player,exit);
        op.checkpointEntry(p,writes::incrementAndGet);
        assertEquals(3,writes.get());
        assertEquals(door,p.returnAnchor(player));
        assertEquals(VisitLedger.Presence.ENTERING,p.visits().presence(player));
        assertThrows(IllegalStateException.class,()->op.checkpointEntry(
                new PortalRecord(b,PortalKind.GOLD,0,door,10),writes::incrementAndGet));
    }

    @Test void participantCounterMatchesActualHistoryAcrossDisconnectDeathAndReentry(){
        var visits=new VisitLedger(Map.of(),true);
        assertFalse(visits.allSafelyExited());
        var random=new Random(994);
        for(int i=0;i<10000;i++){
            var id=new UUID(3,random.nextInt(50));
            switch(random.nextInt(5)){
                case 0 -> visits.entryIntent(id);
                case 1 -> visits.entered(id);
                case 2 -> visits.disconnected(id);
                case 3 -> visits.died(id);
                case 4 -> {if(visits.hasParticipant(id))visits.confirmedSafeExit(id);}
            }
            if(i%100==0)visits=new VisitLedger(visits.snapshot(),visits.enteredBefore());
            var actual=visits.snapshot();
            boolean active=actual.values().stream().anyMatch(state->state!=VisitLedger.Presence.EXITED);
            assertEquals(active,visits.hasOutstanding());
            assertEquals(!active&&!actual.isEmpty(),visits.allSafelyExited());
        }
    }

    @Test void overflowingTickCannotLeaveAnAlreadyReleasedOperation(){
        var op=ledger.begin(player,a,GOLD_ENTER,door,door,()->fail());
        op.bindLanding(exit);
        assertThrows(ArithmeticException.class,()->op.landed(Long.MAX_VALUE));
        assertSame(op,ledger.pending(player,a,GOLD_ENTER));
        assertFalse(ledger.hasLanded(player));
    }

    @Test void releaseOfManyPlayersDoesNotLoseOtherPeoplesFailedGates(){
        for(int i=1;i<=5000;i++){
            UUID id=new UUID(4,i);
            ledger.begin(id,a,EXPLORATION_ENTER,door,door,()->500);
            var op=ledger.begin(id,b,GOLD_EXIT,exit,door,()->fail());
            op.bindLanding(door);op.landed(i);
        }
        var restored=new TravelLedger();
        ledger.operations().forEach(restored::restore);
        for(int i=1;i<=5000;i++){
            UUID id=new UUID(4,i);
            assertTrue(restored.releaseIfClear(id,true,i+1));
            assertFalse(restored.hasLanded(id));
            assertSame(ledger.pending(id,a,EXPLORATION_ENTER),restored.pending(id,a,EXPLORATION_ENTER));
        }
        assertEquals(5000,restored.operations().size());
    }
}
