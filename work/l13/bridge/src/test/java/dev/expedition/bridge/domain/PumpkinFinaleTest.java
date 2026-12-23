package dev.expedition.bridge.domain;

import dev.expedition.bridge.diagnostics.StateAuditSnapshot;
import dev.expedition.bridge.storage.PortalNbt;
import java.util.*;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static dev.expedition.bridge.domain.PumpkinChain.Role.*;
import static dev.expedition.bridge.domain.PumpkinFinale.*;
import static dev.expedition.bridge.domain.PumpkinTrigger.Branch.*;
import static org.junit.jupiter.api.Assertions.*;

class PumpkinFinaleTest {
    private static final class Arena extends PumpkinChainTest.World {
        Arena(PumpkinTrigger.Branch branch) {
            super(branch);
            assertTrue(split(0));
            assertTrue(next());
        }
        UUID head(){return chain().get(HEAD).entity();}
        String headType(){return chain().type(HEAD);}
        boolean acceptHit(){return accept(p,head(),headType(),true,true);}
        boolean complete(){return finish(p,head(),headType(),true,true,20);}
        Return reload(PumpkinChain.Role role){return onReturn(p,chain().get(role).entity(),chain().type(role));}
    }

    @Test void dropProposalSurvivesTheGapBeforeDeathButNeverFinishesTheEncounter(){
        for(var branch:PumpkinTrigger.Branch.values()){
            var a=new Arena(branch);
            var drops=new PumpkinChain.Reward(a.head(),a.headType(),branch==LORD,Map.of("minecraft:gold_ingot",3));
            assertFalse(a.chain().reserve(new PumpkinChain.Reward(a.root(),a.headType(),false,Map.of())));
            assertTrue(a.chain().reserve(drops));
            for(int stage=0;stage<3;stage++){
                a.restart();
                assertEquals(drops,a.chain().reward());
                assertFalse(a.chain().reserve(drops));
                var receipt=StateAuditSnapshot.capture(List.of(a.p),List.of()).getAsJsonArray("portals").get(0)
                        .getAsJsonObject().getAsJsonObject("pumpkinTrigger").getAsJsonObject("rewardV1");
                assertEquals(List.of("DROPS_OBSERVED","DEATH_ACCEPTED","FINAL").get(stage),receipt.get("stage").getAsString());
                assertEquals(3,receipt.getAsJsonObject("proposedItems").get("minecraft:gold_ingot").getAsInt());
                assertEquals(stage==2,completed(a.p));
                if(stage==0)assertTrue(a.acceptHit());
                if(stage==1)assertTrue(a.complete());
            }
        }
    }
    @Test void failedReceiptOrCancelledEventNeverReleasesOrRetriesLoot(){
        for(boolean cancelled:List.of(true,false)){
            var a=new Arena(SIR);
            var proposed=new PumpkinChain.Reward(a.head(),a.headType(),cancelled,Map.of("minecraft:apple",1));
            assertFalse(a.chain().recordDrops(proposed,()->cancelled));
            a.restart();
            assertTrue(a.chain().reward().cancelled());
            assertFalse(a.chain().recordDrops(proposed,()->fail("Duplicate checkpoint")));
            assertTrue(a.acceptHit());
            assertTrue(a.complete());
        }
    }
    @Test void corruptRewardOrWrongHeadFailsClosed(){
        var a=new Arena(LORD);
        assertTrue(a.chain().reserve(new PumpkinChain.Reward(a.head(),a.headType(),false,Map.of())));
        var nbt=PortalNbt.write(a.p);
        var r=nbt.getCompound("PumpkinTrigger").getCompound("RewardV1");
        r.putUUID("Head",UUID.randomUUID());
        assertThrows(IllegalArgumentException.class,()->PortalNbt.read(nbt));
        r.putUUID("Head",a.head());
        r.getCompound("Items").putInt("minecraft:gold_ingot",-1);
        assertThrows(IllegalArgumentException.class,()->PortalNbt.read(nbt));
    }
    @Test void bothHeadsRecordOneDistinctEncounterOnlyAfterActualRemoval() {
        for(var branch:PumpkinTrigger.Branch.values()) {
            var a=new Arena(branch);
            assertFalse(a.complete());
            assertTrue(a.acceptHit());
            assertFalse(a.acceptHit());
            assertTrue(a.p.defeatedBosses().isEmpty());
            assertTrue(a.complete());
            assertFalse(a.complete());
            a.restart();
            assertTrue(completed(a.p));
            assertEquals(Set.of(branch==SIR?"bic_pumpkin_sir":"bic_pumpkin_lord"),a.p.defeatedBosses());
            assertFalse(a.acceptHit());
            assertFalse(a.complete());
            assertEquals(PumpkinTrigger.State.JOINED,a.p.pumpkin().state());
        }
    }

