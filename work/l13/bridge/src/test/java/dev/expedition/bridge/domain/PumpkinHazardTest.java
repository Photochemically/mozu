package dev.expedition.bridge.domain;

import dev.expedition.bridge.diagnostics.StateAuditSnapshot;
import dev.expedition.bridge.domain.PumpkinChainTest.World;
import dev.expedition.bridge.domain.PumpkinHazard.Origin;
import dev.expedition.bridge.domain.PumpkinIsolationTest.Arena;
import dev.expedition.bridge.domain.PumpkinTrigger.Branch;
import java.util.List;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static dev.expedition.bridge.domain.PumpkinChain.Role.*;
import static dev.expedition.bridge.domain.PumpkinHazard.*;
import static dev.expedition.bridge.domain.PumpkinMinions.Kind.*;
import static dev.expedition.bridge.domain.PocketMovement.Signal.*;
import static org.junit.jupiter.api.Assertions.*;

class PumpkinHazardTest {
    @Test void boltsRequireBothChildrenAndTheRetiredRootOfTheRightBranch() {
        for(var branch:Branch.values()) {
            var w=new World(branch);
            assertFalse(transition(w.p,w.root(),w.type()));
            assertTrue(w.split(1));
            assertTrue(transition(w.p,w.root(),w.type()));
            assertFalse(transition(w.p,w.chain().get(RIDER).entity(),w.type()));
            assertFalse(transition(w.p,w.root(),w.chain().type(RIDER)));
            assertFalse(actor(w.p,w.root(),w.type()));
        }
    }

    @Test void pendingOrRefusedChildDoesNotAuthorizeLightning() {
        for(var role:List.of(MOUNT,RIDER))for(var status:List.of(PumpkinChain.Status.PENDING,PumpkinChain.Status.REFUSED)) {
            var w=new World(Branch.LORD);
            w.results.put(role,status);
            assertFalse(w.split(1));
            w.restart();
            assertFalse(transition(w.p,w.root(),w.type()));
        }
    }

    @Test void onlyMountedAndHeadlessLordsCanArmBombs() {
        for(var branch:Branch.values()) {
            var w=new World(branch);
            assertEquals(branch==Branch.LORD,caster(w.p,w.root(),w.type()));
            assertTrue(w.split(1));
            assertFalse(caster(w.p,w.root(),w.type()));
            assertTrue(w.next());
            for(var e:w.chain().entries())
                assertEquals(branch==Branch.LORD && e.role()==BODY,caster(w.p,e.entity(),w.chain().type(e.role())));
        }
    }

    @Test void originSurvivesBothSplitsAndWorldReloadWithoutNeedingTheOriginalCaster() {
        var w=new World(Branch.LORD);
        var carrier=UUID.randomUUID();
        var tag=Origin.of(w.p,carrier).save();
        assertTrue(w.split(1));
        assertTrue(w.next());
        w.restart();
        assertTrue(Origin.read(tag.copy()).matches(w.p,carrier));
        assertFalse(caster(w.p,w.root(),w.type()));
    }

    @Test void sharedLayoutOrCopiedCarrierTagCannotRebindAnExplosion() {
        var a=new World(Branch.LORD);
        var b=new World(Branch.LORD);
        var id=UUID.randomUUID();
        var mark=Origin.of(a.p,id);
        assertFalse(mark.matches(null,id));
        assertFalse(mark.matches(b.p,id));
        assertFalse(mark.matches(a.p,UUID.randomUUID()));
        assertFalse(new Origin(b.p.id(),mark.pocket(),mark.root(),id).matches(a.p,id));
        assertFalse(new Origin(a.p.id(),mark.pocket()+1,mark.root(),id).matches(a.p,id));
        assertFalse(new Origin(a.p.id(),mark.pocket(),b.root(),id).matches(a.p,id));
    }

    @Test void incompleteOrMistypedEvidenceFailsClosed() {
        var w=new World(Branch.LORD);
        var tag=Origin.of(w.p,UUID.randomUUID()).save();
        for(var key:List.of("Portal","Pocket","Root","Carrier")) {
            var bad=tag.copy();
            bad.remove(key);
            assertNull(Origin.read(bad));
            bad.putString(key,"0");
            assertNull(Origin.read(bad));
        }
        assertNull(Origin.read(new CompoundTag()));
        assertFalse(live(null));
        assertFalse(live(new PumpkinTriggerTest.World().portal));
    }

