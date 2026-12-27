package dev.expedition.bridge.domain;

import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class PartyTransitTest {
    private final UUID a=UUID.randomUUID(), b=UUID.randomUUID();
    private final PortalRecord.Site home=new PortalRecord.Site("minecraft:overworld",22,65,19);
    private final PortalRecord.Site other=new PortalRecord.Site("minecraft:the_end",1530,64,55);
    private final PortalRecord.Site door=new PortalRecord.Site("dimdoors:dungeon_pockets",24,16,40);
    private final PortalRecord.Site exit=new PortalRecord.Site(door.dimension(),39,16,39);
    private final PortalRecord p=new PortalRecord(UUID.randomUUID(),PortalKind.EXPLORATION,4,home,23);
    private final TravelLedger ledger=new TravelLedger();
    PartyTransitTest(){
        p.reserve("test:castle",new PortalRecord.Destination(door.dimension(),22,
                new BlockBounds(20,0,20,48,128,48),door));
        p.generationStarted();p.registerExit(door);p.registerExit(exit);p.generationComplete();
        p.bindReturnAnchor(a,home);p.bindReturnAnchor(b,other);
    }
    private TravelOperation go(UUID player) {
        return ledger.begin(player,p.id(),TravelRoute.EXPLORATION_EXIT,door,p.returnAnchor(player),()->9999);
    }
    @Test void synchronousCallbacksCannotRollAgainOrUnlockSomebodyElse(){
        var one=go(a);var two=go(b);
        assertFalse(ledger.acquire(b,one));
        assertTrue(ledger.acquire(a,one));
        try {
            assertFalse(ledger.acquire(a,one));
            assertThrows(TravelLedger.ArrivalNotClearedException.class,()->ledger.begin(a,UUID.randomUUID(),
                    TravelRoute.UNSTABLE_ENTER,home,home,()->fail("nested draw")));
            assertTrue(ledger.acquire(b,two));
            ledger.release(two);
            assertTrue(ledger.moving(a));
        }finally {ledger.release(one);}
        assertSame(one,go(a));assertTrue(ledger.acquire(a,one));
        one.bindLanding(home);one.landed(9);ledger.release(one);
        assertFalse(ledger.acquire(a,one));assertTrue(ledger.acquire(b,two));
    }
    @Test void alternateExitKeepsOwnAnchorAndNeverSubstitutesATeammates() {
        var op=go(b);op.bindLanding(other);
        assertTrue(op.canConfirm(p));
        assertSame(op,ledger.begin(b,p.id(),op.route(),exit,other,()->fail("reroll")));
        p.bindReturnAnchor(b,home);
        assertFalse(op.canConfirm(p));assertFalse(op.belongsTo(p));
        assertTrue(go(a).belongsTo(p));
    }
    @Test void stalePocketAndWrongOriginCannotCommit() throws Exception {
        var op=ledger.begin(a,p.id(),TravelRoute.EXPLORATION_ENTER,home,home,()->9999);
        op.checkpointEntry(p,()->{});
        op.bindLanding(new PortalRecord.Site(door.dimension(),49,16,40));
        assertFalse(op.canConfirm(p));
        op.bindLanding(door);assertTrue(op.canConfirm(p));
        var bad=ledger.begin(b,p.id(),TravelRoute.EXPLORATION_ENTER,other,home,()->9999);
        assertThrows(IllegalStateException.class,()->bad.checkpointEntry(p,()->fail("checkpoint")));
        assertEquals(other,p.returnAnchor(b));
        var wrong=ledger.begin(b,p.id(),TravelRoute.EXPLORATION_EXIT,
                new PortalRecord.Site(door.dimension(),22,16,40),other,()->9999);
        assertFalse(wrong.belongsTo(p));
    }
    @Test void genuineDiversionBeforeFirstBuildStillWorks() throws Exception {
        var unbuilt=new PortalRecord(UUID.randomUUID(),PortalKind.EXPLORATION,2,home,99);
        var op=ledger.begin(a,unbuilt.id(),TravelRoute.EXPLORATION_ENTER,home,home,()->0);
        op.checkpointEntry(unbuilt,()->{});
        op.bindLanding(new PortalRecord.Site("dimdoors:limbo",10,90,10));
        assertTrue(op.canConfirm(unbuilt));
        assertFalse(op.canConfirm(p));
    }
}
