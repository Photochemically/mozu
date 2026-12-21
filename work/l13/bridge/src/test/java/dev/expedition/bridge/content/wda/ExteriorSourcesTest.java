package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.CityReward;
import dev.expedition.bridge.domain.ExteriorBudget;
import dev.expedition.bridge.domain.ExteriorStructure;
import dev.expedition.bridge.domain.ExteriorStructure.*;
import dev.expedition.bridge.content.wda.ExteriorLedger.*;
import net.minecraft.nbt.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.content.wda.BuildingPoolTest.*;
import static dev.expedition.bridge.content.wda.BuildingLoadTest.*;
import static dev.expedition.bridge.domain.CityReward.*;

class ExteriorSourcesTest {
    static final String END=C+"end_city_treasure", WORLD="minecraft:overworld";
    static final Row STAR=new Row(DUST,4,720,Source.BASE,-1,0);
    static final Row IRON=new Row("minecraft:iron_ingot",3,144,Source.BASE,-1,0);
    static final Row STONE=new Row("minecraft:heart_of_the_sea",1,576,Source.BASE,-1,0);
    static BitSet subset(int... indices){var s=new BitSet();for(int i:indices)s.set(i);return s;}
    static Result decide(Risk r,int amount,List<Row> rows,Window w){
        return ExteriorStructure.decide(r,amount,Math.min(r.dynamic36(),amount),rows,w,Set.of());
    }