    @Test void otherPlayersAndPlayersOnLivingPocketDetoursAreNeverTargets() {
        var w=new World(Branch.LORD);
        UUID id=UUID.randomUUID();
        w.p.entered(id);
        assertFalse(visitor(w.p,id));
        w.p.bindReturnAnchor(id,w.p.entrance());
        assertTrue(visitor(w.p,id));
        assertFalse(visitor(w.p,UUID.randomUUID()));
        w.p.livingVisit(id,true);
        assertFalse(visitor(w.p,id));
        w.p.livingVisit(id,false);
        w.p.visits().disconnected(id);
        assertFalse(visitor(w.p,id));
    }

    @Test void discardedNativeBombKeepsSourceButNotTargetEligibility() {
        var a=new Arena();
        var b=a.add(BOMB);
        assertTrue(actor(a.p,b.entity(),BOMB.type));
        assertFalse(actor(a.p,b.entity(),MRS.type));
        assertTrue(a.chain().minions().finish(b.entity(),a.root(),BOMB.type,false));
        assertTrue(discardedBomb(a.p,b.entity(),BOMB.type));
        assertFalse(actor(a.p,b.entity(),BOMB.type));
        assertFalse(discardedBomb(a.p,b.entity(),MRS.type));
        assertFalse(discardedBomb(new Arena().p,b.entity(),BOMB.type));
    }

    @Test void pendingKilledOrWrongKindCannotExplodeAsABomb() {
        var a=new Arena();
        var bad=a.add(BOMB,PumpkinMinions.Result.UNCERTAIN);
        assertFalse(discardedBomb(a.p,bad.entity(),BOMB.type));
        assertFalse(actor(a.p,bad.entity(),BOMB.type));
        var b=new Arena();
        var killed=b.add(BOMB);
        assertTrue(b.chain().minions().finish(killed.entity(),b.root(),BOMB.type,true));
        assertFalse(discardedBomb(b.p,killed.entity(),BOMB.type));
        var m=b.add(MRS);
        assertFalse(discardedBomb(b.p,m.entity(),MRS.type));
        assertTrue(actor(b.p,m.entity(),MRS.type));
    }

    @Test void completedOrDifferentEncounterCannotDetonateAnOldFuse() {
        var w=new World(Branch.LORD);
        var carrier=UUID.randomUUID();
        var origin=Origin.of(w.p,carrier);
        assertTrue(origin.matches(w.p,carrier));
        w.p.recordBossDefeat("pumpkin_test");
        assertFalse(origin.matches(w.p,carrier));
        assertFalse(caster(w.p,w.root(),w.type()));
        assertFalse(actor(w.p,w.root(),w.type()));
    }

    @Test void radiusChecksCoverTheOriginalFourPowersOnly() {
        for(int power=3;power<=6;power++)assertEquals(2*power+2,chunkMargin(power));
        for(float invalid:new float[]{-1,0,2.5f,3.5f,7,Float.NaN,Float.POSITIVE_INFINITY})
            assertEquals(0,chunkMargin(invalid));
    }

    @Test void hazardCountersDoNotPersistOrGrantBossCredit() {
        var w=new World(Branch.SIR);
        var signals=List.of(PUMPKIN_BOLT_JOINED,PUMPKIN_BOLT_DENIED,PUMPKIN_STRIKE_ALLOWED,
                PUMPKIN_STRIKE_DENIED,PUMPKIN_ATTACK_DENIED,PUMPKIN_FUSE_ARMED,PUMPKIN_FUSE_DENIED,
                PUMPKIN_BLAST_ATTEMPT,PUMPKIN_BLAST_DENIED,PUMPKIN_BLAST_FILTERED,PUMPKIN_FLAME_DENIED);
        for(var signal:signals)w.p.movement().record(signal);
        var counts=StateAuditSnapshot.capture(List.of(w.p),List.of()).getAsJsonArray("portals")
                .get(0).getAsJsonObject().getAsJsonObject("specialMobWindow");
        for(var signal:signals)assertEquals(1,counts.get(signal.name()).getAsInt());
        w.restart();
        assertTrue(w.p.movement().snapshot().isEmpty());
        assertTrue(w.p.defeatedBosses().isEmpty());
    }
}
