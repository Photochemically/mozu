package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.ExteriorStructure.*;
import net.minecraft.nbt.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.bridge.content.wda.ExteriorLedger.*;

class PriceGapsTest {
    static Row missing(String id,int n){return new Row(id,n,0,Source.BASE,-1,0);}
    @Test void aggregatedCountsTrackUnknownBaseNotDynamicPayments(){
        var rows=List.of(missing("mod:unknown",3),missing("mod:unknown",1),
                new Row("mod:converted",1,0,Source.CONVERSION,0,72),
                new Row("minecraft:shield",1,0,Source.EXTRA,0,270),
                new Row("apotheosis:gem",1,0,Source.GEM,0,144));
        var result=ExteriorStructure.decide(new Risk("village",1,1584),1584,100,rows);
        var detail=PriceGaps.capture(rows,result.plan().unknown());
        assertEquals(Map.of("mod:unknown",4,"mod:converted",1),detail.items());
        assertEquals(0,detail.remainder());assertEquals(5,detail.size());
        assertNull(PriceGaps.capture(List.of(),0));
    }
    @Test void stableBoundedBreakdownOmitsOversizeIdsAndPreservesTheTotal(){
        var rows=new ArrayList<Row>();
        for(int i=1;i<=18;i++)rows.add(missing("test:item_"+i,i));
        rows.add(missing("test:"+"x".repeat(130),4));
        var result=PriceGaps.capture(rows,175);
        assertEquals(16,result.items().size());assertEquals(7,result.remainder());
        assertFalse(result.items().containsKey("test:item_2"));
        Collections.reverse(rows);assertEquals(result,PriceGaps.capture(rows,175));
        assertEquals(result,PriceGaps.load(result.save(),175));
        assertThrows(IllegalArgumentException.class,()->PriceGaps.load(result.save(),174));
        var bad=result.save();bad.putString("Remainder","7");
        assertThrows(IllegalArgumentException.class,()->PriceGaps.load(bad,175));
        assertThrows(IllegalArgumentException.class,()->new PriceGaps(Map.of("not an id",1),0));
    }
    @Test void nonzeroOldCountsStayAnonymousAndNewBreakdownsSurviveRestart(){
        var ledger=new ExteriorLedger();
        var site=new Site("minecraft:overworld","b:84","chest",FieldPriceTest.HOUSE,4121);
        var entry=ledger.arm(site,Mode.SETTLE);
        var plan=ExteriorBudget.plan(site.rule(),List.of(new ExteriorBudget.Line("mod:free",0,3)));
        assertTrue(ledger.hold(site,entry.ticket,plan,true));
        entry.priceGaps=PriceGaps.capture(List.of(missing("mod:free",3)),plan.unknown());
        ledger.finish(entry,0);
        var saved=ledger.save(new CompoundTag());
        var after=ExteriorLedger.load(saved.copy()).get(site.key());
        assertEquals(entry.priceGaps,after.priceGaps);
        assertEquals(3,after.report().getAsJsonObject("priceGaps").getAsJsonObject("items").get("mod:free").getAsInt());
        saved.getList("Entries",Tag.TAG_COMPOUND).getCompound(0).remove("PriceGaps");
        var legacy=ExteriorLedger.load(saved).get(site.key()).report();
        assertFalse(legacy.has("priceGaps"));assertEquals(3,legacy.get("unpriced").getAsInt());
    }
}
