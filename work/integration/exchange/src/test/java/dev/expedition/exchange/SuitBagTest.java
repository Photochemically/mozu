package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.ArmorSets.*;
import static dev.expedition.exchange.ArmorSets.Family.*;
import static dev.expedition.exchange.ArmorSets.Slot.*;
import static dev.expedition.exchange.SuitBag.*;

class SuitBagTest {
    static Candidate item(int i,Family family,Slot slot,boolean ready) {
        return new Candidate(i,new Piece(new Part(family,slot),ready));
    }
    static Outfit dressed(Candidate... equipped) {
        Outfit current=new Outfit(Map.of());
        for(var item:equipped)current=item.apply(current);
        return current;
    }
    @Test void twoPiecesFromEmptyAndNoDoubleCountingOrLockedSlots() {
        var helmet=item(0,STEEL,HEAD,true);
        var boots=item(35,STEEL,FEET,false);
        var items=List.of(helmet,boots);
        var plans=suggest(dressed(),items,Set.of());
        assertEquals(1,plans.size());
        assertTrue(plans.get(0).details().contains("背包3行9列"));
        assertEquals(10,plans.get(0).after().power(STEEL));
        assertTrue(suggest(dressed(),items,Set.of(FEET)).isEmpty());
        assertTrue(suggest(dressed(),List.of(helmet,item(1,STEEL,HEAD,false)),Set.of()).isEmpty());
        assertTrue(suggest(dressed(boots),List.of(helmet),Set.of(HEAD)).isEmpty());
    }
    @Test void preferUsableDuplicatesAndOnlySuggestAnImprovement() {
        var now=dressed(item(1,FARADAY,HEAD,true),item(2,FARADAY,FEET,false),item(3,THREAD,LEGS,true));
        var good=item(17,FARADAY,FEET,true);
        var vest=item(20,THREAD,CHEST,false);
        var options=List.of(item(0,FARADAY,FEET,false),good,vest);
        var plans=suggest(now,options,Set.of());
        assertEquals(2,plans.size());
        assertEquals(List.of(vest),plans.get(0).swaps());
        assertEquals(List.of(good,vest),plans.get(1).swaps());
        assertEquals(75,plans.get(1).after().power(FARADAY));
        assertFalse(now.resolve().linked());
        assertTrue(suggest(good.apply(vest.apply(now)),options,Set.of()).isEmpty());
    }
    @Test void rankNoLossFirstAndWarnBeforeTradingAwayNativeSet() {
        var now=dressed(item(0,ETHERIUM,HEAD,false),item(1,ETHERIUM,CHEST,false),item(2,ETHERIUM,FEET,false));
        var bag=List.of(item(0,COPPER,HEAD,true),item(1,COPPER,FEET,true),item(8,ETHERIUM,LEGS,true));
        var plans=suggest(now,bag,Set.of());
        assertTrue(plans.get(0).full());
        assertTrue(plans.get(0).loss().isEmpty());
        assertFalse(plans.get(1).loss().isEmpty());
        var full=bag.get(2).apply(now);
        var dive=suggest(full,bag,Set.of());
        assertEquals(1,dive.size());
        assertTrue(dive.get(0).loss().contains("以太护盾"));
        assertTrue(dive.get(0).after().linked());
        assertTrue(suggest(full,bag,Set.of(HEAD)).isEmpty());
    }
    @Test void boundedDeterministicSearchForEverySupportedItemDoesNotSuggestCosmeticSwaps() throws Exception {
        var rules=ArmorSets.read(CatalogTest.read("armor_sets","suits"));
        var all=new ArrayList<Candidate>();
        rules.parts().keySet().stream().sorted().forEach(k->all.add(new Candidate(all.size(),new Piece(rules.parts().get(k),true))));
        var now=dressed(item(0,THREAD,CHEST,true),item(1,THREAD,LEGS,true));
        var first=suggest(now,all,Set.of());
        assertEquals(3,first.size());
        for(int i=0;i<8;i++)assertEquals(first,suggest(now,all,Set.of()));
        var outcomes=new HashSet<String>();
        for(var plan:first) {
            assertTrue(outcomes.add(SuitGuide.summary(plan.after())));
            assertTrue(plan.loss().isEmpty());
            assertEquals(2,plan.swaps().size());
            assertNotEquals(plan.swaps().get(0).piece().part().slot(),plan.swaps().get(1).piece().part().slot());
            assertTrue(plan.after().linked()||plan.full());
        }
    }
}
