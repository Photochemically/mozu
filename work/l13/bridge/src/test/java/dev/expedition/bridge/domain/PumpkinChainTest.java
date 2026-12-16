package dev.expedition.bridge.domain;

import dev.expedition.bridge.diagnostics.StateAuditSnapshot;
import dev.expedition.bridge.domain.PumpkinChain.*;
import dev.expedition.bridge.domain.PumpkinTrigger.Branch;
import dev.expedition.bridge.storage.*;
import java.util.*;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static dev.expedition.bridge.domain.PumpkinChain.Role.*;
import static dev.expedition.bridge.domain.PumpkinChain.Status.*;
import static dev.expedition.bridge.domain.PumpkinTrigger.Branch.*;
import static org.junit.jupiter.api.Assertions.*;

class PumpkinChainTest {
    private static class World implements Admission {
        PortalRecord p;
        final List<CompoundTag> writes=new ArrayList<>();
        final List<Entry> calls=new ArrayList<>();
        final EnumMap<Role,Status> results=new EnumMap<>(Role.class);
        int failSave=-1;
        boolean present=true;
        World(Branch branch) {
            var altar=new PumpkinTriggerTest.World();
            assertEquals(PumpkinTrigger.Result.JOINED,altar.run(branch));
            p=altar.portal;
        }
        PumpkinChain chain(){return p.pumpkin().chain();}
        UUID root(){return p.pumpkin().claim().entity();}
        String type(){return p.pumpkin().claim().branch().root;}
        boolean split(long tick){return chain().advance(root(),type(),tick,this);}
        boolean next(){return chain().advance(chain().get(RIDER).entity(),chain().type(RIDER),500,this);}
        void restart() {
            var data=new ExpeditionSavedData();
            data.add(p);
            p=ExpeditionSavedData.load(data.save(new CompoundTag())).get(p.id());
        }
        public boolean checkpoint() {
            if(writes.size()==failSave)return false;
            writes.add(PortalNbt.write(p));
            return true;
        }
        public boolean parentPresent(){return present;}
        public boolean canPlace(Role role){return true;}
        public Status add(Entry e) {
            calls.add(e);
            var durable=PortalNbt.read(writes.get(writes.size()-1)).pumpkin().chain();
            assertEquals(e,durable.get(e.role()));
            assertEquals(PENDING,e.status());
            return results.getOrDefault(e.role(),JOINED);
        }
    }

    @Test void bothFamiliesUseOriginalDistinctChildrenAndParentUuids() {
        for(var b:Branch.values()) {
            var w=new World(b);
            assertTrue(w.split(0));
            w.restart();
            assertFalse(w.split(500));
            assertTrue(w.next());
            w.restart();
            assertFalse(w.next());
            var c=w.chain();
            assertEquals(List.of(MOUNT,RIDER,BODY,HEAD),w.calls.stream().map(Entry::role).toList());
            assertEquals(b==SIR?List.of("felsteed","sir_pumpkinhead_without_horse","sir_the_headless","pumpkinhead"):
                    List.of("lords_felsteed","lord_pumpkinhead_withouta_horse","lord_the_headless","lord_pumpkinhead_head"),
                    c.entries().stream().map(e->c.type(e.role()).split(":")[1]).toList());
            assertEquals(4,c.entries().stream().map(Entry::entity).distinct().count());
            for(var e:c.entries()) {
                assertEquals(e.role().firstPair()?w.root():c.get(RIDER).entity(),e.parent());
                assertEquals(JOINED,e.status());
                assertEquals(1,e.attempts());
            }
            assertTrue(w.p.defeatedBosses().isEmpty());
        }
    }

    @Test void onlyTheTwoChangingFormsCanInterceptLethalDamage() {
        var w=new World(LORD);
        var c=w.chain();
        assertEquals(RIDER,c.successor(w.root(),w.type()));
        assertNull(c.successor(w.root(),SIR.root));
        assertFalse(c.retired(w.root(),w.type()));
        assertTrue(w.split(1));
        assertTrue(c.retired(w.root(),w.type()));
        assertEquals(HEAD,c.successor(c.get(RIDER).entity(),c.type(RIDER)));
        assertFalse(c.retired(c.get(RIDER).entity(),c.type(RIDER)));
        assertTrue(w.next());
        assertTrue(c.retired(c.get(RIDER).entity(),c.type(RIDER)));
        for(var r:List.of(MOUNT,BODY,HEAD))assertNull(c.successor(c.get(r).entity(),c.type(r)));
    }

    @Test void obstructionOfEitherSlotDoesNotSpendAnyAttemptOrLeaveASingleChild() {
        var w=new World(LORD) {
            boolean blocked=true;
            public boolean canPlace(Role role){return !blocked || role!=RIDER;}
        };
        for(int i=0;i<6;i++)assertFalse(w.split(i*40L));
        assertTrue(w.calls.isEmpty());
        assertTrue(w.writes.isEmpty());
        assertTrue(w.chain().entries().isEmpty());
        w.blocked=false;
        assertTrue(w.split(240));
        assertEquals(1,w.chain().get(RIDER).attempts());
    }

