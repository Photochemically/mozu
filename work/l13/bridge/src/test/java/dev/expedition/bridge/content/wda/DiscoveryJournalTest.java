package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.content.wda.BuildingDiscovery.*;
import dev.expedition.bridge.content.wda.ExteriorLedger.*;
import net.minecraft.nbt.*;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.util.*;
import java.nio.file.*;
import java.util.stream.LongStream;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.content.wda.BuildingDiscoveryTest.*;

class DiscoveryJournalTest {
    private static DiscoveryJournal start(){
        var db=new DiscoveryJournal();
        db.start(new BuildingDiscovery(OVER,Mode.SETTLE,"village"));
        return db;
    }
    private static CompoundTag save(DiscoveryJournal db){return db.save(new CompoundTag());}
    @Test void pendingAndCompletedMembersRemainDifferentAfterRestart(){
        var db=start();var d=db.unfinished();var a=house(-17);var b=house(4);
        d.capture(a.chunk(),List.of(a),0);
        d.capture(b.chunk(),List.of(b),1);
        d.capture(ChunkPos.asLong(-2,-2),List.of(),2);
        d.tick(6,s->List.of(a));
        d.tick(7,s->{throw new Reject(Delay.NO_EVIDENCE,"wait");});
        var n=save(db);
        var other=DiscoveryJournal.load(n);
        var r=other.unfinished();
        assertTrue(r.paused());assertFalse(other.isDirty());assertEquals(n,save(other));
        assertEquals(d.id,r.id);assertEquals("village",r.filter);assertEquals(Mode.SETTLE,r.mode);
        r.requireChunk(-2,-2);
        assertEquals(List.of(a),r.expected(a.chunk(),"village"));
        assertThrows(Reject.class,()->r.requireGroup(b,List.of(a,b)));
        r.tick(1000,s->fail("auto-resume"));
        assertThrows(IllegalStateException.class,()->other.start(run()));
        r.resume();assertTrue(other.isDirty());assertThrows(IllegalStateException.class,r::resume);
        r.tick(26,s->fail("retry too early"));
        r.tick(27,s->{assertEquals(b,s);return List.of(s);});
        assertEquals(2,count(r,"groups"));assertEquals(1,count(r,"retries"));accounting(r);
        assertEquals(1,r.report().getAsJsonObject("batch").get("resumes").getAsInt());
        r.end("operator");assertNull(DiscoveryJournal.load(save(other)).unfinished());
        other.start(run());assertNotEquals(d.id,other.unfinished().id);
    }
    @Test void cartAndBlockEvidenceCannotCollideOrLoseTheOriginalVehicle(){
        var db=new DiscoveryJournal();var d=run();db.start(d);
        var a=house(1);
        var cart=new Stamp(new Site(OVER,"c:"+UUID.randomUUID(),"cart","minecraft:chests/abandoned_mineshaft",57),a.position());
        d.capture(a.chunk(),List.of(a,cart),1100);
        var restored=DiscoveryJournal.load(save(db)).unfinished();
        assertEquals(List.of(cart),restored.expected(cart.chunk(),"mine"));
        assertEquals(List.of(a),restored.expected(a.chunk(),"village"));
        assertFalse(restored.report().toString().contains(cart.site().key().substring(2)));
    }
    @Test void anInterruptedSaveCannotRecreateOrOverwriteAGroup(){
        var db=start();var d=db.unfinished();var a=house(1);var b=house(22);
        d.capture(a.chunk(),List.of(a),0);d.capture(b.chunk(),List.of(b),0);
        var prior=DiscoveryJournal.load(save(db)).unfinished();
        var ledger=new ExteriorLedger();
        var members=List.of(new Member(a.site(),0),new Member(b.site(),0));
        var pool=ledger.enroll(VILLAGE,members,Mode.SETTLE,d.id);
        assertThrows(IllegalStateException.class,()->prior.reconcile(ledger));
        d.tick(8,s->List.of(a,b));
        var after=DiscoveryJournal.load(save(db)).unfinished();
        assertThrows(IllegalStateException.class,()->after.reconcile(null));
        assertThrows(IllegalStateException.class,()->after.reconcile(new ExteriorLedger()));
        var wrong=new ExteriorLedger();wrong.enroll(VILLAGE,members,Mode.SURVEY,d.id);
        assertThrows(IllegalStateException.class,()->after.reconcile(wrong));
        var swapped=new ExteriorLedger();
        swapped.enroll(VILLAGE,List.of(members.get(0),new Member(house(34).site(),0)),Mode.SETTLE,d.id);
        assertThrows(IllegalStateException.class,()->after.reconcile(swapped));
        after.reconcile(BuildingPoolTest.restart(ledger));
        ledger.withdraw(pool);
        assertThrows(IllegalStateException.class,()->after.reconcile(ledger));
        assertTrue(after.paused());
    }
    @Test void neverOverwriteUnreadableOrDifferentDimension(@TempDir Path root)throws Exception {
        DiscoveryJournal.requireNew(root);
        Files.createDirectories(root.resolve("data"));
        Files.createFile(root.resolve("data/"+DiscoveryJournal.NAME+".dat"));
        assertThrows(IllegalStateException.class,()->DiscoveryJournal.requireNew(root));
        var db=start();
        assertThrows(IllegalStateException.class,()->db.requireHost("minecraft:the_end"));
        db.requireHost(OVER);
    }
    @Test void malformedAndTruncatedPendingProofCannotResume(){
        var db=start();var d=db.unfinished();var a=house(1);
        d.capture(a.chunk(),List.of(a,house(2)),50);
        var saved=save(db);
        for(String field:List.of("Run","Rows","Host","Mode","Totals","Filter","Empty","CHANGED")){
            var bad=saved.copy();bad.getCompound("Observation").remove(field);
            assertThrows(IllegalArgumentException.class,()->DiscoveryJournal.load(bad),field);
        }
        for(String field:List.of("Seed","Table","Next","Attempt","Pos","Kind")){
            var bad=saved.copy();bad.getCompound("Observation").getList("Rows",10).getCompound(0).remove(field);
            assertThrows(IllegalArgumentException.class,()->DiscoveryJournal.load(bad),field);
        }
        var bad=saved.copy();var rows=bad.getCompound("Observation").getList("Rows",10);rows.set(1,rows.get(0));
        assertThrows(IllegalArgumentException.class,()->DiscoveryJournal.load(bad));
        var wrong=saved.copy();wrong.getCompound("Observation").getList("Rows",10).getCompound(0).putInt("Attempt",7);
        assertThrows(IllegalArgumentException.class,()->DiscoveryJournal.load(wrong));
        var future=saved.copy();future.putInt("Version",2);
        assertThrows(IllegalArgumentException.class,()->DiscoveryJournal.load(future));
    }
    @Test void aPartialPassDoesNotIssueTicketsOrSaveReferencesAndRestartsFromZero(){
        var db=start();var d=db.unfinished();var a=house(1);
        d.capture(a.chunk(),List.of(a),0);
        var area=LongStream.range(0,19).boxed().toList();
        var inspected=new ArrayList<Long>();
        d.tick(6,s->{d.pass().scan("town",area,k->{inspected.add(k);return 1;});return List.of(s);});
        assertEquals(8,inspected.size());assertEquals(0,count(d,"attempts"));accounting(d);
        assertEquals(8,d.report().getAsJsonObject("batch").get("cursor").getAsInt());
        var next=DiscoveryJournal.load(save(db)).unfinished();
        next.resume();inspected.clear();
        Registrar scan=s->{next.pass().scan("town",area,k->{inspected.add(k);return 1;});return List.of(s);};
        next.tick(7,scan);next.pause();next.tick(8,s->fail("paused"));next.resume();
        assertEquals(area.subList(0,8),inspected);inspected.clear();
        next.tick(9,scan);next.tick(10,scan);assertEquals(0,count(next,"groups"));
        next.tick(11,scan);assertEquals(area,inspected);assertEquals(1,count(next,"groups"));
        assertEquals(0,count(next,"retries"));accounting(next);
    }
    @Test void expiryCannotBeResetByReloadingEveryAttempt(){
        var db=start();var a=house(1);
        db.unfinished().capture(a.chunk(),List.of(a),0);
        for(int i=1;i<=8;i++){
            db=DiscoveryJournal.load(save(db));
            var r=db.unfinished();r.resume();
            r.tick(i*400,s->{throw new Reject(Delay.UNLOADED,"wait");});
            accounting(r);
        }
        var r=DiscoveryJournal.load(save(db)).unfinished();
        assertEquals(1,count(r,"expired"));assertEquals(0,count(r,"pending"));
        assertEquals(7,count(r,"retries"));assertEquals(8,count(r,"UNLOADED"));
    }
    @Test void missingLargeAreasWakeOnGenerationNotTimeAndOtherGroupsContinue(){
        var a=house(1);var b=house(1025);var db=start();var d=db.unfinished();
        var area=java.util.stream.IntStream.range(0,11).mapToObj(x->ChunkPos.asLong(x,-1)).toList();
        for(long k:area.subList(0,10))d.capture(k,k==a.chunk()?List.of(a):List.of(),0);
        d.capture(b.chunk(),List.of(b),1);
        d.tick(6,s->{d.requireCoverage(area);return List.of(a);});
        d.tick(7,s->{assertEquals(b,s);return List.of(b);});
        assertEquals(1,d.report().getAsJsonObject("batch").get("deferred").getAsInt());
        d.tick(50000,s->fail("no speculative retry"));
        var r=DiscoveryJournal.load(save(db)).unfinished();r.resume();
        r.capture(ChunkPos.asLong(17,-1),List.of(),51000);
        r.tick(52000,s->fail("wrong chunk"));
        r.capture(area.get(10),List.of(),53000);
        r.tick(53006,s->{assertEquals(a,s);r.requireCoverage(area);return List.of(s);});
        assertEquals(0,count(r,"retries"));assertEquals(2,count(r,"groups"));
        assertEquals(0,r.report().getAsJsonObject("batch").get("deferred").getAsInt());
        assertEquals(1,r.report().getAsJsonObject("batch").get("deferrals").getAsInt());
        accounting(r);
    }
    @Test void aThousandChunkAreaYieldsWithoutChargingExtraAttempts(){
        var hall=new net.minecraft.world.level.levelgen.structure.BoundingBox(-8192,4,-16,8191,80,-1);
        var full=BuildingScan.footprint(List.of(hall),true);
        assertEquals(1024,full.size());
        assertThrows(Reject.class,()->BuildingScan.footprint(List.of(hall),false));
        var outer=new net.minecraft.world.level.levelgen.structure.BoundingBox(8192,4,0,8192,8,12);
        assertThrows(Reject.class,()->BuildingScan.footprint(List.of(hall,outer),true));
        var db=start();var d=db.unfinished();
        var a=house(1);var b=house(272);
        d.capture(a.chunk(),List.of(a),0);d.capture(b.chunk(),List.of(b),1);
        var area=List.copyOf(full.keySet());
        var seen=new HashSet<Long>();
        for(long i=0;i<128;i++){
            int prev=seen.size();
            d.tick(6+i,s->{
                d.pass().scan(VILLAGE,area,k->{assertTrue(seen.add(k));return 8;});
                d.requireGroup(s,List.of(a,b));return List.of(a,b);
            });
            assertEquals(8,seen.size()-prev);
            assertEquals(i==127?1:0,count(d,"attempts"));
            accounting(d);
        }
        assertEquals(2,count(d,"registered"));
        assertEquals(127,d.report().getAsJsonObject("batch").get("slices").getAsInt());
        assertEquals(save(db),save(DiscoveryJournal.load(save(db))));
    }
    @Test void openingAnEarlierMemberDuringALaterSliceRejectsTheOriginalGroup(){
        var d=run();var a=house(-32);var b=house(84);
        d.capture(a.chunk(),List.of(a),0);d.capture(b.chunk(),List.of(b),0);
        var area=LongStream.range(0,9).boxed().toList();
        Registrar action=s->{
            d.pass().scan(VILLAGE,area,k->1);
            d.checkChunk(-2,-1,"village",List.of());
            fail("consumed target must fail");return List.of(a,b);
        };
        d.tick(6,action);d.tick(7,action);
        assertEquals(1,count(d,"CHANGED"));assertEquals(0,count(d,"registered"));
        assertThrows(Reject.class,()->d.requireGroup(a,List.of(a,b)));
        accounting(d);
    }
    @Test void aFailedOrChangedSliceNeverCompletesAGroup(){
        var area=LongStream.range(-4,7).boxed().toList();
        var p=new BuildingPass();
        assertThrows(BuildingPass.More.class,()->p.scan("mine",area,k->1024));
        assertEquals(Reason.LIMIT,assertThrows(Reject.class,()->p.scan("mine",area,k->1)).reason);
        assertEquals(Reason.CHANGED,assertThrows(Reject.class,()->p.scan("other",area,k->0)).reason);
        assertEquals(Reason.CHANGED,assertThrows(Reject.class,()->p.scan("mine",area.subList(0,8),k->0)).reason);
        assertThrows(Reject.class,()->new BuildingPass().scan("mine",List.of(1L,1L),k->0));
        assertThrows(Reject.class,()->new BuildingPass().scan("mine",LongStream.range(0,1025).boxed().toList(),k->0));
    }
}
