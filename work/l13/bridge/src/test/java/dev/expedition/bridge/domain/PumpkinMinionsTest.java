package dev.expedition.bridge.domain;

import dev.expedition.bridge.diagnostics.StateAuditSnapshot;
import dev.expedition.bridge.domain.PumpkinChain.Role;
import dev.expedition.bridge.domain.PumpkinMinions.*;
import dev.expedition.bridge.domain.PumpkinTrigger.Branch;
import dev.expedition.bridge.storage.PortalNbt;
import java.util.*;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static dev.expedition.bridge.domain.PumpkinMinions.Kind.*;
import static dev.expedition.bridge.domain.PumpkinMinions.Result.*;
import static dev.expedition.bridge.domain.PumpkinTrigger.Branch.*;
import static org.junit.jupiter.api.Assertions.*;

class PumpkinMinionsTest {
    private static class Arena extends PumpkinChainTest.World {
        Result outcome=JOINED;
        Entry last;
        CompoundTag intent;
        boolean save=true;
        Arena(Branch b){super(b);}
        PumpkinMinions ledger(){return chain().minions();}
        Result hit(Kind kind){return attempt(root(),type(),kind,false);}
        Result death(Entry parent){return attempt(parent.entity(),parent.kind().type,DUNCE,true);}
        Result attempt(UUID parent,String type,Kind kind,boolean dying) {
            return ledger().admit(parent,type,kind,dying,new Admission() {
                public boolean checkpoint(){intent=PortalNbt.write(p);return save;}
                public Result insert(Entry e) {
                    last=e;
                    var saved=PortalNbt.read(intent).pumpkin().chain().minions().get(e.entity());
                    assertEquals(e,saved);
                    assertEquals(State.PENDING,saved.state());
                    return outcome;
                }
            });
        }
        boolean kill(Entry e){return ledger().finish(e.entity(),e.parent(),e.kind().type,true);}
        Result phase(Role role,Kind kind){return attempt(chain().get(role).entity(),chain().type(role),kind,false);}
    }

