package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.BuildingBudget.*;
import dev.expedition.bridge.domain.ExteriorStructure.*;
import dev.expedition.bridge.content.wda.ExteriorLedger.*;
import java.util.*;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static dev.expedition.bridge.content.wda.BuildingPoolTest.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingLoadTest {
    static final String CITY="city/lostcities:office/-17/5";
    static Member city(int i,int floor) {
        return new Member(new Site("minecraft:overworld","b:"+i,"chest",C+"end_city_treasure",i),floor);
    }

    @Test void checkEveryOpeningPrefixIncludingReloadAndReverseOrder() {
        for(int size:new int[]{1,2,4,5,12,13,64,256})for(boolean reverse:new boolean[]{false,true}) {
            var ledger=new ExteriorLedger();
            List<Member> sites=new ArrayList<>();
            for(int i=0;i<size;i++)sites.add(i%5==0?member(i,"bastion_treasure"):member(i,"bastion_other"));
            var g=ledger.enroll(CASTLE,sites,Mode.SETTLE);
            int charged=0,premiums=0,remaining=g.limits.cap36(),dynamic=g.limits.dynamic36();
            for(int i=0;i<size;i++) {
                if(i==size/2){ledger=restart(ledger);g=ledger.pools.get(CASTLE);}
                var e=g.entries.get(reverse?size-i-1:i);
                var a=g.available(e);
                assertTrue(a.total()>=e.share.base36());
                assertTrue(a.dynamic()>=e.share.dynamic36());
                var p=open(ledger,e,i%3==0?List.of(AFFIX,GEM,EXTRA):List.of(GOLD,GEM));
                remaining-=e.share.base36();dynamic-=e.share.dynamic36();
                int lost=i%2==0?p.granted36():0;
                ledger.finish(e,p.plan().kept36()-lost,p.granted36()-lost);
                charged+=p.plan().kept36()-lost;premiums+=p.granted36()-lost;
                assertTrue(charged+remaining<=g.limits.cap36());
                assertTrue(premiums+dynamic<=g.limits.dynamic36());
            }
            assertEquals(0,remaining);assertEquals(0,dynamic);
            assertEquals(size,restart(ledger).pools.get(CASTLE).entries.size());
        }
    }

    @Test void carryIsLimitedForBothTheTotalAndTheBonusChannel() {
        var l=new ExteriorLedger();var pool=l.enroll(CASTLE,members,Mode.SETTLE);
        var a=pool.entries.get(0);var b=pool.entries.get(1);
        var stale=pool.available(b);open(l,a,List.of());l.finish(a,0);
        var room=pool.available(b);
        assertEquals(b.share.base36()+(b.risk.limit36()-b.share.base36())/2,room.total());
        assertEquals(b.share.dynamic36()+(b.risk.dynamic36()-b.share.dynamic36())/2,room.dynamic());
        var stalePlan=dev.expedition.bridge.domain.ExteriorStructure.decide(b.risk,stale.total(),stale.dynamic(),List.of(GEM));
        assertFalse(l.hold(b.site,b.ticket,stale,stalePlan,0,false));
        assertTrue(b.ready(b.site,b.ticket));
        open(l,b,List.of(GEM));
        var root=l.save(new CompoundTag());
        var row=root.getList("Entries",10).getCompound(1);
        int[] data=row.getIntArray("Terms");data[1]++;row.putIntArray("Terms",data);
        assertThrows(IllegalArgumentException.class,()->ExteriorLedger.load(root));
    }

    @Test void protectedMapOverageDoesNotCannibalizeAnotherBox() {
        var l=new ExteriorLedger();var g=l.enroll(CITY,List.of(city(0,0),city(1,3)),Mode.SETTLE);
        var a=g.entries.get(0);var b=g.entries.get(1);
        var p=open(l,a,List.of(new Row("minecraft:filled_map",1,8000,Source.BASE,-1,0),EXTRA));
        assertEquals(8000,p.plan().kept36());assertEquals(0,p.granted36());
        assertEquals(b.share.base36(),g.available(b).total());
        l.finish(a,8000);
        var next=restart(l).get("b:1");
        assertEquals(next.share.base36(),next.pool.available(next).total());
    }

    @Test void identityMustBeUniqueAndUnchangedAndOnlyDeliveredSlotsCount() {
        var item=new String("named");
        assertTrue(ApoTrace.attributable(List.of(item,new String("named")),item,true));
        assertFalse(ApoTrace.attributable(List.of(item,item),item,true));
        assertFalse(ApoTrace.attributable(List.of("named"),item,true));
        assertFalse(ApoTrace.attributable(List.of(item),item,false));
        int[] counts=new int[3];
        var offer=new Offer(Group.BULK,216,0,0,false);
        var rows=List.of(new GoodsFill.Portion<>("a",offer,3),new GoodsFill.Portion<>("b",offer,1),
                new GoodsFill.Portion<>("c",offer,1));
        var usage=GoodsFill.delivered(rows,List.of(new GoodsFill.Slot<>("a",1),new GoodsFill.Slot<>("c",1),
                new GoodsFill.Slot<>("a",1)),String::equals,counts);
        assertArrayEquals(new int[]{2,0,1},counts);
        assertEquals(648,usage.units());
    }

    @Test void physicalFloorsAndRailIdentityCannotLeakAcrossLevels() {
        var a=new CityFootprint.Area(Footprint.city("tower",0,0,0,0,1,1),70,5,2);
        assertEquals(-1,a.floor(64));assertEquals(3,a.floor(89));
        assertEquals(-2,a.floor(63));assertEquals(-1,a.floor(69));assertEquals(0,a.floor(70));
        assertFalse(a.accepts(57));assertTrue(a.accepts(58));assertFalse(a.accepts(106));
        var site=new Site("minecraft:overworld","b:4","chest","lostcities:chests/raildungeonchest",33);
        var rail=new Member(site,-2);
        assertEquals(3,rail.risk("rail/lostcities:rail/0/0/-2").grade());
        assertThrows(IllegalArgumentException.class,()->rail.risk("rail/lostcities:rail/0/0/-3"));
        assertThrows(IllegalArgumentException.class,()->city(0,0).risk(CITY+"/1"));
        assertThrows(IllegalArgumentException.class,()->city(0,0).risk("city/office/-00/5"));
    }

    @Test void nullFromFailedLoadCannotOverwriteAnExistingFile(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir)
            throws java.io.IOException {
        ExteriorLedger.requireNew(dir);
        var file=java.nio.file.Files.createDirectory(dir.resolve("data")).resolve(ExteriorLedger.NAME+".dat");
        java.nio.file.Files.writeString(file,"broken");
        assertThrows(IllegalStateException.class,()->ExteriorLedger.requireNew(dir));
        assertEquals("broken",java.nio.file.Files.readString(file));
    }

    @Test void rejectLostGroupsAndImpossiblePaymentsButKeepOldStandaloneRows() {
        var l=new ExteriorLedger();
        var old=l.arm(member(90,"bastion_other").site(),Mode.SURVEY);
        var n=l.save(new CompoundTag());assertEquals(1,n.getInt("Version"));
        n.putInt("Version",2);assertThrows(IllegalArgumentException.class,()->ExteriorLedger.load(n));
        var g=l.enroll(CASTLE,members,Mode.SETTLE);
        var e=g.entries.get(0);var p=open(l,e,List.of(GEM));assertTrue(p.granted36()>0);
        assertThrows(IllegalStateException.class,()->l.finish(e,e.held(),0));
        l.finish(e,e.held(),p.granted36());
        assertEquals(old.report(),restart(l).get(old.site.key()).report());
        var encoded=l.save(new CompoundTag());
        var row=encoded.getList("Entries",10).getCompound(1);
        int[] costs=row.getIntArray("Terms");costs[5]=0;row.putIntArray("Terms",costs);
        assertThrows(IllegalArgumentException.class,()->ExteriorLedger.load(encoded));
    }
}
