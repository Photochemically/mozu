package dev.expedition.bridge.domain;

import dev.expedition.bridge.storage.PortalNbt;
import java.util.*;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static dev.expedition.bridge.domain.PumpkinTrigger.*;
import static dev.expedition.bridge.domain.PumpkinSiteTest.*;
import static org.junit.jupiter.api.Assertions.*;

class PumpkinRecoveryTest {
    final PortalRecord portal=ready(5,false);
    final UUID first=UUID.randomUUID(),second=UUID.randomUUID();
    final PumpkinTrigger trigger=portal.pumpkin();
    PumpkinRecoveryTest(){portal.entered(first);portal.entered(second);}

    final class Journal implements Attempt {
        final List<CompoundTag> writes=new ArrayList<>();
        int fail,insertions;
        boolean original=true;
        Result result=Result.JOINED;
        Runnable onRemove=()->{};
        public boolean checkpoint(){
            writes.add(PortalNbt.write(portal));
            return writes.size()!=fail;
        }
        public boolean remove(){onRemove.run();original=false;return true;}
        public boolean unchanged(){return original;}
        public boolean restore(){original=true;return true;}
        public Result insert(Claim claim){insertions++;return result;}
        PortalRecord read(int index){return PortalNbt.read(writes.get(index).copy());}
    }
    private static Recovery recovery(boolean safe,boolean saved){
        return new Recovery(){
            public boolean verifyOrRestore(){return safe;}
            public boolean checkpoint(){assertTrue(safe);return saved;}
        };
    }

