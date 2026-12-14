package dev.expedition.bridge.domain;

import dev.expedition.bridge.diagnostics.StateAuditSnapshot;
import dev.expedition.bridge.storage.PortalNbt;
import java.util.*;
import org.junit.jupiter.api.Test;
import static dev.expedition.bridge.domain.SpecialFamilyLedger.*;
import static dev.expedition.bridge.domain.SpecialFamilyLedger.Result.*;
import static dev.expedition.bridge.domain.SpecialMobCompat.*;
import static org.junit.jupiter.api.Assertions.*;

class SpecialFamilyLedgerTest {
    private static PortalRecord portal() {
        return new PortalRecord(UUID.randomUUID(),PortalKind.EXPLORATION,4,
                new PortalRecord.Site("minecraft:overworld",1,70,2),42);
    }
    private static Result add(Family f,UUID unit){return f.attempt(()->Addition.accepted(unit));}

    @Test void bothRejectedKeepRootAndNextSuccessfulBodyInherits() {
        var family=portal().specialFamilies().forRoot(UUID.randomUUID(),SIAMESE);
        assertEquals(UNSAFE,family.attempt(()->Addition.failed(UNSAFE)));
        assertEquals(REJECTED,family.attempt(()->Addition.failed(REJECTED)));
        assertTrue(family.members().isEmpty());
        assertNull(family.heir());
        var first=UUID.randomUUID();
        assertEquals(ADMITTED,add(family,first));
        assertEquals(first,family.heir());
        assertEquals(1,family.outcomes().get(ADMITTED));
    }

    @Test void orderedHeirSurvivesReloadAndSplitSlotsNeverRefill() {
        var p=portal();
        var root=UUID.randomUUID();
        var f=p.specialFamilies().forRoot(root,PHANTOM_CREEPER);
        var first=new UUID(0,100);
        var second=new UUID(0,1);
        f.attempt(()->Addition.failed(REJECTED));
        add(f,first);
        add(f,second);
        var saved=PortalNbt.read(PortalNbt.write(p)).specialFamilies().all().get(root);
        assertEquals(first,saved.heir());
        assertEquals(List.of(first,second),saved.members());
        assertFalse(saved.release(first));
        assertEquals(CAP,saved.attempt(()->fail("must not call native spawn")));
        assertEquals(1,saved.outcomes().get(REJECTED));
        assertEquals(2,saved.outcomes().get(ADMITTED));
    }

    @Test void overlappingRootsAndInstancesCannotConsumeEachOthersSeats() {
        var p=portal();
        var root=UUID.randomUUID();
        var a=p.specialFamilies().forRoot(root,MUTANT_ZOMBIE);
        var b=p.specialFamilies().forRoot(UUID.randomUUID(),MUTANT_ZOMBIE);
        var c=portal().specialFamilies().forRoot(root,MUTANT_ZOMBIE);
        for(int i=0;i<3;i++)assertEquals(ADMITTED,add(a,UUID.randomUUID()));
        assertEquals(CAP,add(a,UUID.randomUUID()));
        assertEquals(ADMITTED,add(b,UUID.randomUUID()));
        assertEquals(ADMITTED,add(c,UUID.randomUUID()));
        assertThrows(IllegalArgumentException.class,()->p.specialFamilies().forRoot(root,SIAMESE));
    }

    @Test void unloadAndRestartDoNotFreeSummonsButActualDestructionDoes() {
        var portal=portal();
        var root=UUID.randomUUID();
        var f=portal.specialFamilies().forRoot(root,MUTANT_ZOMBIE);
        for(int i=0;i<3;i++)add(f,UUID.randomUUID());
        var restored=PortalNbt.read(PortalNbt.write(portal)).specialFamilies().all().get(root);
        assertEquals(CAP,add(restored,UUID.randomUUID()));
        assertFalse(restored.release(UUID.randomUUID()));
        var dead=f.members().get(1);
        assertTrue(restored.release(dead));
        assertFalse(restored.release(dead));
        assertEquals(ADMITTED,add(restored,UUID.randomUUID()));
        assertEquals(3,restored.members().size());
        assertNull(restored.heir());
    }