    @Test void cancelledDeathAtZeroHealthOrARevivedHeadCannotComplete() {
        var a=new Arena(LORD);
        assertFalse(accept(a.p,a.head(),a.headType(),false,true));
        assertFalse(accept(a.p,a.head(),a.headType(),true,false));
        a.restart();
        assertNull(a.chain().acceptedDeath());
        assertFalse(a.complete());
        assertEquals(Return.KEEP,a.reload(MOUNT));
        assertTrue(a.acceptHit());
    }

    @Test void neitherFirstNorSecondPhaseNorCompanionsCanFinish() {
        var a=new Arena(SIR);
        assertFalse(accept(a.p,a.root(),a.type(),true,true));
        for(var role:List.of(MOUNT,RIDER,BODY))
            assertFalse(accept(a.p,a.chain().get(role).entity(),a.chain().type(role),true,true));
        assertTrue(a.acceptHit());
        for(var e:a.chain().entries())if(e.role()!=HEAD)
            assertFalse(finish(a.p,e.entity(),a.chain().type(e.role()),true,true,20));
        assertTrue(a.p.defeatedBosses().isEmpty());
    }

    @Test void rejectedAndUnconfirmedHeadsCannotIssueReceipts() {
        for(var status:List.of(PumpkinChain.Status.PENDING,PumpkinChain.Status.REFUSED)) {
            var w=new PumpkinChainTest.World(SIR);
            assertTrue(w.split(0));
            w.results.put(HEAD,status);
            assertFalse(w.next());
            w.restart();
            var e=w.chain().get(HEAD);
            assertFalse(accept(w.p,e.entity(),w.chain().type(HEAD),true,true));
            assertFalse(finish(w.p,e.entity(),w.chain().type(HEAD),true,true,20));
            assertEquals(Return.KEEP,onReturn(w.p,w.chain().get(BODY).entity(),w.chain().type(BODY)));
        }
    }

    @Test void wrongPocketBranchOrTypeCannotRetireAnotherFamily() {
        var a=new Arena(LORD);
        var b=new Arena(LORD);
        assertFalse(accept(b.p,a.head(),a.headType(),true,true));
        assertFalse(accept(a.p,a.head(),HEAD.type(SIR),true,true));
        assertTrue(a.acceptHit());
        assertFalse(finish(a.p,b.head(),b.headType(),true,true,20));
        assertTrue(a.complete());
        for(var e:b.chain().entries())assertEquals(Return.KEEP,onReturn(a.p,e.entity(),b.chain().type(e.role())));
        assertEquals(Return.KEEP,onReturn(a.p,a.chain().get(MOUNT).entity(),MOUNT.type(SIR)));
        assertEquals(Return.KEEP,onReturn(null,a.head(),a.headType()));
        assertEquals(Return.KEEP,b.reload(BODY));
        assertFalse(completed(b.p));
    }

    @Test void midAnimationUnloadOrDiscardCannotPayOrResetTheFight() {
        var a=new Arena(LORD);
        assertTrue(a.acceptHit());
        assertFalse(finish(a.p,a.head(),a.headType(),false,true,20));
        assertFalse(finish(a.p,a.head(),a.headType(),true,false,20));
        assertFalse(finish(a.p,a.head(),a.headType(),true,true,19));
        a.restart();
        assertEquals(a.head(),a.chain().acceptedDeath());
        assertFalse(canDie(a.p,a.head(),a.headType()));
        assertEquals(Return.RESUME_DEATH,a.reload(HEAD));
        assertEquals(Return.KEEP,a.reload(MOUNT));
        assertEquals(Return.KEEP,a.reload(BODY));
        assertTrue(a.complete());
    }

