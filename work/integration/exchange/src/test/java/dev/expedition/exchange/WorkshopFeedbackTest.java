package dev.expedition.exchange;

import java.util.*;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static dev.expedition.exchange.Catalog.*;
import static net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.*;
import static org.junit.jupiter.api.Assertions.*;

class WorkshopFeedbackTest {
    private static Bundle b(String id,int n){return new Bundle("minecraft:"+id,n);}
    private static TradeReceipt.Line sale(){
        return new TradeReceipt.Line(b("bone",5),b("rotten_flesh",24),b("emerald",1),8);
    }
    private static TradeReceipt.Line purchase(){
        return new TradeReceipt.Line(b("emerald",1),b("copper_ingot",3),b("iron_ingot",2),3);
    }
    @Test void buyerStockCapsEachAlternativeAndShowsCashDirection() {
        var a=sale();
        var sell=new TradeDesk.Row("all",1,a.first(),a.second(),a.result(),3);
        assertEquals(2,TradeDesk.calculate(sell,16,71,3).emeralds());
        assertEquals(1,TradeDesk.calculate(sell,64,125,1).emeralds());
        var p=purchase();
        assertEquals(-2,TradeDesk.calculate(new TradeDesk.Row("job",1,p.first(),p.second(),p.result(),5),2,14,5).emeralds());
    }
    @Test void liveReceiptCountsAllUsesButNeverConvertsBarterDiscountToEmeralds(){
        var t=new TradeReceipt.Totals();
        t.record(sale());t.record(sale());t.record(purchase());
        assertEquals(2,t.lines.size());
        assertEquals(2,t.lines.get(sale()));
        assertEquals(1,t.net);
        assertEquals(-2,t.difference);
        assertEquals(2,t.sold);
        assertEquals(1,t.ordered);
        t.record(new TradeReceipt.Line(b("emerald",6),b("copper_ingot",3),b("iron_ingot",2),3));
        assertEquals(1,t.difference);
        assertEquals(-5,t.net);
    }
    @Test void legacySecondSlotCurrencyNeverUsesFirstSlotDiscount(){
        var swapped=new TradeReceipt.Line(b("copper_ingot",1),b("emerald",3),b("iron_ingot",2),3);
        assertEquals(-3,swapped.delta());
        assertEquals(0,swapped.paidDifference());
    }
    @Test void coPlayersAndMenuIdentityAreIsolatedAndClosingTwiceIsHarmless(){
        var visits=new TradeReceipt.Visits<String>();
        var a=UUID.randomUUID();var b=UUID.randomUUID();
        var left=new String("menu");var right=new String("menu");
        visits.trade(a,left,sale());visits.trade(b,right,purchase());
        assertNull(visits.take(a,right));
        assertEquals(-1,visits.take(b,right).net);
        assertEquals(1,visits.take(a,left).net);
        assertNull(visits.take(a,left));
    }
    @Test void logoutReplacementAndWorldStopDropPendingUiOnly(){
        var v=new TradeReceipt.Visits<Object>();var id=UUID.randomUUID();
        var first=new Object();var second=new Object();
        v.trade(id,first,sale());v.trade(id,second,purchase());
        assertNull(v.take(id,first));
        assertEquals(-1,v.take(id,second).net);
        v.trade(id,first,sale());v.leave(id);assertNull(v.take(id,first));
        v.trade(id,second,sale());v.clear();assertNull(v.take(id,second));
    }
    @Test void countsWholeBatchesAndKeepsMissingSeparateFromLeftovers(){
        assertEquals(new YieldPreview.Batch(2,2,0),YieldPreview.divide(12,5));
        assertEquals(new YieldPreview.Batch(0,4,1),YieldPreview.divide(4,5));
        assertEquals(new YieldPreview.Batch(1,0,0),YieldPreview.divide(5,5));
        assertThrows(IllegalArgumentException.class,()->YieldPreview.divide(1,0));
    }
    @Test void probabilityIsPerPieceAndNeverAnAssuredDrop(){
        assertEquals(" ×192",YieldPreview.quantity(3,64,1));
        assertEquals(" 每件 12.5%，平均 1.5，最多 12",YieldPreview.quantity(3,4,0.125f));
        assertThrows(IllegalArgumentException.class,()->YieldPreview.quantity(4,3,Float.NaN));
        assertThrows(IllegalArgumentException.class,()->YieldPreview.quantity(1,1,1.1f));
    }
    @Test void distinguishFlatBaseAndCompoundedBonuses(){
        assertEquals(5,GearFeedback.accumulate(ADDITION,2,3));
        assertEquals(0.3,GearFeedback.accumulate(MULTIPLY_BASE,0.1,0.2),1e-9);
        assertEquals(0.32,GearFeedback.accumulate(MULTIPLY_TOTAL,0.1,0.2),1e-9);
        assertEquals("+32%",GearFeedback.value(MULTIPLY_TOTAL,0.32));
        assertEquals("−0.5",GearFeedback.value(ADDITION,-0.5));
        assertThrows(IllegalArgumentException.class,()->GearFeedback.accumulate(ADDITION,0,Double.NaN));
    }
    @Test void displayRemovedAndNewStatsButDoNotCompareDifferentSlots(){
        var a=new GearFeedback.Key("old",ADDITION);var b=new GearFeedback.Key("new",MULTIPLY_BASE);
        var old=new GearFeedback.Stats("feet",Map.of(a,1D));
        var now=new GearFeedback.Stats("feet",Map.of(b,0.1));
        assertTrue(GearFeedback.attributes(old,old,true).isEmpty());
        assertEquals(2,GearFeedback.attributes(old,now,true).size());
        assertEquals(1,GearFeedback.attributes(null,old,false).size());
        assertEquals(1,GearFeedback.attributes(new GearFeedback.Stats("chest",old.values()),now,true).size());
        assertEquals(1,GearFeedback.attributes(null,now,true).size());
    }
    @Test void unknownOrAmbiguousEnchantmentsNeverBecomeInventedLevels(){
        var l=new ListTag();var row=new CompoundTag();
        row.putString("id","minecraft:unbreaking");row.putShort("lvl",(short)2);l.add(row);
        assertEquals(Map.of("minecraft:unbreaking",2),GearFeedback.levels(l));
        l.add(row.copy());assertNull(GearFeedback.levels(l));
        l.remove(1);row.putString("id","invalid text");assertNull(GearFeedback.levels(l));
        row.putString("id","example:valid");row.putInt("lvl",0);assertNull(GearFeedback.levels(l));
        assertTrue(GearFeedback.levels(null).isEmpty());
    }
    @Test void emptySocketsDoNotInflateGemTotalsAndCorruptionIsVisible(){
        var t=new CompoundTag();var list=new ListTag();t.put("gems",list);list.add(new CompoundTag());
        var air=new CompoundTag();air.putString("id","minecraft:air");air.putByte("Count",(byte)0);list.add(air);
        assertEquals(0,GearFeedback.filled(t));
        var gem=new CompoundTag();gem.putString("id","apotheosis:gem");gem.putByte("Count",(byte)1);list.add(gem);
        var copy=t.copy();assertEquals(1,GearFeedback.filled(t));assertEquals(copy,t);
        gem.putByte("Count",(byte)2);assertEquals(-1,GearFeedback.filled(t));
    }
}
