package dev.expedition.bridge.content.wda;

import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.content.wda.ExteriorLedger.*;
import static dev.expedition.bridge.content.wda.ExteriorIntegrity.*;
import static dev.expedition.bridge.content.wda.ExteriorIntegrity.Finding.*;
import static dev.expedition.bridge.content.wda.BuildingDiscoveryTest.*;
import static dev.expedition.bridge.content.wda.RewardReceipts.Action.*;
import static dev.expedition.bridge.content.wda.RewardReceiptTest.*;
import static dev.expedition.bridge.content.wda.OpeningGrantTest.iron;

class BuildingIntegrityTest {
    final BuildingDiscovery d=new BuildingDiscovery(OVER,Mode.SETTLE);
    final DiscoveryJournal journal=new DiscoveryJournal();
    final ExteriorLedger ledger=new ExteriorLedger();
    final UUID me=UUID.randomUUID(),friend=UUID.randomUUID();
    final BuildingDiscovery.Stamp a=house(1),b=house(22);
    final List<Member> members=List.of(new Member(a.site(),0),new Member(b.site(),0));
    final Entry first,second;
    BuildingIntegrityTest(){
        d.witnessed=true;d.balanced=true;journal.start(d);
        d.capture(a.chunk(),List.of(a),0);d.capture(b.chunk(),List.of(b),0);
        d.tick(10,s->{
            var pool=ledger.enroll(VILLAGE,members,d.mode,d.id);
            pool.entries.forEach(e->e.balanced=true);d.signed(pool);return List.of(a,b);
        });
        first=ledger.get(a.site().key());second=ledger.get(b.site().key());
    }
    void open(Entry e){
        ExteriorCompatTest.open(ledger,e,true,List.of());
        ledger.completeMenu(e,LateEvidence.empty(LateEvidence.Status.CLEAN));
    }
    OpeningGrant grant(Entry e,String key,UUID recipient,long time){
        return ledger.start(e,ledger.enqueue(e,iron(key,16,2)),d,recipient,time);
    }
    void gainSteel(){
        var ref=line(d,GIFT,ITEM,1,720);var r=d.rewards.receipts;
        r.add(ground(ref,ITEM,UUID.randomUUID()));r.add(gain(ref,PICKUP,1,me));
    }
    @Test void newJournalRejectsSameCountsWhenReissuedAndKeepsOriginalPins(){
        var n=journal.save(new CompoundTag());assertEquals(2,n.getInt("Version"));
        var loaded=DiscoveryJournal.load(n).unfinished();loaded.reconcile(BuildingPoolTest.restart(ledger));
        var forged=new ExteriorLedger();var pool=forged.enroll(VILLAGE,members,d.mode,d.id);
        pool.entries.forEach(e->e.balanced=true);
        assertThrows(IllegalStateException.class,()->loaded.reconcile(forged));
        n.getCompound("Observation").remove("Pins");assertThrows(IllegalArgumentException.class,()->DiscoveryJournal.load(n));
    }
    @Test void cannotExchangeAnotherMembersWitnessOrGroupPosition(){
        for(var key:List.of("Token","Key","Order","Group")){
            var n=d.checkpoint();var rows=n.getList("Pins",10);
            rows.getCompound(1).put(key,rows.getCompound(0).get(key).copy());
            if(key.equals("Group")){
                rows.getCompound(0).putString(key,"other");rows.getCompound(1).putString(key,"other");
                assertThrows(IllegalStateException.class,()->BuildingDiscovery.restore(n).reconcile(ledger));
            }else assertThrows(IllegalArgumentException.class,()->BuildingDiscovery.restore(n));
        }
    }
    @Test void pendingAndRolledBackStatesAreNotEquivalent(){
        var site=first.site;var empty=new Site(site.host(),site.key(),site.kind(),"",0);
        assertEquals(MATCH,compare(first,site,first.ticket));
        assertEquals(CHANGED,compare(first,site,second.ticket));
        assertEquals(MISSING,compare(first,null,null));assertEquals(CONSUMED,compare(first,empty,null));
        open(first);
        assertEquals(REPLAY,compare(first,site,first.ticket));assertEquals(SPENT,compare(first,empty,null));
        assertEquals(OTHER,compare(first,site,second.ticket));assertFalse(UNLOADED.conflict());
    }
    @Test void actualIncomeSharesAcrossMembersButNotPlayersOrWindows(){
        open(first);open(second);gainSteel();
        var g=grant(first,"one",me,10);
        assertEquals(576,g.room());ledger.end(first,g,1);
        var h=grant(second,"two",me,200);
        assertEquals(576-g.offer().price(),h.room());ledger.end(second,h,0);
        var z=grant(second,"friend",friend,202);assertEquals(864,z.room());ledger.end(second,z,0);
        var later=grant(first,"later",me,12000);assertEquals(864,later.room());ledger.end(first,later,0);
        var saved=ledger.save(new CompoundTag());assertEquals(4,saved.getInt("Version"));
        var loaded=ExteriorLedger.load(saved);
        var resumed=BuildingDiscovery.restore(d.checkpoint());resumed.reconcile(loaded);
        assertFalse(loaded.get(first.site.key()).report().toString().contains(me.toString()));
        var old=d.checkpoint();old.getCompound("SideRewards").remove("Receipts");
        assertThrows(IllegalArgumentException.class,()->BuildingDiscovery.restore(old).reconcile(loaded));
    }
    @Test void interruptedWriteKeepsFullReservationAndNeverStartsTwice(){
        open(first);open(second);gainSteel();var g=grant(first,"interrupted",me,9);
        assertEquals(OpeningGrant.State.WRITING,g.state());
        var next=grant(second,"nested",me,9);assertEquals(OpeningGrant.State.CAPPED,next.state());
        var restored=BuildingPoolTest.restart(ledger);var e=restored.get(first.site.key());
        assertEquals(OpeningGrant.State.UNCERTAIN,e.deliveries.get(g.offer().key()).state());
        assertNull(restored.enqueue(e,g.offer()));d.reconcile(restored);
        assertEquals(0,SharedRewardLimit.next(restored,d,e,me,13).room());
    }
    @Test void divergentPairedSavesAreNotResumedEvenWithIdenticalTickets(){
        open(first);gainSteel();
        var earlierLedger=BuildingPoolTest.restart(ledger);
        var earlierRun=BuildingDiscovery.restore(d.checkpoint());
        var grant=grant(first,"proof",me,19);
        var writing=BuildingDiscovery.restore(d.checkpoint());
        var partial=BuildingPoolTest.restart(ledger);
        writing.reconcile(partial);
        ledger.end(first,grant,2);
        var complete=DiscoveryJournal.load(journal.save(new CompoundTag())).unfinished();
        complete.reconcile(BuildingPoolTest.restart(ledger));
        assertThrows(IllegalStateException.class,()->complete.reconcile(earlierLedger));
        assertThrows(IllegalStateException.class,()->complete.reconcile(partial));
        assertThrows(IllegalStateException.class,()->earlierRun.reconcile(ledger));
        assertThrows(IllegalStateException.class,()->writing.reconcile(ledger));
    }
    @Test void noSilentLossOfTheEntireEventTailEvenBeforeAnyBudgetDecision(){
        gainSteel();
        var copy=journal.save(new CompoundTag());
        copy.getCompound("Observation").getCompound("SideRewards").remove("Receipts");
        assertThrows(IllegalArgumentException.class,()->DiscoveryJournal.load(copy));
    }
    @Test void sharedOnlyOffersCannotFallThroughToAnotherBatchOrMode(){
        assertTrue(SharedRewardLimit.active(d,first));
        assertFalse(SharedRewardLimit.active(null,first));
        var other=new BuildingDiscovery(OVER,Mode.SETTLE);other.witnessed=true;other.balanced=true;
        assertFalse(SharedRewardLimit.active(other,first));
        var survey=new ExteriorLedger().enroll(VILLAGE,members,Mode.SURVEY,d.id).entries.get(0);
        assertFalse(SharedRewardLimit.active(d,survey));
        d.pause();assertFalse(SharedRewardLimit.active(d,first));
        d.resume();assertTrue(SharedRewardLimit.active(d,first));
        d.end("operator");assertFalse(SharedRewardLimit.active(d,first));
    }
    @Test void mixedSchemaAndDamagedBudgetEvidenceCannotBeLoaded(){
        open(first);var g=grant(first,"one",me,10);ledger.end(first,g,1);
        for(String field:List.of("Shared","SharedCount","Terms","Version")){
            var n=ledger.save(new CompoundTag());var box=n.getList("Entries",10).getCompound(0);
            if(field.equals("Shared"))box.remove(field);
            else if(field.equals("Terms"))box.getList("Shared",10).getCompound(0).putIntArray(field,new int[]{0,0,0,24,0});
            else n.remove(field);
            assertThrows(IllegalArgumentException.class,()->ExteriorLedger.load(n));
        }
    }
}
