package dev.expedition.exchange;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.MasterGoods.*;
import static dev.expedition.exchange.StudyUse.*;

class StudyUseTest {
    private static final Tempering.Rule durability=new Tempering.Rule(WOVEN,"minecraft:unbreaking",3,1,3);
    private static final Tempering.Quote one=durability.quote(0,0,0),two=durability.quote(1,1,0),three=durability.quote(2,3,0);
    private static Stock stock(int count){
        return new Stock(count==0?Map.of():Map.of(WOVEN,count),Map.of(),Map.of(),Set.of(),false);
    }
    private static Choice option(Stock s,Tempering.Quote q,boolean held,boolean worn,int missing){
        return new Choice(held?"主手":"头部",Tempering.STEEL+"helmet",held,worn,WOVEN,q,s.split(WOVEN,q.units()),missing);
    }
    @Test void allCommandsStayUnderMaster(){
        var tree=new com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack>();
        tree.register(MasterDesk.commands());
        for(String path:List.of("master use","master use all")){
            var result=tree.parse(path,(net.minecraft.commands.CommandSourceStack)null);
            assertFalse(result.getReader().canRead());
            assertNotNull(result.getContext().getCommand());
        }
        assertTrue(tree.parse("master use claim",(net.minecraft.commands.CommandSourceStack)null).getReader().canRead());
    }
    @Test void reserveCareBeforeWorkAndNeverGoNegative(){
        var bag=new HashMap<>(Map.of(WOVEN,6,FIBER,1));
        var s=new Stock(bag,Map.of(WOVEN,2,FIBER,3),Map.of(WOVEN,3,FIBER,1),Set.of(),false);
        bag.clear();
        assertEquals(new Allocation(6,2,3,2,false,false),s.split(WOVEN,2));
        assertEquals(1,s.split(WOVEN,2).shortage());
        assertEquals(0,s.split(WOVEN,2).left());
        assertEquals(1,s.split(WOVEN,1).free());
        assertEquals(new Allocation(1,1,0,1,false,false),s.split(FIBER,1));
        assertThrows(IllegalArgumentException.class,()->s.split(FIBER,0));
    }
    @Test void registerExistingAlternativeAndKeepTwoPearlsDistinct(){
        var s=new Stock(Map.of(PEARL,1,FIBER,1,MidGoods.PEARL_ID,1,MidGoods.DARK,1,TABLE,1),
                Map.of(),Map.of(),Set.of("focus","materials","woven","refine"),false);
        for(String key:List.of(PEARL,FIBER,MidGoods.DARK,TABLE))assertTrue(s.split(key,1).blocked());
        assertFalse(s.register(WOVEN));
        assertFalse(s.split(MidGoods.PEARL_ID,1).blocked());
        assertTrue(new Stock(s.carried(),Map.of(),Map.of(),Set.of("pearl"),false).register(MidGoods.PEARL_ID));
    }
    @Test void ladderRequiresOneThenTwoThenThreeAndEachPriorRaisesTheFee(){
        assertEquals(List.of(3,7,12),List.of(one.cost(),two.cost(),three.cost()));
        var ladder=List.of(one,two,three);
        assertEquals(new Chain(1,1,1,1),chain(ladder,2));
        assertEquals(new Chain(2,3,0,2),chain(ladder,3));
        assertEquals(new Chain(3,6,3,3),chain(ladder,9));
        assertEquals(new Chain(1,2,1,2),chain(List.of(two,three),3));
        assertNull(durability.quote(3,7,0));
        assertNull(durability.quote(2,31,0));
        assertThrows(IllegalArgumentException.class,()->chain(List.of(one,three),8));
    }
    @Test void compareIndependentAlternativesPreferUsableBeforeHeld(){
        var s=stock(2);
        var ready=option(s,two,false,false,0);
        var broken=option(s,one,true,true,0);
        var costly=option(s,one,true,false,1);
        assertEquals(ready,List.of(broken,costly,ready).stream().min(ORDER).orElseThrow());
        assertTrue(ready.ready());
        assertEquals(2,s.count(WOVEN));
        assertFalse(broken.ready());
        assertFalse(costly.ready());
        assertTrue(ORDER.compare(option(s,two,true,false,0),ready)<0);
    }
    @Test void eligibleOfferClosesOnlyOneOrTwoUnitsAndNeverPaysXp(){
        assertThrows(IllegalArgumentException.class,()->new Stock(Map.of(WOVEN,0),Map.of(),Map.of(),Set.of(),false));
        var s=stock(0);
        var a=option(s,two,true,false,3);
        var b=option(s,one,false,false,0);
        assertFalse(a.ready());
        assertTrue(a.bonusHelps());
        assertEquals(b,bridge(List.of(a,b),Claims.Status.READY,true).orElseThrow());
        for(var status:Claims.Status.values())if(status!=Claims.Status.READY)
            assertTrue(bridge(List.of(a),status,true).isEmpty());
        assertTrue(bridge(List.of(a),Claims.Status.READY,false).isEmpty());
        assertFalse(option(s,three,true,false,0).bonusHelps());
        assertFalse(option(s,one,true,true,0).bonusHelps());
        assertFalse(option(stock(1),one,true,false,0).bonusHelps());
        assertEquals(0,s.count(WOVEN));
    }
    @Test void unresolvedOrNotRegisteredCannotSpendEvenWithEnoughStock(){
        for(boolean uncertain:List.of(false,true)){
            var s=new Stock(Map.of(WOVEN,2),Map.of(),Map.of(),uncertain?Set.of():Set.of("woven"),uncertain);
            assertFalse(option(s,two,true,false,0).ready());
            assertFalse(option(s,three,true,false,0).bonusHelps());
        }
    }
    @Test void bothBundlesMustMatchBeforeQuotingBenefits(){
        var gear=new Catalog.Bundle(WAND,1);
        var supply=new Catalog.Bundle(WOVEN,2);
        assertTrue(standard(new Catalog.Node("master","",List.of(),gear,supply)));
        assertFalse(standard(new Catalog.Node("master","",List.of(),gear,new Catalog.Bundle(WOVEN,3))));
        assertFalse(standard(new Catalog.Node("master","",List.of(),new Catalog.Bundle(WAND,2),supply)));
        assertFalse(standard(new Catalog.Node("mid","",List.of(),gear,supply)));
        assertFalse(standard(null));
    }
}