    @Test void refusalOfSecondSlotKeepsFirstEvenAfterReloadAndReusesTicket() {
        var w=new World(SIR);
        w.results.put(RIDER,REFUSED);
        assertFalse(w.split(100));
        var first=w.chain().get(MOUNT);
        assertEquals(JOINED,first.status());
        assertFalse(w.split(139));
        assertFalse(w.next());
        w.restart();
        w.results.clear();
        assertTrue(w.split(140));
        assertEquals(first,w.chain().get(MOUNT));
        assertEquals(List.of(MOUNT,RIDER,RIDER),w.calls.stream().map(Entry::role).toList());
        assertEquals(w.calls.get(1).entity(),w.calls.get(2).entity());
        assertEquals(2,w.chain().get(RIDER).attempts());
    }

    @Test void refusalOfFirstNeverSchedulesSecondAndRetriesAreBounded() {
        var w=new World(LORD);
        w.results.put(MOUNT,REFUSED);
        for(int i=0;i<6;i++) {
            assertFalse(w.split(100L*i));
            w.restart();
        }
        assertEquals(PumpkinChain.MAX_ATTEMPTS,w.calls.size());
        assertNull(w.chain().get(RIDER));
        assertFalse(w.chain().retired(w.root(),w.type()));
        var e=w.chain().get(MOUNT);
        assertFalse(w.chain().recover(MOUNT,w.root(),e.entity(),w.chain().type(MOUNT)));
    }

    @Test void failedPrewriteCannotInsertAndFinalWriteFailureCannotReplay() {
        var w=new World(SIR);
        w.failSave=0;
        assertFalse(w.split(0));
        assertTrue(w.calls.isEmpty());
        assertTrue(w.chain().entries().isEmpty());
        w.failSave=2;
        assertTrue(w.split(50));
        var child=w.chain().get(RIDER);
        w.p=PortalNbt.read(w.writes.get(1));
        assertFalse(w.split(100));
        assertEquals(PENDING,w.chain().get(RIDER).status());
        assertTrue(w.chain().recover(RIDER,w.root(),child.entity(),w.chain().type(RIDER)));
        assertFalse(w.split(500));
        assertEquals(2,w.calls.size());
    }

    @Test void interruptedOrUncertainInsertLocksOnlyThatSlotUntilExactRecovery() {
        var w=new World(LORD);
        w.results.put(MOUNT,PENDING);
        assertFalse(w.split(0));
        w.restart();
        var c=w.chain();
        var e=c.get(MOUNT);
        assertFalse(w.split(1000));
        assertFalse(c.recover(MOUNT,UUID.randomUUID(),e.entity(),c.type(MOUNT)));
        assertFalse(c.recover(MOUNT,w.root(),UUID.randomUUID(),c.type(MOUNT)));
        assertFalse(c.recover(MOUNT,w.root(),e.entity(),MOUNT.type(SIR)));
        assertFalse(c.recover(RIDER,w.root(),e.entity(),c.type(RIDER)));
        assertTrue(c.recover(MOUNT,w.root(),e.entity(),c.type(MOUNT)));
        assertFalse(c.recover(MOUNT,w.root(),e.entity(),c.type(MOUNT)));
        assertTrue(w.split(1010));
        assertEquals(2,w.calls.size());
    }

    @Test void callbackReentryAndExceptionDoNotCreateAnotherPair() {
        var w=new World(SIR) {
            public Status add(Entry e) {
                super.add(e);
                assertFalse(split(1000));
                assertFalse(chain().recover(e.role(),e.parent(),e.entity(),chain().type(e.role())));
                throw new IllegalStateException("fixture");
            }
        };
        assertThrows(IllegalStateException.class,()->w.split(0));
        w.restart();
        assertFalse(w.split(2000));
        assertEquals(1,w.calls.size());
        assertEquals(PENDING,w.chain().get(MOUNT).status());
    }

    @Test void foreignParentAndLostOwnershipCannotReleaseDiscard() {
        var left=new World(SIR);
        var right=new World(SIR);
        assertFalse(left.chain().advance(right.root(),right.type(),0,left));
        assertFalse(left.chain().advance(left.root(),LORD.root,0,left));
        assertTrue(left.calls.isEmpty());
        var lost=new World(SIR) {
            public Status add(Entry e){present=false;return super.add(e);}
        };
        assertFalse(lost.split(0));
        assertEquals(1,lost.calls.size());
        assertNull(lost.chain().get(RIDER));
        assertFalse(lost.split(100));
    }