    @Test void competingVisitorsCannotChangeWinnerEvenInsideACallback(){
        var j=new Journal();
        j.onRemove=()->{
            var ticket=trigger.claim().entity();
            assertTrue(trigger.busy());
            assertFalse(trigger.confirm(ticket,Branch.SIR.root));
            assertFalse(trigger.recoverPrepared(ticket,recovery(true,true)));
            assertEquals(Result.DENIED,trigger.attemptPlayer(portal,ALTAR,Branch.LORD,second,2,j));
        };
        assertEquals(Result.JOINED,trigger.attemptPlayer(portal,ALTAR,Branch.SIR,first,1,j));
        assertEquals(1,j.insertions);
        assertEquals(3,j.writes.size());
        portal.visits().confirmedSafeExit(first);
        var reloaded=load(portal);
        assertEquals(first,reloaded.pumpkin().actor());
        assertEquals(Branch.SIR,reloaded.pumpkin().claim().branch());
        assertEquals(Result.DENIED,reloaded.pumpkin().attemptPlayer(reloaded,ALTAR,Branch.LORD,second,3,j));
        assertEquals(1,j.insertions);
    }
    @Test void disconnectedPlayerCannotBlockAnotherVisitorAndFailureLocksOnlyOneTick(){
        var j=new Journal();
        portal.visits().disconnected(first);
        j.fail=1;
        assertEquals(Result.DENIED,trigger.attemptPlayer(portal,ALTAR,Branch.SIR,first,20,j));
        assertEquals(Result.RETRY,trigger.attemptPlayer(portal,ALTAR,Branch.LORD,second,20,j));
        portal.entered(first);
        assertEquals(Result.DENIED,trigger.attemptPlayer(portal,ALTAR,Branch.SIR,first,20,j));
        assertTrue(j.original);
        assertEquals(Result.JOINED,trigger.attemptPlayer(portal,ALTAR,Branch.LORD,second,21,j));
        assertEquals(second,load(portal).pumpkin().actor());
        assertEquals(1,j.insertions);
    }
    @Test void failedAdmissionBarrierRestoresWithoutCallingEntityCode(){
        var j=new Journal();j.fail=2;
        assertEquals(Result.RETRY,trigger.attemptPlayer(portal,ALTAR,Branch.SIR,first,20,j));
        assertTrue(j.original);
        assertEquals(0,j.insertions);
        assertTrue(j.read(0).pumpkin().beforeAdmission());
        assertEquals(State.ARMED,j.read(2).pumpkin().state());
        assertNull(trigger.actor());
    }
    @Test void exactPreparedTicketOnlyWithPositiveSiteVerificationAndDurableWrite(){
        var j=new Journal();
        j.onRemove=()->{throw new IllegalStateException("interrupted");};
        assertThrows(IllegalStateException.class,()->trigger.attemptPlayer(portal,ALTAR,Branch.LORD,first,1,j));
        assertFalse(trigger.busy());
        var p=j.read(0);
        var a=p.pumpkin();
        var ticket=a.claim().entity();
        assertFalse(a.confirm(ticket,Branch.LORD.root));
        assertFalse(a.recoverPrepared(UUID.randomUUID(),recovery(true,true)));
        assertFalse(a.recoverPrepared(ticket,recovery(false,true)));
        assertFalse(a.recoverPrepared(ticket,recovery(true,false)));
        assertTrue(load(p).pumpkin().beforeAdmission());
        assertEquals(first,a.actor());
        assertTrue(a.recoverPrepared(ticket,recovery(true,true)));
        assertFalse(a.recoverPrepared(ticket,recovery(true,true)));
        assertNull(load(p).pumpkin().actor());
        assertTrue(PumpkinSite.participant(p,second));
    }
    @Test void ambiguousInsertionAndLegacyClaimsNeverRearm(){
        var j=new Journal();j.result=Result.UNCERTAIN;
        assertEquals(Result.UNCERTAIN,trigger.attemptPlayer(portal,ALTAR,Branch.LORD,first,1,j));
        for(boolean old:List.of(false,true)){
            var tag=j.writes.get(1).copy();
            if(old)tag.getCompound("PumpkinTrigger").remove("OperatorV1");
            var p=PortalNbt.read(tag);
            var a=p.pumpkin();var ticket=a.claim().entity();
            assertFalse(a.recoverPrepared(ticket,recovery(true,true)));
            assertFalse(a.confirm(ticket,Branch.SIR.root));
            assertTrue(a.confirm(ticket,Branch.LORD.root));
            assertFalse(a.confirm(ticket,Branch.LORD.root));
            assertEquals(State.JOINED,load(p).pumpkin().state());
        }
    }
    @Test void mixedJournalsRejected(){
        var j=new Journal();
        trigger.attemptPlayer(portal,ALTAR,Branch.SIR,first,1,j);
        for(String key:List.of("Ticket","Player","Branch","Step")){
            var tag=j.writes.get(0).copy();
            var op=tag.getCompound("PumpkinTrigger").getCompound("OperatorV1");
            if(key.equals("Branch"))op.putString(key,"LORD");else op.putUUID(key,UUID.randomUUID());
            assertThrows(IllegalArgumentException.class,()->PortalNbt.read(tag),key);
        }
        var joined=j.writes.get(2).copy();
        joined.getCompound("PumpkinTrigger").getCompound("OperatorV1").putString("Step","PREPARED");
        assertThrows(IllegalArgumentException.class,()->PortalNbt.read(joined));
    }
    @Test void pendingFollowerSurvivesBothPlayersLeavingAndChargesOnce(){
        var j=new Journal();
        trigger.attemptPlayer(portal,ALTAR,Branch.LORD,first,1,j);
        var ledger=trigger.chain().minions();
        var root=trigger.claim().entity();
        var kind=PumpkinMinions.Kind.MRS;
        var pending=new PumpkinMinions.Admission(){
            public boolean checkpoint(){return true;}
            public PumpkinMinions.Result insert(PumpkinMinions.Entry e){return PumpkinMinions.Result.UNCERTAIN;}
        };
        assertEquals(PumpkinMinions.Result.UNCERTAIN,ledger.admit(root,Branch.LORD.root,kind,false,pending));
        var id=ledger.entries().get(0).entity();
        portal.visits().disconnected(first);
        portal.visits().confirmedSafeExit(second);
        var p=load(load(portal));
        var m=p.pumpkin().chain().minions();
        assertEquals(1,m.occupied());
        assertFalse(m.recover(id,second,kind.type));
        assertFalse(m.recover(id,root,PumpkinMinions.Kind.MR.type));
        assertTrue(m.recover(id,root,kind.type));
        assertFalse(m.recover(id,root,kind.type));
        assertTrue(m.finish(id,root,kind.type,true));
        var terminal=load(p).pumpkin().chain().minions();
        assertTrue(terminal.retired(id,root,kind.type));
        assertFalse(terminal.retired(id,first,kind.type));
        assertEquals(0,terminal.occupied());
        assertEquals(PumpkinSite.cost(kind),PumpkinSite.spent(terminal));
    }
}
