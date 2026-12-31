package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.RoomPlan.*;

class RoomPlanTest {
    @Test void mostOfOneColourAndStableTie(){
        var order=List.of("red","blue","pink");
        var stock=Map.of("minecraft:red_wool",2,"minecraft:blue_wool",4,"minecraft:pink_wool",4);
        assertEquals("blue",palette(order,stock::get));
        assertEquals("white",palette(order,id->0));
    }
    @Test void fourWoolCannotCoverFiveEvenWithMoreOfAnotherColour(){
        var parts=room("blue");
        assertEquals(List.of(1,3,1,1),parts.stream().map(Piece::amount).toList());
        assertEquals(List.of(3,2,1,3),parts.stream().map(Piece::width).toList());
        var cells=parts.stream().flatMap(p->p.grid().stream()).toList();
        assertEquals(19,cells.size());
        var stock=new HashMap<String,Integer>();
        for(String key:cells)stock.merge(key,1,Integer::sum);
        assertEquals(5,stock.put("minecraft:blue_wool",4));
        stock.put("minecraft:pink_wool",3);
        var bag=List.copyOf(stock.keySet());
        assertEquals(List.of("minecraft:blue_wool"),BenchPlan.project(cells,bag,stock::get,String::equals).deficits());
        stock.put("minecraft:blue_wool",5);
        assertTrue(BenchPlan.project(cells,bag,stock::get,String::equals).ready());
    }
    private int reserved(int comb,int cookies,int wheat) throws Exception {
        var bag=Map.of("minecraft:honeycomb",comb,"minecraft:cookie",cookies,"minecraft:wheat",wheat,
            "minecraft:cocoa_beans",5);
        var plan=FarmOrders.plan(FarmOrdersTest.rows(),b->bag.getOrDefault(b.item(),0));
        var kitchen=KitchenPrep.allocate(plan,id->bag.getOrDefault(id,0),r->true);
        return pledged(plan,kitchen.keySet());
    }
    @Test void cookieOrdersAndPossibleFirstBasketReserveCombOnce() throws Exception {
        assertEquals(0,reserved(1,64,8));
        assertEquals(2,reserved(2,32,0));
        assertEquals(4,reserved(5,64,8));
        assertEquals(0,reserved(2,0,7));
        assertEquals(2,reserved(2,0,8));
        assertEquals(2,reserved(5,32,8));
    }
}
