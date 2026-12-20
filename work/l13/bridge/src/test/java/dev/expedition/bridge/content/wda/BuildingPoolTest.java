package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.ExteriorStructure;
import dev.expedition.bridge.domain.ExteriorStructure.*;
import dev.expedition.bridge.content.wda.ExteriorLedger.*;
import net.minecraft.nbt.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class BuildingPoolTest {
    static final String CASTLE="vanilla/minecraft:bastion_remnant/-1/4", N="minecraft:the_nether";
    static final String V="minecraft:chests/",C="expedition:city_wrappers/minecraft/chests/";
    static Member member(int i,String table){return new Member(new Site(N,"b:"+i,"chest",V+table,i),0);}
    static final List<Member> members=List.of(member(1,"bastion_other"),member(2,"bastion_treasure"),member(3,"bastion_other"));
    static final Row GOLD=new Row("minecraft:gold_ingot",64,216,Source.BASE,-1,0);
    static final Row AFFIX=new Row("minecraft:iron_sword",1,360,Source.CONVERSION,4,1080);
    static final Row EXTRA=new Row("test:extra",1,0,Source.EXTRA,3,800);
    static final Row GEM=new Row("apotheosis:gem",1,0,Source.GEM,1,216);
    static ExteriorLedger restart(ExteriorLedger ledger){return ExteriorLedger.load(ledger.save(new CompoundTag()));}
    static Result open(ExteriorLedger ledger,Entry e,List<Row> rows) {
        var a=e.pool.available(e);
        var p=ExteriorStructure.decide(e.risk,a.total(),a.dynamic(),rows);
        assertTrue(ledger.hold(e.site,e.ticket,a,p,0,false));return p;
    }
    @Test void cityWrapperCannotInheritEndOrVaultDifficulty() {
        assertEquals(2,ExteriorStructure.city(C+"end_city_treasure",0).grade());
        assertEquals(3,ExteriorStructure.city(C+"end_city_treasure",-1).grade());
        assertEquals(3,ExteriorStructure.city(C+"village/village_fisher",3).grade());
        assertEquals(5,ExteriorStructure.vanilla(V+"end_city_treasure").grade());
        assertNull(ExteriorStructure.city(V+"end_city_treasure",0));
        assertNull(ExteriorStructure.vanilla(V+"simple_dungeon"));
        assertNull(ExteriorStructure.vanilla(V+"village/fake"));
    }
    @Test void multiChunkCityUsesCanonicalNegativeOriginAndDisallowsInconsistentOffsets() {
        var a=Footprint.city("city:home",-1,3,1,0,2,2);
        assertEquals(a,Footprint.city("city:home",-2,4,0,1,2,2));
        assertNotEquals(a,Footprint.city("city:home",-1,3,0,0,2,2));
        assertThrows(IllegalArgumentException.class,()->Footprint.city("city:home",1,1,2,0,2,2));
    }
    @Test void wholeGroupRegistrationIsAtomicAndNeverReopensThroughOneMember() {
        var l=new ExteriorLedger();
        assertThrows(IllegalArgumentException.class,()->l.enroll(CASTLE,List.of(members.get(0),members.get(0)),Mode.SURVEY));
        assertThrows(IllegalArgumentException.class,()->l.enroll(CASTLE,List.of(member(5,"nether_bridge")),Mode.SETTLE));
        assertNull(l.get("b:1"));
        var g=l.enroll(CASTLE,members,Mode.SETTLE);var e=g.entries.get(0);
        assertThrows(IllegalStateException.class,()->l.cancel(e.site,e.ticket));
        assertThrows(IllegalArgumentException.class,()->l.enroll(CASTLE,List.of(member(7,"bastion_other")),Mode.SURVEY));
        l.withdraw(g);assertNull(l.get("b:1"));
    }
    @Test void lateTreasureKeepsItsShareAndUnusedEarlyAmountsCanBeBorrowed() {
        var l=new ExteriorLedger();var group=l.enroll(CASTLE,members,Mode.SETTLE);
        var first=group.entries.get(0);var late=group.entries.get(1);
        assertEquals(late.share.base36(),group.available(late).total());
        var p=open(l,first,List.of(GOLD));assertTrue(p.plan().kept36()<=first.share.base36());
        l.finish(first,0);
        var next=restart(l);var saved=next.get(late.site.key());
        assertTrue(saved.pool.available(saved).total()>saved.share.base36());
        assertTrue(saved.pool.available(saved).total()<=saved.risk.limit36());
        assertThrows(IllegalStateException.class,()->next.withdraw(saved.pool));
    }
    @Test void highRarityConversionRestoresBaseButExtraDropCanBeDeniedIndependently() {
        var r=ExteriorStructure.city(C+"end_city_treasure",0);
        var plan=ExteriorStructure.decide(r,r.limit36(),r.dynamic36(),List.of(AFFIX,EXTRA,GEM));
        assertEquals(1,plan.downgraded());assertEquals(1,plan.refused());
        assertArrayEquals(new int[]{1,0,1},plan.plan().keep());
        assertEquals(360+216,plan.plan().kept36());assertEquals(216,plan.granted36());
        assertEquals(4,ExteriorStructure.rank("apotheosis:mythic"));assertEquals(-1,ExteriorStructure.rank("third:mythic"));
        assertEquals(4,ExteriorStructure.vanilla(V+"bastion_treasure").maxRank());
    }
    @Test void interruptionLeavesOneHoldAndSurveyUsesPlannedRatherThanUnboundedActual() {
        for(var mode:Mode.values()) {
            var l=new ExteriorLedger();var g=l.enroll(CASTLE,members,mode);var e=g.entries.get(0);
            var plan=open(l,e,List.of(AFFIX,EXTRA,GEM));
            var re=restart(l);var same=re.get(e.site.key());
            assertFalse(same.ready(e.site,e.ticket));assertFalse(same.report().has("paid36"));
            assertTrue(same.report().getAsJsonObject("building").has("asked36"));
            l.finish(e,e.held(),mode==Mode.SETTLE?plan.granted36():plan.asked36());
            assertTrue(plan.asked36()>plan.granted36());
            assertEquals(mode==Mode.SETTLE?plan.granted36():plan.asked36(),e.paidBonus);
            var saved=restart(l);assertEquals(e.report(),saved.get(e.site.key()).report());
            assertThrows(IllegalStateException.class,()->l.finish(e,0));
        }
    }
    @Test void lostMemberOrChangedShareCannotRecalculateANewBudget() {
        var l=new ExteriorLedger();l.enroll(CASTLE,members,Mode.SETTLE);
        var root=l.save(new CompoundTag());
        root.getList("Entries",10).remove(2);
        assertThrows(IllegalArgumentException.class,()->ExteriorLedger.load(root));
    }
}
