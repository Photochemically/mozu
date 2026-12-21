package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.content.wda.ExteriorLedger.*;
import dev.expedition.bridge.content.wda.RoomOrigin.*;
import dev.expedition.bridge.content.wda.LateEvidence.Stack;
import dev.expedition.bridge.content.wda.LateEvidence.Status;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.ExteriorStructure.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.content.wda.BuildingPoolTest.restart;
import static dev.expedition.bridge.content.wda.LateEvidence.*;

class ExteriorCompatTest {
    static final String WORLD="minecraft:overworld",VILLAGE="vanilla/minecraft:village_plains/1/-3";
    static final BlockPos center=new BlockPos(-16,-36,15),a=center.offset(-3,0,1),b=center.offset(3,0,3);
    static final Proof proof=new Proof(center,List.of(new Stamp(a,1),new Stamp(b,2)));
    static Member box(BlockPos p,long seed){return new Member(new Site(WORLD,"b:"+p.asLong(),"chest",RoomOrigin.ROOT,seed),0);}
    static Member crate(int n){return new Member(new Site(WORLD,"b:"+n,"crate",EngineerLoot.ROOT,91),0);}
    static List<Member> room(){return List.of(box(a,1),box(b,2));}
    static Pool start(ExteriorLedger ledger,Mode mode){return ledger.enroll(proof.group(),room(),mode);}
    static void open(ExteriorLedger l,Entry e,boolean player,List<Row> items){
        var room=e.pool.available(e);
        var p=ExteriorStructure.decide(e.risk,room.total(),room.dynamic(),items);
        assertTrue(l.hold(e.site,e.ticket,room,p,0,player));l.finish(e,e.held());
        assertEquals(player,l.beginMenu(e,true));
    }
    static Stack<String> stack(String id,int count){return new Stack<>(id,count,144);}
    static LateEvidence add(int n,int cap){return diff(List.of(),List.of(stack("iron",n)),Objects::equals,cap);}
    @Test void exactOriginAndBothSeedsSurviveAChunkBoundary(){
        var p=RoomOrigin.decode(proof.save());assertEquals(proof,p);
        assertTrue(p.owns(box(a,1).site()));assertTrue(p.owns(box(b,2).site()));
        assertFalse(p.owns(box(a,2).site()));assertFalse(p.owns(box(center.offset(1,0,0),1).site()));
        assertEquals("room/minecraft:monster_room/-16/15/-36",p.group());
    }
    @Test void emptyDuplicateMisplacedOrPartialProofRejected(){
        for(var bad:List.of(center,center.above(),center.offset(-4,0,0),center.offset(0,0,4)))
            assertThrows(IllegalArgumentException.class,()->new Proof(center,List.of(new Stamp(bad,2))));
        assertThrows(IllegalArgumentException.class,()->new Proof(center,List.of()));
        assertThrows(IllegalArgumentException.class,()->new Proof(center,List.of(new Stamp(a,1),new Stamp(a,2))));
        var t=proof.save();t.putLongArray("Seeds",new long[]{1});
        assertThrows(IllegalArgumentException.class,()->RoomOrigin.decode(t));
        t.remove("Origin");assertThrows(IllegalArgumentException.class,()->RoomOrigin.decode(t));
    }
    @Test void roomAccountNeverUsesOtherLevelOrTableOrThreeSites(){
        var ledger=new ExteriorLedger();var rows=new ArrayList<>(room());rows.add(box(center.north(),3));
        assertThrows(IllegalArgumentException.class,()->ledger.enroll(proof.group(),rows,Mode.SETTLE));
        assertNull(ledger.get(rows.get(0).site().key()));
        for(var wrong:List.of(crate(1),box(center,1),new Member(box(b,2).site(),1),
                new Member(new Site(WORLD,"b:"+a.asLong(),"chest","minecraft:chests/end_city_treasure",1),0)))
            assertThrows(IllegalArgumentException.class,()->ledger.enroll(proof.group(),List.of(wrong),Mode.SETTLE));
        assertThrows(IllegalArgumentException.class,()->ledger.enroll(proof.group()+"/0",room(),Mode.SETTLE));
    }
    @Test void dungeonMembershipRestoresOneTwoAndNeverCityTier(){
        for(int n:new int[]{1,2}){
            var ledger=new ExteriorLedger();var pool=ledger.enroll(proof.group(),room().subList(0,n),Mode.SURVEY);
            assertEquals(n==1?3024:5594,pool.limits.cap36());assertEquals(2,pool.entries.get(0).risk.grade());
            assertEquals("room",restart(ledger).pools.get(proof.group()).entries.get(0).risk.family());
        }
    }
    @Test void engineeringOnlyUsesItsOwnTableAndExactBlockPair(){
        assertEquals("crate",EngineerLoot.kind(EngineerLoot.CLASS,"immersiveengineering:crate"));
        assertEquals("reinforced",EngineerLoot.kind(EngineerLoot.CLASS,"immersiveengineering:reinforced_crate"));
        assertEquals("unsupported",EngineerLoot.kind("another","immersiveengineering:crate"));
        assertEquals("unsupported",EngineerLoot.kind(EngineerLoot.CLASS,"minecraft:chest"));
        for(String k:List.of("crate","reinforced")){
            assertEquals(2016,EngineerLoot.rule(WORLD,EngineerLoot.ROOT,k).cap36());
            assertNull(EngineerLoot.rule("minecraft:the_end",EngineerLoot.ROOT,k));
            assertNull(EngineerLoot.rule(WORLD,RoomOrigin.ROOT,k));
        }
        for(String k:List.of("unsupported","cart","barrel","chest"))
            assertNull(EngineerLoot.rule(WORLD,EngineerLoot.ROOT,k));
    }
    @Test void villageKeepsAnEngineeringCrateInTheSameAccount(){
        var l=new ExteriorLedger();
        var vanilla=new Member(new Site(WORLD,"b:1","chest","minecraft:chests/village/village_plains_house",9),0);
        var p=l.enroll(VILLAGE,List.of(vanilla,crate(2)),Mode.SETTLE);
        assertEquals(p.entries.get(0).risk.family(),p.entries.get(1).risk.family());
        assertEquals(2,restart(l).pools.get(VILLAGE).entries.size());
        assertTrue(p.limits.cap36()<p.entries.stream().mapToInt(e->e.risk.limit36()).sum());
        assertEquals(720,EngineerLoot.price(EngineerLoot.ROOT,"immersiveengineering:component_steel"));
        assertEquals(0,EngineerLoot.price(RoomOrigin.ROOT,"immersiveengineering:component_steel"));
    }
    @Test void splitMergeShuffleAndNameChangesAreSeparated(){
        var before=List.of(stack("x",5),stack("b",2),stack("x",1));
        assertEquals(empty(Status.CLEAN),diff(before,List.of(stack("b",2),stack("x",6)),Objects::equals,500));
        var mixed=diff(before,List.of(stack("x",6),stack("b-renamed",2)),Objects::equals,500);
        assertEquals(new LateEvidence(Status.MIXED,2,2,0,288,0),mixed);
        assertEquals(Status.MIXED,diff(before,List.of(),Objects::equals,500).status());
    }
    @Test void overflowAndUnquotedAdditionsRemainVisible(){
        var receipt=diff(List.of(stack("a",1)),List.of(stack("a",4),new Stack<>("?",2,0)),Objects::equals,200);
        assertEquals(new LateEvidence(Status.ADDED,5,0,2,432,200),receipt);
        assertThrows(IllegalArgumentException.class,()->diff(List.of(),Collections.nCopies(28,stack("x",1)),Objects::equals,1));
        assertThrows(IllegalArgumentException.class,()->stack("x",65));
    }
    @Test void lateAwardCannotSpendAnotherBoxOrReopenOnReload(){
        for(var mode:Mode.values()){
            var l=new ExteriorLedger();var p=start(l,mode);var e=p.entries.get(0);var other=p.entries.get(1);
            open(l,e,true,List.of());
            int limit=e.headroom();assertEquals(e.share.base36(),limit);
            l.completeMenu(e,add(64,limit));assertEquals(0,e.headroom());
            assertEquals(other.share.base36(),p.available(other).total());
            assertThrows(IllegalStateException.class,()->l.completeMenu(e,add(1,1)));
            var again=restart(l);var saved=again.get(e.site.key());
            assertEquals(e.report(),saved.report());assertFalse(again.beginMenu(saved,true));
            assertEquals(limit,saved.extraDebit());
        }
    }
    @Test void callbacksMayNestButCannotUseAnObsoleteBalance(){
        var l=new ExteriorLedger();var p=start(l,Mode.SETTLE);var first=p.entries.get(0);var second=p.entries.get(1);
        open(l,first,true,List.of());int stale=first.headroom();
        open(l,second,true,List.of());l.completeMenu(second,add(64,second.headroom()));
        assertTrue(first.headroom()<stale);
        assertThrows(IllegalStateException.class,()->l.completeMenu(first,add(64,stale)));
        l.completeMenu(first,add(64,first.headroom()));assertEquals(p.limits.cap36(),first.extraDebit()+second.extraDebit());
        restart(l);
    }
    @Test void interruptedAndAutomationDoNotReportACleanPlayerOpen(){
        var l=new ExteriorLedger();var p=start(l,Mode.SETTLE);open(l,p.entries.get(0),false,List.of());open(l,p.entries.get(1),true,List.of());
        var entries=restart(l).pools.get(proof.group()).entries;
        assertEquals(Status.NO_PLAYER,entries.get(0).menu.status());assertEquals(Status.OBSERVING,entries.get(1).menu.status());
        assertFalse(l.beginMenu(p.entries.get(1),true));
    }
    @Test void twoHalvesChargeOnlyTheirOwnFreeBalance(){
        var l=new ExteriorLedger();var p=start(l,Mode.SETTLE);
        for(var e:p.entries)open(l,e,true,List.of(ExteriorSourcesTest.IRON));
        for(var e:p.entries){
            int own=e.headroom();l.completeMenu(e,add(64,own));assertEquals(0,e.headroom());
            assertEquals(e.share.base36(),e.extraDebit()+432);
        }
        restart(l);
    }
    @Test void lateStandaloneDebitSurvivesSaveAndRejectsDiscountedCopies(){
        var l=new ExteriorLedger();var e=l.arm(crate(1).site(),Mode.SETTLE);
        var plan=ExteriorBudget.plan(e.site.rule(),List.of());
        assertTrue(l.hold(e.site,e.ticket,plan,true));l.finish(e,0);
        assertTrue(l.beginMenu(e,true));l.completeMenu(e,add(64,e.headroom()));
        assertEquals(2016,restart(l).get(e.site.key()).extraDebit());
        var data=l.save(new CompoundTag());
        data.getList("Entries",10).getCompound(0).getCompound("Menu").putIntArray("Counts",new int[]{64,0,0,9216,1});
        assertThrows(IllegalArgumentException.class,()->ExteriorLedger.load(data));
    }
    @Test void blueprintIsProtectedWithoutClaimingAPlayerGrant(){
        var tool="immersiveengineering:blueprint";
        var rows=List.of(new ExteriorBudget.Line(tool,288,1),new ExteriorBudget.Line("iron",144,1));
        var p=ExteriorBudget.plan(new ExteriorBudget.Rule("engineer",150),rows,null,EngineerLoot.protectedIds(EngineerLoot.ROOT,Set.of()));
        assertArrayEquals(new int[]{1,0},p.keep());assertEquals(288,p.exempt36());
        assertTrue(EngineerLoot.protectedIds(RoomOrigin.ROOT,Set.of()).isEmpty());
    }
    @Test void changedOrUnboundInventoriesDoNotReturnOrSpendCredit(){
        var l=new ExteriorLedger();var p=start(l,Mode.SURVEY);var first=p.entries.get(0);var second=p.entries.get(1);
        open(l,first,true,List.of(ExteriorSourcesTest.IRON));int prior=first.headroom();
        var mixed=diff(List.of(stack("old",1)),List.of(stack("new",3)),Objects::equals,900);
        l.completeMenu(first,mixed);assertEquals(prior,first.headroom());
        open(l,second,true,List.of());l.completeMenu(second,empty(Status.UNBOUND));
        assertTrue(restart(l).get(first.site.key()).summary().contains("menu=MIXED"));
        assertFalse(empty(Status.NO_PLAYER).valid(true,88,0));
        assertFalse(add(1,144).valid(false,144,0));
    }
    @Test void falseMenuDebitsAndMalformedVersionsRejected(){
        var l=new ExteriorLedger();var e=start(l,Mode.SETTLE).entries.get(0);
        open(l,e,true,List.of());l.completeMenu(e,add(1,e.headroom()));
        var n=l.save(new CompoundTag());var m=n.getList("Entries",10).getCompound(0).getCompound("Menu");
        m.putIntArray("Counts",new int[]{1,0,0,144,145});
        assertThrows(IllegalArgumentException.class,()->ExteriorLedger.load(n));
        m.putInt("Version",9);assertThrows(IllegalArgumentException.class,()->LateEvidence.load(m));
    }
}