    @Test void exactParentAndBranchOnly() {
        var a=new Arena(SIR);
        assertNull(Kind.find("born_in_chaos_v1:mr_pumpkin_controlled"));
        assertEquals(MR,Kind.find("born_in_chaos_v1:mr_pumpkin"));
        assertEquals(BLOCKED,a.attempt(UUID.randomUUID(),a.type(),MR,false));
        assertEquals(BLOCKED,a.attempt(a.root(),LORD.root,MR,false));
        for(var k:Kind.values())assertEquals(k==MR?JOINED:BLOCKED,a.hit(k));
        var b=new Arena(LORD);
        for(var k:Kind.values())assertEquals(k==MR?BLOCKED:JOINED,b.hit(k));
        assertEquals(5,b.ledger().confirmed());
        assertFalse(a.ledger().matches(b.last.entity(),b.root(),b.last.kind().type));
    }
    @Test void phaseChangesDoNotRefreshSlotsOrChargeTheStagePairs() {
        var a=new Arena(LORD);
        assertEquals(JOINED,a.hit(MRS));
        assertTrue(a.split(1));
        assertEquals(BLOCKED,a.hit(BOMB));
        assertEquals(BLOCKED,a.phase(Role.MOUNT,BOMB));
        assertEquals(JOINED,a.phase(Role.RIDER,BRUISER));
        assertTrue(a.next());
        a.restart();
        assertEquals(BLOCKED,a.phase(Role.RIDER,MRS));
        assertEquals(BLOCKED,a.phase(Role.BODY,DUNCE));
        assertEquals(BLOCKED,a.phase(Role.HEAD,SENOR));
        assertEquals(JOINED,a.phase(Role.HEAD,BOMB));
        a.restart();
        assertEquals(3,a.ledger().occupied());
        assertEquals(4,a.chain().entries().size());
    }
    @Test void sirRiderCanSummonButSirHeadCannot() {
        var a=new Arena(SIR);
        assertTrue(a.split(1));
        assertEquals(JOINED,a.phase(Role.RIDER,MR));
        assertTrue(a.next());
        assertEquals(BLOCKED,a.phase(Role.HEAD,MR));
        a.restart();
        assertEquals(1,a.ledger().confirmed());
    }
    @Test void exactLiveAndLifetimeLimitsSurviveUnloadsAndRestarts() {
        for(var branch:Branch.values()) {
            var a=new Arena(branch);
            var k=branch==SIR?MR:SENOR;
            int live=branch==SIR?4:8;
            for(int wave=0;wave<3;wave++) {
                var ids=new ArrayList<Entry>();
                for(int i=0;i<live;i++){assertEquals(JOINED,a.hit(k));ids.add(a.last);}
                a.restart();
                assertEquals(BLOCKED,a.hit(k));
                for(var e:ids) {assertTrue(a.kill(e));assertFalse(a.kill(e));}
                assertEquals(0,a.ledger().occupied());
            }
            a.restart();
            assertEquals(BLOCKED,a.hit(k));
            assertEquals(live*3,a.ledger().confirmed());
        }
    }
    @Test void killedBruiserHasOneDeathOpportunityEvenAfterReloadAndPhaseChange() {
        var a=new Arena(LORD);
        assertEquals(JOINED,a.hit(BRUISER));
        var b=a.last;
        assertEquals(BLOCKED,a.death(b));
        assertTrue(a.split(2));
        assertTrue(a.kill(b));
        a.restart();
        assertEquals(BLOCKED,a.attempt(b.entity(),BRUISER.type,MR,true));
        assertEquals(BLOCKED,a.attempt(b.entity(),BRUISER.type,DUNCE,false));
        assertEquals(JOINED,a.death(b));
        assertEquals(b.entity(),a.last.parent());
        a.restart();
        assertEquals(BLOCKED,a.death(b));
        assertEquals(State.SPENT,a.ledger().get(b.entity()).state());
        assertTrue(a.kill(a.last));
        assertEquals(BLOCKED,a.death(a.last));
        assertEquals(2,a.ledger().confirmed());
    }
    @Test void discardNeverAuthorizesDeathAndForeignTagsCannotFreeSlots() {
        var a=new Arena(LORD);
        a.hit(BRUISER);
        var b=a.last;
        assertFalse(a.ledger().finish(b.entity(),UUID.randomUUID(),BRUISER.type,true));
        assertFalse(a.ledger().finish(b.entity(),b.parent(),MR.type,true));
        assertTrue(a.ledger().finish(b.entity(),b.parent(),BRUISER.type,false));
        assertEquals(BLOCKED,a.death(b));
    }
    @Test void failedSecondGenerationDoesNotGiveASecondRoll() {
        var a=new Arena(LORD);
        a.hit(BRUISER);
        var b=a.last;
        a.kill(b);a.outcome=REFUSED;
        assertEquals(REFUSED,a.death(b));
        a.restart();
        assertEquals(BLOCKED,a.death(b));
        assertEquals(1,a.ledger().confirmed());
        assertEquals(1,a.ledger().refused());
    }
    @Test void secondGenerationPaysSameLimitAtEndOfFight() {
        var a=new Arena(LORD);
        for(int i=0;i<23;i++){a.hit(BOMB);a.kill(a.last);}
        a.hit(BRUISER);a.kill(a.last);
        assertEquals(BLOCKED,a.death(a.last));
        assertEquals(24,a.ledger().confirmed());
    }
    @Test void noCheckpointNoInsertionAndNoLifetimeCharge() {
        var a=new Arena(SIR);
        a.save=false;
        assertEquals(REFUSED,a.hit(MR));
        assertNull(a.last);
        a.restart();
        assertEquals(0,a.ledger().occupied());
        assertEquals(1,a.ledger().refused());
        assertEquals(1,a.ledger().attempts());
    }
    @Test void pendingHoldsCapacityAndOnlyExactEvidenceCanRecover() {
        var a=new Arena(SIR);
        a.hit(MR);
        var e=a.last;
        a.p=PortalNbt.read(a.intent);
        assertTrue(a.p.pumpkin().reserved(e.entity()));
        assertFalse(a.kill(e));
        assertFalse(a.ledger().recover(e.entity(),UUID.randomUUID(),MR.type));
        assertFalse(a.ledger().recover(e.entity(),a.root(),BOMB.type));
        assertEquals(0,a.ledger().confirmed());
        for(int i=0;i<3;i++)assertEquals(JOINED,a.hit(MR));
        assertEquals(BLOCKED,a.hit(MR));
        assertTrue(a.ledger().recover(e.entity(),e.parent(),MR.type));
        assertFalse(a.ledger().recover(e.entity(),e.parent(),MR.type));
        assertEquals(4,a.ledger().confirmed());
    }
    @Test void exceptionsAndReentryCannotMultiplyReservations() {
        var a=new Arena(LORD);
        assertThrows(IllegalStateException.class,()->a.ledger().admit(a.root(),a.type(),MRS,false,new Admission() {
            public boolean checkpoint(){return true;}
            public Result insert(Entry e){
                assertEquals(BLOCKED,a.hit(MRS));
                throw new IllegalStateException();
            }
        }));
        a.restart();
        assertEquals(1,a.ledger().occupied());
        assertEquals(0,a.ledger().confirmed());
        assertEquals(JOINED,a.hit(DUNCE));
    }
    @Test void noLegacyBackfillAndMalformedHistoryRejected() {
        var a=new Arena(SIR);
        assertFalse(PortalNbt.write(a.p).getCompound("PumpkinTrigger").contains("Minions"));
        a.restart();a.hit(MR);
        for(var key:List.of("Kind","State","Parent","Entity","Attempts","Refused","Entries","Duplicate")) {
            var raw=PortalNbt.write(a.p);
            var h=raw.getCompound("PumpkinTrigger").getCompound("Minions");
            var list=h.getList("Entries",Tag.TAG_COMPOUND);
            var e=list.getCompound(0);
            switch(key) {
                case "Kind" -> e.putString(key,"BOMB");
                case "State" -> e.putString(key,"SPENT");
                case "Parent" -> e.putUUID(key,UUID.randomUUID());
                case "Entity" -> e.putUUID(key,a.root());
                case "Duplicate" -> {list.add(e.copy());h.putLong("Attempts",2);}
                default -> h.remove(key);
            }
            assertThrows(IllegalArgumentException.class,()->PortalNbt.read(raw),key);
        }
    }
    @Test void onlyExactTerminalIdentitiesRetireStaleChunkCopies() {
        var a=new Arena(LORD);
        a.hit(BRUISER);
        var b=a.last;
        assertFalse(a.ledger().retired(b.entity(),a.root(),BRUISER.type));
        a.kill(b);a.restart();
        assertTrue(a.ledger().retired(b.entity(),a.root(),BRUISER.type));
        assertFalse(a.ledger().retired(b.entity(),UUID.randomUUID(),BRUISER.type));
        assertFalse(a.ledger().retired(b.entity(),a.root(),DUNCE.type));
        assertFalse(a.ledger().retired(UUID.randomUUID(),a.root(),BRUISER.type));
        assertFalse(a.ledger().recover(b.entity(),a.root(),BRUISER.type));
        a.death(b);a.restart();
        assertTrue(a.ledger().retired(b.entity(),a.root(),BRUISER.type));
        assertTrue(a.ledger().finish(a.last.entity(),b.entity(),DUNCE.type,false));
        a.restart();
        assertTrue(a.ledger().retired(a.last.entity(),b.entity(),DUNCE.type));
    }
    @Test void blockedPositionSkipsCheckpointAndStillConsumesDeathOpportunity() {
        var a=new Arena(LORD);
        a.hit(BRUISER);var b=a.last;a.kill(b);
        assertEquals(BLOCKED,a.ledger().admit(b.entity(),BRUISER.type,DUNCE,true,new Admission(){
            public boolean allowed(){return false;}
            public boolean checkpoint(){return fail("blocked position saved");}
            public Result insert(Entry ticket){return fail("blocked position spawned");}
        }));
        a.restart();
        assertEquals(0,a.ledger().occupied());
        assertEquals(1,a.ledger().confirmed());
        assertEquals(BLOCKED,a.death(b));
    }
    @Test void restoreRejectsForeignStageAndExcessReservations() {
        var a=new Arena(SIR);
        a.hit(MR);a.split(2);
        var raw=PortalNbt.write(a.p);
        var h=raw.getCompound("PumpkinTrigger").getCompound("Minions");
        var list=h.getList("Entries",Tag.TAG_COMPOUND);
        var first=list.getCompound(0);
        first.putUUID("Entity",a.chain().get(Role.MOUNT).entity());
        assertThrows(IllegalArgumentException.class,()->PortalNbt.read(raw));
        first.putUUID("Entity",a.last.entity());
        for(int i=0;i<4;i++) {
            var copy=first.copy();copy.putUUID("Entity",UUID.randomUUID());list.add(copy);
        }
        h.putLong("Attempts",5);
        assertThrows(IllegalArgumentException.class,()->PortalNbt.read(raw));
    }
    @Test void diagnosticSeparatesBlockedRefusedPendingAndConfirmed() {
        var a=new Arena(SIR);
        a.hit(BOMB);a.hit(MR);a.kill(a.last);
        a.outcome=REFUSED;a.hit(MR);
        a.outcome=UNCERTAIN;a.hit(MR);a.restart();
        var portal=StateAuditSnapshot.capture(List.of(a.p),List.of()).getAsJsonArray("portals").get(0).getAsJsonObject();
        var m=portal.getAsJsonObject("pumpkinTrigger").getAsJsonObject("minions");
        assertEquals(4,m.get("attempts").getAsInt());
        for(var key:List.of("blocked","refused","pending","confirmed","occupied"))assertEquals(1,m.get(key).getAsInt(),key);
        assertEquals(2,m.getAsJsonArray("members").size());
        assertTrue(portal.getAsJsonArray("recordedDefeatedBossIds").isEmpty());
    }
}
