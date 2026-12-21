package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.CityReward;
import dev.expedition.bridge.domain.ExteriorStructure;
import dev.expedition.bridge.domain.ExteriorStructure.*;
import net.minecraft.nbt.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.content.wda.ExteriorLedger.*;
import static dev.expedition.bridge.content.wda.PersonalParcel.*;
import static dev.expedition.bridge.content.wda.ExteriorCompatTest.*;
import static dev.expedition.bridge.content.wda.BuildingPoolTest.restart;
import static dev.expedition.bridge.domain.CityReward.*;

class PersonalParcelTest {
    static final UUID OWNER=UUID.randomUUID();
    static final String ROOT=RoomOrigin.ROOT;
    static ListTag payload(){
        var list=new ListTag();
        var stack=new CompoundTag();stack.putString("id",BOTTLE);stack.putByte("Count",(byte)2);
        var tag=new CompoundTag();tag.putString("custom","not in export");stack.put("tag",tag);
        list.add(stack);return list;
    }
    static Entry held(ExteriorLedger l,Mode mode){
        var e=start(l,mode).entries.get(0);
        var a=e.pool.available(e);
        var rows=List.of(new Row(BOTTLE,3,36,Source.BASE,-1,0));
        var p=ExteriorStructure.decide(e.risk,a.total(),a.dynamic(),rows,CityReward.Window.NONE,Set.of(BOTTLE));
        assertTrue(l.hold(e.site,e.ticket,a,p,0,true));
        e.sources=SourceReceipt.capture(WORLD,false,null,CityReward.Window.NONE,new BitSet(),rows,Set.of(BOTTLE),p.plan().keep());
        return e;
    }
    static Entry packet(ExteriorLedger l){
        var e=held(l,Mode.SETTLE);
        e.sources.delivered(Mode.SETTLE,1,0);
        l.finish(e,36,0,reserve(OWNER,ROOT,payload(),2,72));
        assertTrue(l.beginMenu(e,true));l.completeMenu(e,LateEvidence.empty(LateEvidence.Status.CLEAN));
        return e;
    }
    @Test void onlyExactMissingStacksAreRecoverable(){
        var missing=List.of(new Part<>("eye:tag1",1,0),new Part<>("bottle",2,36));
        var bottle=new Part<>("bottle",1,0);var eye=new Part<>("eye:tag1",1,0);
        assertEquals(72,match(missing,List.of(bottle,eye,bottle),Objects::equals));
        assertEquals(0,match(List.of(eye),List.of(eye),Objects::equals));
        assertEquals(-1,match(missing,List.of(bottle,eye),Objects::equals));
        assertEquals(-1,match(missing,List.of(bottle,eye,bottle,eye),Objects::equals));
        assertEquals(-1,match(missing,List.of(bottle,new Part<>("eye:tag2",1,0),bottle),Objects::equals));
        assertEquals(-1,match(missing,List.of(),Objects::equals));
        assertEquals(-1,match(List.of(),List.of(eye),Objects::equals));
    }
    @Test void preserveTagsWithoutDisclosingThemOrIdentity(){
        var l=new ExteriorLedger();var e=packet(l);var saved=restart(l).get(e.site.key());
        assertEquals(payload(),saved.parcel.contents(OWNER));
        saved.parcel.contents(OWNER).clear();
        assertEquals(payload(),saved.parcel.contents(OWNER));
        var report=saved.report();assertEquals(report,e.report());
        assertFalse(report.toString().contains("not in export") || report.toString().contains(OWNER.toString()));
        assertEquals(36,report.get("paid36").getAsInt());assertEquals(1,report.getAsJsonObject("sources").get("paidPersonal").getAsInt());
        assertEquals(72,report.getAsJsonObject("parcel").get("debit36").getAsInt());
    }
    @Test void heldCostBlocksBothOtherSitesAndDelayedRewards(){
        var l=new ExteriorLedger();var e=packet(l);var other=e.pool.entries.get(1);
        int available=e.pool.available(other).total();int free=e.headroom();
        assertEquals(Math.min(e.limit,e.pool.available(e).total())-108,free);
        e.parcel.begin(OWNER);e.parcel.finish(true);
        var re=restart(l).get(e.site.key());
        assertEquals(available,re.pool.available(re.pool.entries.get(1)).total());
        assertEquals(free,re.headroom());
        assertThrows(IllegalStateException.class,()->re.parcel.begin(OWNER));
        assertThrows(IllegalStateException.class,()->re.parcel.contents(OWNER));
        var g=l.enqueue(e,OpeningGrantTest.iron("rest",64,0));
        assertEquals(Math.min(64*g.offer().price(),free),l.start(e,g).room());
    }
    @Test void rejectInventedOrOverchargedParcels(){
        for(var m:Mode.values()){
            var l=new ExteriorLedger();var e=held(l,m);e.sources.delivered(m,1,0);
            var p=reserve(OWNER,ROOT,payload(),2,72);
            if(m==Mode.SURVEY)assertThrows(IllegalStateException.class,()->l.finish(e,36,0,p));
            assertThrows(IllegalStateException.class,()->l.finish(e,72,0,p));
            assertNull(e.parcel);
        }
        var l=new ExteriorLedger();var e=held(l,Mode.SETTLE);
        e.sources.delivered(e.mode,3,0);
        assertThrows(IllegalStateException.class,()->l.finish(e,0,0,reserve(OWNER,ROOT,payload(),2,72)));
    }
    @Test void payloadRejectsForeignTablesAmountsAndOldDataCorruption(){
        var stack=payload();
        for(var id:List.of("minecraft:diamond",FRUIT)){
            stack.getCompound(0).putString("id",id);
            assertThrows(IllegalArgumentException.class,()->reserve(OWNER,ROOT,stack,2,0));
        }
        assertTrue(reserve(OWNER,"minecraft:chests/end_city_treasure",stack,2,0).owns(OWNER));
        assertThrows(IllegalArgumentException.class,()->reserve(OWNER,ROOT,payload(),1,0));
        var l=new ExteriorLedger();packet(l);
        for(var key:List.of("Version","Owner","Debit","Count","State","Stacks")){
            var root=l.save(new CompoundTag());
            root.getList("Entries",10).getCompound(0).getCompound("Parcel").remove(key);
            assertThrows(IllegalArgumentException.class,()->ExteriorLedger.load(root));
        }
    }
    @Test void onlyEscrowUpgradesTheSchemaAndMissingRowsFailClosed(){
        var l=new ExteriorLedger();var e=packet(l);
        var root=l.save(new CompoundTag());
        assertEquals(3,root.getInt("Version"));assertEquals(1,root.getInt("ParcelCount"));
        root.putInt("Version",2);
        assertThrows(IllegalArgumentException.class,()->ExteriorLedger.load(root));
        root.remove("ParcelCount");
        assertThrows(IllegalArgumentException.class,()->ExteriorLedger.load(root));
        root.putInt("Version",3);root.putInt("ParcelCount",1);
        root.getList("Entries",10).getCompound(0).remove("Parcel");
        assertThrows(IllegalArgumentException.class,()->ExteriorLedger.load(root));
        var other=new ExteriorLedger();
        var single=other.arm(e.site,Mode.SETTLE);
        assertEquals(1,other.save(new CompoundTag()).getInt("Version"));
        var plan=dev.expedition.bridge.domain.ExteriorBudget.plan(e.site.rule(),List.of(
                new dev.expedition.bridge.domain.ExteriorBudget.Line(BOTTLE,36,3)),null,Set.of(BOTTLE));
        assertTrue(other.hold(single.site,single.ticket,plan,true));
        single.sources=e.sources;other.finish(single,36,0,reserve(OWNER,ROOT,payload(),2,72));
        assertEquals(single.report(),restart(other).get(single.site.key()).report());
    }
    @Test void fullInventoryDoesNotConsumeAClaimOrTouchArmor(){
        var main=new ArrayList<>(Collections.nCopies(36,true));
        assertArrayEquals(new int[0],ExteriorRecovery.emptySlots(main,1,b->!b));
        main.set(35,false);
        assertArrayEquals(new int[0],ExteriorRecovery.emptySlots(main,2,b->!b));
        main.set(1,false);
        assertArrayEquals(new int[]{1,35},ExteriorRecovery.emptySlots(main,2,b->!b));
        main.add(false);
        assertArrayEquals(new int[0],ExteriorRecovery.emptySlots(main,1,b->!b));
    }
    @Test void foreignAndReentrantClaimsAreBlocked(){
        var p=packet(new ExteriorLedger()).parcel;var other=UUID.randomUUID();
        assertThrows(IllegalStateException.class,()->p.begin(other));
        assertThrows(IllegalStateException.class,()->p.contents(other));
        assertFalse(p.reconcile(other,true));p.begin(OWNER);
        assertThrows(IllegalStateException.class,()->p.begin(OWNER));
        assertFalse(p.reconcile(OWNER,true));p.finish(false);
        assertEquals(Status.UNCERTAIN,p.status());
    }
    @Test void interruptedWriteNeverRetriesEvenAfterAnotherRestart(){
        var l=new ExteriorLedger();var e=packet(l);e.parcel.begin(OWNER);
        var later=restart(l);var p=later.get(e.site.key()).parcel;
        assertEquals(Status.UNCERTAIN,p.status());
        assertThrows(IllegalStateException.class,()->p.begin(OWNER));
        assertEquals(Status.UNCERTAIN,restart(later).get(e.site.key()).parcel.status());
        assertFalse(p.reconcile(OWNER,false));
    }
    @Test void playerJournalSettlesAnOlderWorldWithoutWritingInventory(){
        var l=new ExteriorLedger();var e=packet(l);var data=new CompoundTag();
        assertFalse(ExteriorRecovery.reconcile(data,e,OWNER));assertTrue(data.isEmpty());
        assertThrows(IllegalStateException.class,()->ExteriorRecovery.mark(data,e.ticket,2));
        ExteriorRecovery.mark(data,e.ticket,1);
        var stale=restart(l).get(e.site.key());
        assertFalse(ExteriorRecovery.reconcile(data,stale,UUID.randomUUID()));
        assertTrue(ExteriorRecovery.reconcile(data,stale,OWNER));
        assertEquals(Status.UNCERTAIN,stale.parcel.status());
        ExteriorRecovery.mark(data,e.ticket,2);
        assertTrue(ExteriorRecovery.reconcile(data.copy(),stale,OWNER));
        assertEquals(Status.CLAIMED,stale.parcel.status());
        assertFalse(ExteriorRecovery.reconcile(data,stale,OWNER));
        assertThrows(IllegalStateException.class,()->ExteriorRecovery.mark(data,e.ticket,1));
        assertEquals(0,ExteriorRecovery.stamp(data,UUID.randomUUID()));
    }
    @Test void heldAndObservingAreFrozenOnlyOnReload(){
        var l=new ExteriorLedger();var e=held(l,Mode.SETTLE);
        var loaded=restart(l);var h=loaded.get(e.site.key());
        assertTrue(h.interrupted);assertFalse(e.interrupted);
        assertThrows(IllegalStateException.class,()->loaded.finish(h,0));
        assertFalse(h.report().has("paid36"));
        e.sources.delivered(e.mode,3,0);l.finish(e,108);l.beginMenu(e,true);
        var cut=restart(l);var frozen=cut.get(e.site.key());
        assertTrue(frozen.interrupted);
        assertThrows(IllegalStateException.class,()->cut.completeMenu(frozen,LateEvidence.empty(LateEvidence.Status.CLEAN)));
        assertTrue(ExteriorRecovery.hazards(frozen).contains("中断"));
    }
}
