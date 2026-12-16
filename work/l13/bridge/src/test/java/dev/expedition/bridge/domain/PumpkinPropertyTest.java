package dev.expedition.bridge.domain;

import dev.expedition.bridge.diagnostics.StateAuditSnapshot;
import dev.expedition.bridge.domain.PumpkinChain.Role;
import dev.expedition.bridge.domain.PumpkinChainTest.World;
import dev.expedition.bridge.domain.PumpkinTrigger.Branch;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static dev.expedition.bridge.domain.PocketMovement.Signal.*;
import static dev.expedition.bridge.domain.PumpkinIsolation.*;
import static org.junit.jupiter.api.Assertions.*;

class PumpkinPropertyTest {
    private static UUID enter(PortalRecord p) {
        UUID id=UUID.randomUUID();
        p.entered(id);
        p.bindReturnAnchor(id,p.entrance());
        return id;
    }

    @Test void ordinaryWorldAndOtherPocketsDoNotAcquireBlanketProtection() {
        var other=new PortalRecord(UUID.randomUUID(),PortalKind.EXPLORATION,5,
                new PortalRecord.Site("minecraft:overworld",1,64,2),99);
        assertFalse(protectProperty(false,null,null));
        assertFalse(protectProperty(false,other,other));
        assertFalse(protectProperty(false,other,null));
        assertFalse(protectProperty(false,null,other));
    }

    @Test void eitherSideOfTheBoundaryIsEnoughEvenWithoutTags() {
        for(var branch:Branch.values()) {
            var p=new World(branch).p;
            assertTrue(protectProperty(false,p,null));
            assertTrue(protectProperty(false,null,p));
            assertTrue(protectProperty(false,p,p));
        }
        assertTrue(protectProperty(true,null,null));
    }

    @Test void retiringTheParentDoesNotAuthorizeItsTrailingSoilWrite() {
        for(var branch:Branch.values()) {
            var w=new World(branch);
            UUID root=w.root();
            assertTrue(w.split(1));
            assertTrue(w.next());
            w.restart();
            assertFalse(activeBoss(w.p,root,w.type()));
            assertTrue(protectProperty(w.p.pumpkin().reserved(root),null,null));
            assertTrue(protectProperty(false,null,w.p));
        }
    }

    @Test void discardedBombStillHasAReservedIdentity() {
        var a=new PumpkinIsolationTest.Arena();
        var bomb=a.add(PumpkinMinions.Kind.BOMB);
        assertTrue(a.chain().minions().finish(bomb.entity(),a.root(),bomb.kind().type,false));
        a.restart();
        assertTrue(protectProperty(a.p.pumpkin().reserved(bomb.entity()),null,null));
        assertFalse(activeBoss(a.p,bomb.entity(),bomb.kind().type));
    }

    @Test void curseNeedsTheSameInstanceEvenWithMatchingCoordinatesAndTier() {
        var a=new World(Branch.LORD);
        var b=new World(Branch.LORD);
        UUID player=enter(b.p);
        assertFalse(canCurse(a.p,a.root(),a.type(),b.p,player));
        assertFalse(canCurse(a.p,a.root(),a.type(),a.p,player));
        assertFalse(canCurse(null,a.root(),a.type(),null,player));
        assertTrue(canCurse(b.p,b.root(),b.type(),b.p,player));
        assertFalse(canCurse(b.p,b.root(),a.type()+"_fake",b.p,player));
        assertFalse(canCurse(b.p,a.root(),b.type(),b.p,player));
    }

    @Test void curseRequiresActivePlayerWithReturnAnchor() {
        var w=new World(Branch.LORD);
        var p=w.p;
        UUID player=UUID.randomUUID();
        p.entered(player);
        assertFalse(canCurse(p,w.root(),w.type(),p,player));
        p.bindReturnAnchor(player,p.entrance());
        assertTrue(canCurse(p,w.root(),w.type(),p,player));
        p.livingVisit(player,true);
        assertFalse(canCurse(p,w.root(),w.type(),p,player));
        p.livingVisit(player,false);
        p.visits().disconnected(player);
        assertFalse(canCurse(p,w.root(),w.type(),p,player));
        assertEquals(p.entrance(),p.returnAnchor(player));
    }

    @Test void curseTracksOnlyTheLivingLordFormsAcrossBothSplits() {
        for(var branch:Branch.values()) {
            var w=new World(branch);
            var player=enter(w.p);
            boolean lord=branch==Branch.LORD;
            assertEquals(lord,canCurse(w.p,w.root(),w.type(),w.p,player));
            assertTrue(w.split(1));
            assertFalse(canCurse(w.p,w.root(),w.type(),w.p,player));
            assertTrue(w.next());
            for(var e:w.chain().entries())assertEquals(lord && e.role()!=Role.RIDER,
                    canCurse(w.p,e.entity(),w.chain().type(e.role()),w.p,player));
        }
    }

    @Test void propertyAttemptsAreWindowCountersNotStateOrLoot() {
        var w=new World(Branch.LORD);
        var signals=List.of(PUMPKIN_BOAT_KEPT,PUMPKIN_CURSE_DENIED,PUMPKIN_CURSE_APPLIED,
                PUMPKIN_CURSE_REJECTED,PUMPKIN_SOIL_BLOCKED,PUMPKIN_DECAY_STOPPED);
        for(var signal:signals)w.p.movement().record(signal);
        var counts=StateAuditSnapshot.capture(List.of(w.p),List.of()).getAsJsonArray("portals")
                .get(0).getAsJsonObject().getAsJsonObject("specialMobWindow");
        for(var signal:signals)assertEquals(1,counts.get(signal.name()).getAsInt());
        w.restart();
        assertTrue(w.p.movement().snapshot().isEmpty());
        assertTrue(w.p.defeatedBosses().isEmpty());
    }
}
