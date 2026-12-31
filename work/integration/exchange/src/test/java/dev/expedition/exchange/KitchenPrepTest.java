package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static dev.expedition.exchange.KitchenPrep.Route.*;
import static org.junit.jupiter.api.Assertions.*;

class KitchenPrepTest {
    private static List<TradeDesk.Plan> plan(Map<String,Integer> bag)throws Exception{
        return FarmOrders.plan(FarmOrdersTest.rows(),b->bag.getOrDefault(b.item(),0));
    }
    private static KitchenPrep.Batch batch(KitchenPrep.Route r,int n,int extra){return new KitchenPrep.Batch(r,n,extra);}
    @Test void missingReserveCountsInFullAndNeverSpendsFutureEarnings() throws Exception {
        var lines=plan(Map.of());
        assertEquals(4,lines.get(0).left());
        assertEquals(20,lines.get(0).right());
        assertEquals(20,lines.get(3).right());
        assertEquals(12,lines.get(5).right());
        var offers=KitchenPrep.allocate(lines,id->99,r->true);
        assertEquals(2,offers.size()); // no industrial stand-in for honeycomb
        assertEquals(List.of(batch(BREAD,4,0),batch(POTATO,20,0)),offers.get(lines.get(0).row()));
        assertEquals(List.of(batch(PIE,2,0),batch(BLOCK,3,3)),offers.get(lines.get(1).row()));
        assertEquals(0,lines.stream().mapToInt(TradeDesk.Plan::emeralds).sum());
    }
    @Test void sharedWheatOnlyOnceAndFailedBasketReturnsBothIngredients() throws Exception {
        var lines=plan(Map.of("minecraft:honeycomb",2));
        var bag=new HashMap<>(Map.of("minecraft:wheat",12,"minecraft:potato",24,"minecraft:cocoa_beans",5));
        var first=KitchenPrep.allocate(lines,id->bag.getOrDefault(id,0),r->true);
        assertEquals(Set.of(lines.get(0).row()),first.keySet());
        bag.put("minecraft:potato",23);
        var second=KitchenPrep.allocate(lines,id->bag.getOrDefault(id,0),r->true);
        assertEquals(Map.of(lines.get(2).row(),List.of(batch(COOKIE,4,0))),second);
        bag.put("minecraft:cocoa_beans",4);
        assertTrue(KitchenPrep.allocate(lines,id->bag.getOrDefault(id,0),r->true).isEmpty());
        assertEquals(12,bag.get("minecraft:wheat"));
    }
    @Test void partialStocksAndOptionalMixerDoNotCreateFractionalCookies() throws Exception {
        var lines=plan(Map.of("minecraft:honeycomb",2,"minecraft:cookie",15));
        var bag=Map.of("minecraft:wheat",2,"create:dough",4,"minecraft:cocoa_beans",4);
        var counts=(java.util.function.ToIntFunction<String>)(id->bag.getOrDefault(id,0));
        assertTrue(KitchenPrep.allocate(lines,counts,r->r!=DOUGH).isEmpty());
        var mixed=KitchenPrep.allocate(lines,counts,r->true);
        assertEquals(List.of(batch(COOKIE,1,0),batch(DOUGH,2,7)),mixed.get(lines.get(2).row()));
        assertTrue(KitchenPrep.allocate(lines,counts,r->r!=COOKIE).isEmpty());
    }
    @Test void blockAndFreshKelpShareOneDeficitAndKeepOnePlant() throws Exception {
        var lines=plan(Map.of("minecraft:pumpkin_pie",2,"minecraft:dried_kelp",4));
        var bag=new HashMap<>(Map.of("minecraft:dried_kelp_block",2,"minecraft:kelp",3));
        var good=KitchenPrep.allocate(lines,id->bag.getOrDefault(id,0),r->true);
        assertEquals(List.of(batch(BLOCK,2,0),batch(KELP,2,0)),good.get(lines.get(1).row()));
        assertTrue(KitchenPrep.allocate(lines,id->bag.getOrDefault(id,0),r->r!=KELP).isEmpty());
        bag.put("minecraft:kelp",2);
        assertTrue(KitchenPrep.allocate(lines,id->bag.getOrDefault(id,0),r->true).isEmpty());
    }
    @Test void noSecondSaleQuotedWhenFirstIsAlreadyReady()throws Exception{
        var lines=plan(Map.of("minecraft:bread",4,"minecraft:baked_potato",20));
        assertFalse(KitchenPrep.allocate(lines,id->64,r->true).containsKey(lines.get(0).row()));
        assertTrue(KitchenPrep.allocate(lines,id->64,r->false).isEmpty());
    }
}
