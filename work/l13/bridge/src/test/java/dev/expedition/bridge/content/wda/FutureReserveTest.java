package dev.expedition.bridge.content.wda;
import java.util.*;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.content.wda.ExteriorLedger.*;
import static dev.expedition.bridge.content.wda.BuildingPoolTest.*;

class FutureReserveTest {
    @Test void cappedLowSiteAndUnpaidFirstRequestNeverCreateCredit(){
        var f=new BuildingIntegrityTest();f.d.scale=f.first.scale=f.second.scale=4;
        f.open(f.first);var paper=f.grant(f.first,"empty",f.me,80);
        f.ledger.end(f.first,paper,0);
        assertEquals(0,f.first.openingDebit());
        var after=BuildingPoolTest.restart(f.ledger);
        assertEquals(0,after.get(f.first.site.key()).openingDebit());
    }
    @Test void onlyFirstHighSiteCanUseThePoint(){
        var l=new ExteriorLedger();var sites=new ArrayList<Member>();
        for(int i=0;i<12;i++)sites.add(member(i+1,"bastion_other"));
        var pool=l.enroll(CASTLE,sites,Mode.SETTLE);
        pool.entries.forEach(e->e.scale=4);
        var first=pool.entries.get(0);
        ExteriorCompatTest.open(l,first,true,List.of());
        var a=FutureReserve.measure(first);
        assertTrue(a.opener());assertEquals(36,a.available());assertEquals(a,FutureReserve.read(a.save()));
        assertThrows(IllegalArgumentException.class,()->new FutureReserve(a.free(),0,a.pending(),true).verify(first));
        var second=pool.entries.get(1);ExteriorCompatTest.open(l,second,true,List.of());
        var q=FutureReserve.measure(second);assertFalse(q.opener());
        assertThrows(IllegalArgumentException.class,()->new FutureReserve(q.free(),q.locked(),q.pending(),true).verify(second));
        assertDoesNotThrow(()->a.verify(first));
    }
    @Test void lowSitesCannotAdvertiseAnOpeningAdvance(){
        var x=new BuildingIntegrityTest();x.d.scale=x.first.scale=x.second.scale=4;
        x.open(x.first);var v=FutureReserve.measure(x.first);assertFalse(v.opener());
        assertThrows(IllegalArgumentException.class,()->new FutureReserve(v.free(),v.locked(),v.pending(),true).verify(x.first));
    }
    @Test void onlySpendAboveEveryUnopenedBorrowingCeiling(){
        var l=new ExteriorLedger();
        var sites=new ArrayList<Member>();
        for(int i=0;i<12;i++)sites.add(member(i+1,"bastion_other"));
        var pool=l.enroll(CASTLE,sites,Mode.SETTLE);
        var first=pool.entries.get(0);
        ExteriorCompatTest.open(l,first,true,List.of());
        var q=FutureReserve.measure(first);
        assertEquals(11,q.pending().size());assertEquals(0,q.available());
        assertEquals(first.share.base36(),q.free());assertTrue(q.locked()>q.free());
        assertThrows(IllegalArgumentException.class,()->new FutureReserve(q.free(),0,q.pending()).verify(first));
        for(int i=1;i<sites.size();i++)ExteriorCompatTest.open(l,pool.entries.get(i),true,List.of());
        assertDoesNotThrow(()->q.verify(first)); // previous grant does not change
        var last=FutureReserve.measure(first);assertEquals(0,last.locked());
        assertEquals(pool.limits.cap36(),last.available());
    }
    @Test void damageAndVersionSkewRefuseReload(){
        var x=new BuildingIntegrityTest();x.d.scale=x.first.scale=x.second.scale=3;
        x.open(x.first);var req=x.grant(x.first,"first",x.me,80);
        assertEquals(324,req.room());x.ledger.end(x.first,req,2);
        var r=x.first.supplements.values().iterator().next().reserve();
        assertEquals(0,r.locked());assertEquals(List.of(1),r.pending());
        var data=x.ledger.save(new CompoundTag());assertEquals(6,data.getInt("Version"));
        var j=x.journal.save(new CompoundTag());assertEquals(4,j.getInt("Version"));
        var live=DiscoveryJournal.load(j).unfinished();live.reconcile(ExteriorLedger.load(data));
        for(var key:List.of("GuardedCount","Version","Scale","Reserve","Pending","Free","Locked")){
            var n=data.copy();var entry=n.getList("Entries",10).getCompound(0);
            var q=entry.getList("Shared",10).getCompound(0);
            switch(key){
                case "Scale"->entry.putInt(key,2);
                case "Reserve"->q.remove(key);
                case "Pending"->q.getCompound("Reserve").putIntArray(key,new int[]{});
                case "Free"->q.getCompound("Reserve").putInt(key,0);
                case "Locked"->q.getCompound("Reserve").putInt(key,1);
                default->n.remove(key);
            }
            assertThrows(IllegalArgumentException.class,()->ExteriorLedger.load(n),key);
        }
        j.putInt("Version",3);assertThrows(IllegalArgumentException.class,()->DiscoveryJournal.load(j));
    }
    @Test void mixedGradesProtectTreasureEvenForDelayedRequests(){
        var l=new ExteriorLedger();var p=l.enroll(CASTLE,members,Mode.SETTLE);
        var entry=p.entries.get(0);ExteriorCompatTest.open(l,entry,true,List.of());
        var a=FutureReserve.measure(entry);assertTrue(a.locked()>0);
        var treasure=p.entries.get(1);ExteriorCompatTest.open(l,treasure,true,List.of());
        var b=FutureReserve.measure(entry);
        assertTrue(b.locked()<a.locked());assertEquals(List.of(2),b.pending());
        assertThrows(IllegalArgumentException.class,()->new FutureReserve(b.free(),b.locked(),List.of(0)).verify(entry));
        assertThrows(IllegalArgumentException.class,()->new FutureReserve(b.free(),b.locked(),List.of(2,2)).verify(entry));
    }
}