    @Test void finalPairRecoversHeadWithoutReplayingHeadlessBody() {
        var w=new World(LORD);
        assertTrue(w.split(0));
        w.results.put(HEAD,PENDING);
        assertFalse(w.next());
        w.restart();
        var e=w.chain().get(HEAD);
        assertFalse(w.chain().recover(HEAD,w.root(),e.entity(),w.chain().type(HEAD)));
        assertTrue(w.chain().recover(HEAD,w.chain().get(RIDER).entity(),e.entity(),w.chain().type(HEAD)));
        assertFalse(w.next());
        assertEquals(4,w.calls.size());
        assertTrue(w.p.defeatedBosses().isEmpty());
    }

    @Test void oldJoinedRootNeedsNoStagesAndDamagedOrForeignChainsFailClosed() {
        var w=new World(LORD);
        assertFalse(PortalNbt.write(w.p).getCompound("PumpkinTrigger").contains("Stages"));
        w.restart();
        assertTrue(w.split(0));
        assertTrue(w.next());
        for(String field:List.of("Parent","Entity","Role","Type","Attempts","Status")) {
            var raw=PortalNbt.write(w.p);
            raw.getCompound("PumpkinTrigger").getList("Stages",Tag.TAG_COMPOUND).getCompound(1).remove(field);
            assertThrows(IllegalArgumentException.class,()->PortalNbt.read(raw));
        }
        for(String bad:List.of("branch","parent","duplicate","order","status","empty","attempts","root","malformed")) {
            var raw=PortalNbt.write(w.p);
            var t=raw.getCompound("PumpkinTrigger");
            var rows=t.getList("Stages",Tag.TAG_COMPOUND);
            switch(bad) {
                case "branch" -> t.putString("Branch","SIR");
                case "parent" -> rows.getCompound(2).putUUID("Parent",w.root());
                case "duplicate" -> rows.getCompound(2).putUUID("Entity",w.chain().get(RIDER).entity());
                case "order" -> rows.remove(0);
                case "status" -> rows.getCompound(0).putString("Status","PENDING");
                case "empty" -> rows.clear();
                case "attempts" -> rows.getCompound(3).putInt("Attempts",4);
                case "root" -> t.putString("State","CLAIMED");
                case "malformed" -> t.putInt("Stages",1);
            }
            assertThrows(IllegalArgumentException.class,()->PortalNbt.read(raw),bad);
        }
    }

    @Test void lostMarkerCannotReleaseAReservedUuidOrAdoptAnotherPocket() {
        var w=new World(SIR);
        var other=new World(SIR);
        w.results.put(RIDER,PENDING);
        assertFalse(w.split(0));
        w.restart();
        assertTrue(w.p.pumpkin().reserved(w.root()));
        assertTrue(w.p.pumpkin().reserved(w.chain().get(MOUNT).entity()));
        assertTrue(w.p.pumpkin().reserved(w.chain().get(RIDER).entity()));
        assertFalse(other.p.pumpkin().reserved(w.root()));
        assertFalse(other.p.pumpkin().reserved(w.chain().get(RIDER).entity()));
        assertFalse(w.p.pumpkin().reserved(UUID.randomUUID()));
        assertFalse(w.split(100));
    }

    @Test void failedSecondPrewriteCannotDuplicateFirstOrAttemptSecond() {
        var w=new World(LORD);
        w.failSave=1;
        assertFalse(w.split(0));
        assertEquals(1,w.calls.size());
        var mount=w.chain().get(MOUNT);
        assertNull(w.chain().get(RIDER));
        w.p=PortalNbt.read(w.writes.get(0));
        assertFalse(w.split(50));
        assertTrue(w.chain().recover(MOUNT,w.root(),mount.entity(),w.chain().type(MOUNT)));
        w.failSave=-1;
        assertTrue(w.split(100));
        assertEquals(List.of(MOUNT,RIDER),w.calls.stream().map(Entry::role).toList());
    }

    @Test void auditSeparatesPartialAdmissionFromDefeat() {
        var w=new World(SIR);
        w.results.put(RIDER,PENDING);
        assertFalse(w.split(0));
        var root=StateAuditSnapshot.capture(List.of(w.p),List.of());
        var portal=root.getAsJsonArray("portals").get(0).getAsJsonObject();
        var list=portal.getAsJsonObject("pumpkinTrigger").getAsJsonArray("stageAdmissions");
        assertEquals(2,list.size());
        assertEquals("JOINED",list.get(0).getAsJsonObject().get("status").getAsString());
        assertEquals("PENDING",list.get(1).getAsJsonObject().get("status").getAsString());
        assertEquals(w.root().toString(),list.get(1).getAsJsonObject().get("parentUuid").getAsString());
        assertTrue(portal.getAsJsonArray("recordedDefeatedBossIds").isEmpty());
        assertFalse(root.get("runtimeAcceptancePassed").getAsBoolean());
    }
}