    @Test void nestedAndFailedCallsCannotStealAnAdmission() {
        var f=portal().specialFamilies().forRoot(UUID.randomUUID(),SIAMESE);
        assertEquals(REJECTED,f.attempt(()->{
            assertEquals(REENTRANT,add(f,UUID.randomUUID()));
            return Addition.failed(REJECTED);
        }));
        assertThrows(IllegalStateException.class,()->f.attempt(()->{throw new IllegalStateException();}));
        assertNull(f.heir());
        assertEquals(ADMITTED,add(f,UUID.randomUUID()));
    }

    @Test void auditDistinguishesNoAttemptUnsafeVetoSuccessAndCapWithinOnePortal() {
        var p=portal();
        var other=portal();
        var root=UUID.randomUUID();
        var f=p.specialFamilies().forRoot(root,SIAMESE);
        for(var reason:List.of(UNSAFE,REJECTED))f.attempt(()->Addition.failed(reason));
        add(f,UUID.randomUUID());add(f,UUID.randomUUID());add(f,UUID.randomUUID());
        var saved=PortalNbt.read(PortalNbt.write(p));
        var rows=StateAuditSnapshot.capture(List.of(saved,other),List.of()).getAsJsonArray("portals");
        assertEquals(2,rows.size());
        for(var element:rows) {
            var row=element.getAsJsonObject();
            var list=row.getAsJsonArray("specialFamilies");
            if(row.get("id").getAsString().equals(other.id().toString())) {
                assertTrue(list.isEmpty());
                continue;
            }
            var family=list.get(0).getAsJsonObject();
            assertEquals(root.toString(),family.get("family").getAsString());
            assertEquals(f.heir().toString(),family.get("heir").getAsString());
            var counts=family.getAsJsonObject("outcomes");
            for(var reason:List.of(UNSAFE,REJECTED,CAP))assertEquals(1,counts.get(reason.name()).getAsInt());
            assertEquals(2,counts.get("ADMITTED").getAsInt());
        }
    }

    @Test void mutantCreeperMinionsShareTheFamilyCapAndRestoreDurably() {
        var p=portal();
        var root=UUID.randomUUID();
        var f=p.specialFamilies().forRoot(root,MUTANT_CREEPER);
        assertEquals(MUTANT_CREEPER_MINION_CAP,f.capacity());
        for(int i=0;i<MUTANT_CREEPER_MINION_CAP;i++)assertEquals(ADMITTED,add(f,UUID.randomUUID()));
        assertEquals(CAP,add(f,UUID.randomUUID()));
        var restored=PortalNbt.read(PortalNbt.write(p)).specialFamilies().all().get(root);
        assertEquals(CAP,add(restored,UUID.randomUUID()));
        assertTrue(restored.release(f.members().get(0)));
        assertEquals(ADMITTED,add(restored,UUID.randomUUID()));
        assertFalse(restored.transientClones(),"minion seats are durable across reload");
        assertNull(restored.heir());
    }

    @Test void optionalSaveFieldRejectsDuplicateOrOverflowInsteadOfResettingQuota() {
        var old=PortalNbt.write(portal());
        assertFalse(old.contains("SpecialFamilies"));
        assertTrue(PortalNbt.read(old).specialFamilies().all().isEmpty());
        var ledger=new SpecialFamilyLedger();
        var root=UUID.randomUUID();
        var child=UUID.randomUUID();
        assertThrows(IllegalArgumentException.class,()->ledger.restore(root,SIAMESE,List.of(child,child),Map.of(ADMITTED,2)));
        assertThrows(IllegalArgumentException.class,()->ledger.restore(root,MUTANT_ZOMBIE,
                List.of(child,UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID()),Map.of(ADMITTED,4)));
        assertThrows(IllegalArgumentException.class,()->ledger.restore(root,SIAMESE,List.of(root),Map.of(ADMITTED,1)));
        assertThrows(IllegalArgumentException.class,()->ledger.restore(root,MUTANT_CREEPER,
                List.of(child,UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID()),Map.of(ADMITTED,5)));
        assertTrue(ledger.all().isEmpty());
        old.putString("SpecialFamilies","corrupt");
        assertThrows(IllegalArgumentException.class,()->PortalNbt.read(old));
    }
}
