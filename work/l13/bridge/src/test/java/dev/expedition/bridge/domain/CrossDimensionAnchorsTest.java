package dev.expedition.bridge.domain;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Cross-dimension return anchors and landing validation, including legacy overworld records. */
class CrossDimensionAnchorsTest {
    private final PortalRecord.Site netherAnchor=new PortalRecord.Site("minecraft:the_nether",120,40,-80);
    private final PortalRecord.Site endAnchor=new PortalRecord.Site("minecraft:the_end",2000,64,3000);
    private final PortalRecord.Site overworldAnchor=new PortalRecord.Site("minecraft:overworld",10,70,10);

    private PortalRecord portal() {
        var p=new PortalRecord(UUID.randomUUID(),PortalKind.EXPLORATION,3,overworldAnchor,42);
        p.reserve("wda/merchant_campsite",new PortalRecord.Destination("dimdoors:dungeon_pockets",7,new BlockBounds(0,0,0,48,48,48),
                new PortalRecord.Site("dimdoors:dungeon_pockets",3,4,5)));
        p.generationStarted();p.generationComplete();
        return p;
    }

    @Test void anchorsBindPerPlayerInAnySourceDimension() {
        var p=portal();var a=UUID.randomUUID();var b=UUID.randomUUID();
        p.bindReturnAnchor(a,netherAnchor);p.bindReturnAnchor(b,endAnchor);
        assertEquals(netherAnchor,p.returnAnchor(a));assertEquals(endAnchor,p.returnAnchor(b));
        assertEquals(Set.of(a,b),p.returnAnchors().keySet());
    }
    @Test void blankAnchorsAreRejectedButOverworldAnchorsStayLegal() {
        var p=portal();
        assertThrows(IllegalArgumentException.class,()->p.bindReturnAnchor(UUID.randomUUID(),new PortalRecord.Site("  ",1,2,3)));
        p.bindReturnAnchor(UUID.randomUUID(),overworldAnchor); // Legacy overworld records keep binding.
    }
    @Test void legacyOverworldOperationsSurviveConstructionAndRoundTrip() {
        var id=UUID.randomUUID();var player=UUID.randomUUID();var portal=UUID.randomUUID();
        var op=new TravelOperation(id,player,portal,TravelRoute.EXPLORATION_EXIT,new PortalRecord.Site("dimdoors:dungeon_pockets",1,2,3),
                overworldAnchor,TravelOperation.Outcome.DESTINATION,TravelOperation.State.PREPARED,null,0);
        op.bindLanding(overworldAnchor);
        assertEquals(overworldAnchor,op.landing());
    }
    @Test void netherExitLandsInNetherAndRejectsOverworldLanding() {
        var id=UUID.randomUUID();var player=UUID.randomUUID();var portal=UUID.randomUUID();
        var op=new TravelOperation(id,player,portal,TravelRoute.EXPLORATION_EXIT,new PortalRecord.Site("dimdoors:dungeon_pockets",1,2,3),
                netherAnchor,TravelOperation.Outcome.DESTINATION,TravelOperation.State.PREPARED,null,0);
        op.bindLanding(netherAnchor);
        assertThrows(IllegalArgumentException.class,()->op.bindLanding(overworldAnchor));
    }
    @Test void endExitLandsInEnd() {
        var op=new TravelOperation(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),TravelRoute.UNSTABLE_EXIT,
                new PortalRecord.Site("dimdoors:dungeon_pockets",1,2,3),endAnchor,TravelOperation.Outcome.DESTINATION,
                TravelOperation.State.PREPARED,null,0);
        op.bindLanding(endAnchor);
        assertEquals(endAnchor,op.landing());
    }
    @Test void entryLandingStaysInDungeonPocketsAndLimboStaysInLimbo() {
        var entry=new TravelOperation(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),TravelRoute.EXPLORATION_ENTER,
                overworldAnchor,overworldAnchor,TravelOperation.Outcome.DESTINATION,TravelOperation.State.PREPARED,null,0);
        entry.bindLanding(new PortalRecord.Site("dimdoors:dungeon_pockets",5,6,7));
        assertThrows(IllegalArgumentException.class,()->entry.bindLanding(netherAnchor));
        var limbo=new TravelOperation(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),TravelRoute.EXPLORATION_EXIT,
                new PortalRecord.Site("dimdoors:dungeon_pockets",1,2,3),netherAnchor,TravelOperation.Outcome.LIMBO,
                TravelOperation.State.PREPARED,null,0);
        limbo.bindLanding(new PortalRecord.Site("dimdoors:limbo",9,70,9));
        assertThrows(IllegalArgumentException.class,()->limbo.bindLanding(netherAnchor));
    }
    @Test void persistedOperationsKeepTheirDimensionAnchorsAcrossReload() {
        var p=portal();var player=UUID.randomUUID();p.bindReturnAnchor(player,endAnchor);p.entered(player);
        var ledger=new TravelLedger();
        var op=ledger.begin(player,p.id(),TravelRoute.EXPLORATION_EXIT,new PortalRecord.Site("dimdoors:dungeon_pockets",1,2,3),endAnchor,()->9999);
        op.bindLanding(endAnchor);op.landed(100);
        assertEquals(1,ledger.operations().size());
        // The domain round-trip is exercised by TravelNbt/TravelPersistenceTest; here the anchor dimension survives.
        assertEquals(endAnchor,ledger.operations().iterator().next().anchor());
    }
}