    @Test void directAndIndirectTablesAreNotInterchangeable(){
        assertEquals(V+"end_city_treasure",child(END));
        assertEquals("",child(V+"end_city_treasure"));
        assertEquals("",child(C+"stronghold_library"));
        assertEquals("",child("foreign:"+END));
        assertFalse(personal(END,true,FRUIT));assertFalse(personal(END,true,EYE));
        assertFalse(personal(V+"abandoned_mineshaft",true,FRUIT));
        assertTrue(personal(V+"end_city_treasure",true,FRUIT));
        assertTrue(personal(V+"abandoned_mineshaft",true,BOTTLE));
        assertFalse(personal(V+"abandoned_mineshaft",false,BOTTLE));
    }
    @Test void cityCapsUseTotalsAcrossStacksAndIgnoreOtherPools(){
        var rows=List.of(STAR,STAR,IRON,GEM);
        for(int floor:new int[]{0,-1,3}){
            var r=ExteriorStructure.city(END,floor);
            var window=plan(END,r,r.limit36(),rows,subset(0,1));
            var p=decide(r,r.limit36(),rows,window);
            assertEquals(8,window.dust());
            assertEquals(floor==0?1:2,p.plan().keep()[0]);assertEquals(0,p.plan().keep()[1]);
            assertEquals(3,p.plan().keep()[2]);assertEquals(1,p.plan().keep()[3]);
            assertEquals(8-p.plan().keep()[0],p.plan().removed());
            assertEquals(window.raw36(),8*720);
        }
    }
    @Test void identicalSuppliesAndTheChildAreDistinguishedByPosition(){
        var r=ExteriorStructure.city(C+"buried_treasure",0);
        var rows=List.of(GOLD,IRON,IRON,STONE);
        var window=plan(C+"buried_treasure",r,1600,rows,subset(0,1,3));
        var result=decide(r,1600,rows,window).plan();
        assertEquals(3,result.keep()[2]);assertEquals(1,result.keep()[3]);
        assertTrue(result.kept36()-432<=window.limit36());
        assertEquals(result.kept36(),576+432+216*result.keep()[0]+144*result.keep()[1]);
        assertThrows(IllegalArgumentException.class,()->plan(END,r,500,List.of(GEM),subset(0)));
    }
    @Test void highTreasurePriceDoesNotConsumeEveryOtherSite(){
        var r=ExteriorStructure.city(END,0);
        var rows=List.of(STONE,GOLD);
        var w=plan(END,r,100,rows,subset(0,1));
        var p=decide(r,100,rows,w);
        assertEquals(576,w.limit36());assertEquals(576,p.plan().exempt36());
        assertEquals(576,p.plan().kept36());assertEquals(64,p.plan().removed());
    }
    @Test void personalOfferSurvivesBudgetAndComesBeforeOrdinaryItemsOnOverflow(){
        var p=ExteriorBudget.plan(new ExteriorBudget.Rule("test",1),
                List.of(new ExteriorBudget.Line(BOTTLE,144,2),new ExteriorBudget.Line("a",50,1)),null,Set.of(BOTTLE));
        assertArrayEquals(new int[]{2,0},p.keep());assertEquals(288,p.exempt36());
        var rows=new ArrayList<>(List.of("b",BOTTLE,"a",EYE,FRUIT));
        var copy=List.copyOf(rows);var protect=Set.of(BOTTLE,EYE,FRUIT);
        overflow(rows,1,false,protect,s->s);assertEquals(copy,rows);
        overflow(rows,5,true,protect,s->s);assertEquals(copy,rows);
        overflow(rows,0,true,protect,s->s);assertEquals(copy,rows);
        overflow(rows,2,true,protect,s->s);assertEquals(List.of(FRUIT,EYE,BOTTLE,"b","a"),rows);
    }
    @Test void netChangesAreNotConfusedWithTheRawInjectedPools(){
        var d=RawLoot.Delta.of(Map.of(BOTTLE,2,"silentgear:crimson_steel_dust",3,"a",2),
                Map.of(EYE,1,FRUIT,1,"silentgear:crimson_steel_dust",3,"a",1,"b",2));
        assertEquals(new RawLoot.Delta(4,3,1,1,2),d);
    }
    @Test void onlyOneDirectChildCanClaimASplitInterval(){
        String target=child(END);var seq=new RawLoot.Segment(END,target);
        seq.enter(END,0);seq.enter("bonus",0);seq.enter(target,0);seq.leave(target,3);seq.leave("bonus",3);
        assertFalse(seq.valid(3));
        seq.enter(target,3);seq.enter("inner",4);seq.leave("inner",5);seq.leave(target,6);seq.leave(END,9);
        assertTrue(seq.valid(9));assertEquals(3,seq.start);assertEquals(6,seq.end);
        assertFalse(seq.valid(4));
        seq.enter(END,9);seq.enter(target,9);seq.leave(target,10);seq.leave(END,10);
        assertFalse(seq.valid(10));
    }
    @Test void unconfirmedChildDoesNotInventAReduction(){
        var r=ExteriorStructure.city(END,0);
        var w=plan(END,r,r.limit36(),List.of(STAR),null);
        assertSame(Window.NONE,w);assertEquals(4,decide(r,r.limit36(),List.of(STAR),w).plan().keep()[0]);
    }
    @Test void receiptRoundTripDistinguishesObservedProposalAndActual(){
        for(var mode:Mode.values()){
            var l=new ExteriorLedger();var g=l.enroll(CITY,List.of(city(0,0)),mode);var e=g.entries.get(0);
            var a=g.available(e);var rows=List.of(STAR,IRON);var m=subset(0);
            var w=plan(END,e.risk,a.total(),rows,m);var result=decide(e.risk,a.total(),rows,w);
            assertTrue(l.hold(e.site,e.ticket,a,result,0,true));
            e.sources=SourceReceipt.capture(WORLD,true,new RawLoot.Delta(0,0,0,0,0),w,m,rows,Set.of(),result.plan().keep());
            var held=restart(l).get("b:0").report().getAsJsonObject("sources");
            assertEquals("VERIFIED",held.get("child").getAsString());assertFalse(held.has("paidDust"));
            assertEquals(1,held.get("keptDust").getAsInt());
            int n=mode==Mode.SURVEY?4:1;
            e.sources.delivered(mode,0,n);l.finish(e,e.held());
            assertEquals(e.report(),restart(l).get("b:0").report());
            var saved=l.save(new CompoundTag());
            saved.getList("Entries",10).getCompound(0).getCompound("Sources").putIntArray("Delivered",new int[]{0,5});
            assertThrows(IllegalArgumentException.class,()->ExteriorLedger.load(saved));
        }
    }
    @Test void containerTicketLocksOnlyUntilPhysicalUnpack(){
        var n=new CompoundTag();var data=new CompoundTag();n.putString("LootTable",END);
        n.put("ForgeData",data);assertFalse(Cargo.locked(n));
        for(String key:List.of(ExteriorLedger.MARK,GemLedger.MARK,TechClaim.KEY,TechClaim.MONASTERY)){
            data.putUUID(key,UUID.randomUUID());assertTrue(Cargo.locked(n));
            n.remove("LootTable");assertFalse(Cargo.locked(n));n.putString("LootTable",END);data.remove(key);
        }
    }
    @Test void cartCanUseOnlyItsOriginalAccountAndOnlyOnce(){
        var l=new ExteriorLedger();var s=new Site(WORLD,"c:"+UUID.randomUUID(),"cart",V+"abandoned_mineshaft",735);
        var e=l.arm(s,Mode.SETTLE);var moved=new Site(N,s.key(),"cart",s.table(),s.seed());
        assertEquals(s,Cargo.match(l,WORLD,moved,e.ticket).site());
        assertNull(Cargo.match(l,N,moved,e.ticket));
        assertNull(Cargo.match(l,WORLD,moved,UUID.randomUUID()));
        assertNull(Cargo.match(l,WORLD,new Site(N,s.key(),"cart",s.table(),734),e.ticket));
        assertNull(Cargo.match(l,WORLD,new Site("other:world",s.key(),"cart",s.table(),735),e.ticket));
        assertTrue(l.hold(s,e.ticket,ExteriorBudget.plan(s.rule(),List.of()),false));
        e.sources=SourceReceipt.capture(N,false,null,Window.NONE,subset(),List.of(),Set.of(),new int[0]);
        assertNull(Cargo.match(l,WORLD,moved,e.ticket));
        e.sources.delivered(Mode.SETTLE,0,0);l.finish(e,0);
        var saved=restart(l);assertNull(Cargo.match(saved,WORLD,moved,e.ticket));
        assertEquals(N,saved.get(s.key()).sources.openedIn);
    }
    @Test void corruptChildAllowanceCannotIncreaseTheStoredSiteLimit(){
        var ledger=new ExteriorLedger();var pool=ledger.enroll(CITY,List.of(city(1,0)),Mode.SURVEY);
        var e=pool.entries.get(0);var rows=List.of(STAR);var a=pool.available(e);var high=subset(0);
        var w=plan(END,e.risk,a.total(),rows,high);var r=decide(e.risk,a.total(),rows,w);
        assertTrue(ledger.hold(e.site,e.ticket,a,r,0,true));
        e.sources=SourceReceipt.capture(WORLD,true,new RawLoot.Delta(0,0,0,0,0),w,high,rows,Set.of(),r.plan().keep());
        var n=ledger.save(new CompoundTag());var record=n.getList("Entries",10).getCompound(0).getCompound("Sources");
        var values=record.getIntArray("Amounts");values[8]++;record.putIntArray("Amounts",values);
        assertThrows(IllegalArgumentException.class,()->ExteriorLedger.load(n));
    }
    @Test void cancellationNeedsTheCompleteOriginalFleetEvenAfterMoving(){
        var l=new ExteriorLedger();
        var carts=List.of("c:a","c:b").stream().map(key->new Member(new Site(WORLD,key,"cart",V+"abandoned_mineshaft",4),0)).toList();
        var pool=l.enroll("vanilla/minecraft:mineshaft/1/2",carts,Mode.SETTLE);
        var a=pool.entries.get(0);var b=pool.entries.get(1);
        var first=Cargo.match(l,WORLD,a.site,a.ticket);
        var second=Cargo.match(l,WORLD,new Site(N,b.site.key(),"cart",b.site.table(),4),b.ticket);
        assertTrue(Cargo.coherent(pool,List.of(second,first)));
        assertFalse(Cargo.coherent(pool,List.of(first)));
        assertFalse(Cargo.coherent(pool,List.of(first,first)));
        assertFalse(Cargo.coherent(pool,Arrays.asList(first,null)));
        open(l,b,List.of(IRON));
        assertFalse(Cargo.coherent(pool,List.of(first,second)));
        assertThrows(IllegalStateException.class,()->l.withdraw(pool));
    }
    @Test void signedStationaryBoxCannotUseSameCoordinatesInAnotherDimension(){
        var l=new ExteriorLedger();var s=member(2,"bastion_other").site();
        var e=l.arm(s,Mode.SURVEY);
        assertNull(Cargo.match(l,N,new Site(WORLD,s.key(),"chest",s.table(),s.seed()),e.ticket));
        assertNotNull(Cargo.match(l,N,s,e.ticket));
    }
}
