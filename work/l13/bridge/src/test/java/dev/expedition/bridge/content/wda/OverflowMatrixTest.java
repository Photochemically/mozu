package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.ExteriorStructure.*;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.content.wda.ExteriorLedger.*;
import static dev.expedition.bridge.content.wda.BuildingPoolTest.restart;
import static dev.expedition.bridge.content.wda.ParcelTransferTest.*;
import static dev.expedition.bridge.content.wda.ParcelTransfer.Outcome.*;
import static dev.expedition.bridge.content.wda.PersonalParcelTest.OWNER;
import static dev.expedition.bridge.domain.CityReward.BOTTLE;

class OverflowMatrixTest {
    private static final String BREAD="minecraft:bread";
    private static final List<String> BASE=List.of(BREAD,BOTTLE,BOTTLE);
    private static Entry fill(ExteriorLedger l,UUID owner,Mode mode,int free){
        var site=new Site("minecraft:overworld","b:"+l.entries().size(),"chest",RoomOrigin.ROOT,49731861L);
        var e=l.arm(site,mode);
        var rows=new ArrayList<Row>();
        var originals=new ArrayList<CompoundTag>();
        var protect=new HashSet<String>();
        for(String id:BASE){
            var tag=new CompoundTag();
            tag.putInt("expedition_overflow_test",originals.isEmpty()?3:originals.size());
            var stack=new CompoundTag();stack.putString("id",id);stack.putByte("Count",(byte)1);stack.put("tag",tag);
            originals.add(stack);
            int price=Math.max(ExteriorBudget.price(id),GoodsFill.quote(5,id,tag,true,k->false).price());
            rows.add(new Row(id,1,Math.max(price,EngineerLoot.price(site.table(),id)),Source.BASE,-1,0));
            if(CityReward.personal(site.table(),true,id))protect.add(id);
        }
        var plan=ExteriorBudget.plan(site.rule(),rows.stream().map(r->new ExteriorBudget.Line(r.id(),r.base36(),1)).toList(),
                null,EngineerLoot.protectedIds(site.table(),protect));
        assertEquals(324,plan.raw36());assertEquals(288,plan.exempt36());assertArrayEquals(new int[]{1,1,1},plan.keep());
        assertTrue(l.hold(site,e.ticket,plan,true));
        e.sources=SourceReceipt.capture(site.host(),false,null,CityReward.Window.NONE,new BitSet(),rows,protect,plan.keep());
        CityReward.overflow(originals,free,mode==Mode.SETTLE,protect,s->s.getString("id"));
        int paid=0,personal=0;
        var payload=new ListTag();
        for(int i=0;i<originals.size();i++){
            var stack=originals.get(i);
            boolean reward=protect.contains(stack.getString("id"));
            if(i<free){
                paid+=reward?144:36;
                if(reward)personal++;
            }else if(reward && mode==Mode.SETTLE)payload.add(stack);
        }
        e.sources.delivered(mode,personal,0);
        l.finish(e,paid,0,payload.isEmpty()?null:PersonalParcel.reserve(owner,site.table(),payload,payload.size(),144*payload.size()));
        return e;
    }
    @Test void taggedRewardsAndUntouchedSurveySurviveStandaloneLedgerRoundTrip(){
        var l=new ExteriorLedger();
        fill(l,OWNER,Mode.SETTLE,0);fill(l,OTHER,Mode.SETTLE,1);
        fill(l,OTHER,Mode.SETTLE,3);fill(l,OWNER,Mode.SURVEY,0);
        var entries=new ArrayList<>(restart(l).entries());
        assertEquals(4,entries.size());
        for(int i=0;i<4;i++){
            var e=entries.get(i);var snapshot=e.report();
            assertEquals(List.of(0,144,324,0).get(i).intValue(),snapshot.get("paid36").getAsInt());
            assertEquals(List.of(288,144,0,0).get(i).intValue(),e.parcel==null?0:e.parcel.debit);
            assertEquals(List.of(2,1,0,2).get(i).intValue(),e.sources.missingPersonal());
            assertFalse(snapshot.toString().contains("expedition_overflow_test"));
        }
    }
    @Test void sameWorldDistinctTicketsAndConcurrentOwnersRemainIndependent(){
        var a=new Actor(OWNER);var b=new Actor(OTHER);
        var ledger=new ExteriorLedger();var x=fill(ledger,a.id,Mode.SETTLE,0);var y=fill(ledger,b.id,Mode.SETTLE,0);
        int beforeX=x.headroom(),beforeY=y.headroom();
        assertEquals(DENIED,ParcelTransfer.collect(ledger,x,b.bag()));
        assertEquals(DENIED,ParcelTransfer.collect(ledger,y,a.bag()));
        a.write=(i,item)->{
            if(i==0)assertEquals(PAID,ParcelTransfer.collect(ledger,y,b.bag()));
            a.inventory.set(i,item);
        };
        assertEquals(PAID,ParcelTransfer.collect(ledger,x,a.bag()));
        assertNotEquals(a.inventory.get(0),a.inventory.get(1));
        assertEquals(a.inventory,b.inventory);
        assertEquals(beforeX,x.headroom());assertEquals(beforeY,y.headroom());
        var saved=restart(ledger);
        assertEquals(CLOSED,ParcelTransfer.collect(saved,saved.get("b:1"),b.bag()));
        assertEquals(0,ExteriorRecovery.stamp(a.data,y.ticket));assertEquals(0,ExteriorRecovery.stamp(b.data,x.ticket));
    }
    @Test void ownerPagesOmitForeignAndCompletedTicketsBeforeCounting(){
        var ledger=new ExteriorLedger();
        var foreign=fill(ledger,OTHER,Mode.SETTLE,0);var first=fill(ledger,OWNER,Mode.SETTLE,0);
        for(int i=0;i<12;i++)fill(ledger,OWNER,Mode.SETTLE,0);
        var all=ledger.entries();
        var page=ExteriorRecovery.mine(all,OWNER,1);
        assertTrue(page.contains("1/2") && page.contains(first.label()) && !page.contains(foreign.label()));
        assertTrue(ExteriorRecovery.mine(all,OWNER,2).contains(ledger.get("b:13").label()));
        assertThrows(IllegalArgumentException.class,()->ExteriorRecovery.mine(all,OTHER,2));
        assertEquals(PAID,ParcelTransfer.collect(ledger,first,new Actor(OWNER).bag()));
        var now=ExteriorRecovery.mine(all,OWNER,1);
        assertTrue(now.contains("1/1") && !now.contains(first.label()) && !now.contains(foreign.label()));
    }
}