    @Test void earlierChunksRetireOnlyTheExactRosterAfterFinalDeath() {
        for(var branch:PumpkinTrigger.Branch.values()) {
            var a=new Arena(branch);
            assertEquals(Return.KEEP,a.reload(BODY));
            assertTrue(a.acceptHit());
            assertTrue(a.complete());
            a.restart();
            for(var role:List.of(BODY,HEAD,RIDER,MOUNT))assertEquals(Return.RETIRE,a.reload(role));
            assertEquals(Return.RETIRE,onReturn(a.p,a.root(),a.type()));
            assertEquals(Return.KEEP,onReturn(a.p,UUID.randomUUID(),a.chain().type(MOUNT)));
            assertEquals(Return.KEEP,onReturn(a.p,a.head(),"born_in_chaos_v1:mrs_pumpkin"));
            assertFalse(a.split(900));
            assertFalse(a.next());
        }
    }

    @Test void rejectMalformedOrMismatchedProofAndReadOldRecordsWithoutInferringDefeat() {
        var a=new Arena(SIR);
        var nbt=PortalNbt.write(a.p);
        var altar=nbt.getCompound("PumpkinTrigger");
        assertFalse(altar.contains("AcceptedHeadDeath"));
        assertFalse(completed(PortalNbt.read(nbt)));
        altar.putString("AcceptedHeadDeath",a.head().toString());
        assertThrows(IllegalArgumentException.class,()->PortalNbt.read(nbt));
        altar.putUUID("AcceptedHeadDeath",a.chain().get(BODY).entity());
        assertThrows(IllegalArgumentException.class,()->PortalNbt.read(nbt));
        altar.putUUID("AcceptedHeadDeath",a.head());
        altar.remove("Stages");
        assertThrows(IllegalArgumentException.class,()->PortalNbt.read(nbt));
    }

    @Test void acceptedHeadCannotSummonAgainButEarlierActiveAndPendingMinionsStayRecorded() {
        var a=new Arena(LORD);
        var summon=new PumpkinMinions.Admission() {
            int calls;
            public boolean checkpoint(){return true;}
            public PumpkinMinions.Result insert(PumpkinMinions.Entry entry) {
                return calls++==0?PumpkinMinions.Result.JOINED:PumpkinMinions.Result.UNCERTAIN;
            }
        };
        var ledger=a.chain().minions();
        assertEquals(PumpkinMinions.Result.JOINED,ledger.admit(a.head(),a.headType(),PumpkinMinions.Kind.BOMB,false,summon));
        assertEquals(PumpkinMinions.Result.UNCERTAIN,ledger.admit(a.head(),a.headType(),PumpkinMinions.Kind.BOMB,false,summon));
        var before=ledger.entries();
        assertTrue(a.acceptHit());
        a.restart();
        assertFalse(PumpkinIsolation.activeBoss(a.p,a.head(),a.headType()));
        assertEquals(PumpkinMinions.Result.BLOCKED,a.chain().minions().admit(a.head(),a.headType(),PumpkinMinions.Kind.BOMB,false,summon));
        assertEquals(2,summon.calls);
        assertTrue(a.complete());
        a.restart();
        assertEquals(before,a.chain().minions().entries());
        for(var entry:before)assertEquals(Return.KEEP,onReturn(a.p,entry.entity(),entry.kind().type));
    }

    @Test void conflictingCompletionDoesNotAuthorizeCleanupOrResumption() {
        var a=new Arena(SIR);
        assertTrue(a.acceptHit());
        a.p.recordBossDefeat(encounter(LORD));
        assertFalse(a.complete());
        assertFalse(completed(a.p));
        assertEquals(Return.KEEP,a.reload(HEAD));
        assertEquals(Return.KEEP,a.reload(BODY));
    }

    @Test void snapshotsDistinguishAdmittedHeadAnimationAndFinalDeath() {
        var a=new Arena(LORD);
        for(int stage=0;stage<3;stage++) {
            if(stage==1)assertTrue(a.acceptHit());
            if(stage==2)assertTrue(a.complete());
            a.restart();
            var row=StateAuditSnapshot.capture(List.of(a.p),List.of()).getAsJsonArray("portals").get(0).getAsJsonObject();
            var altar=row.getAsJsonObject("pumpkinTrigger");
            assertEquals("bic_pumpkin_lord",altar.get("encounterId").getAsString());
            assertEquals(stage==2,altar.get("defeated").getAsBoolean());
            assertEquals(stage==2?1:0,row.getAsJsonArray("recordedDefeatedBossIds").size());
            assertEquals(stage>0,altar.has("acceptedHeadDeathUuid"));
            if(stage>0)assertEquals(a.head().toString(),altar.get("acceptedHeadDeathUuid").getAsString());
        }
    }
}
