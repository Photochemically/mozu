package dev.expedition.exchange;

import org.junit.jupiter.api.Test;
import static dev.expedition.exchange.PlantCost.*;
import static org.junit.jupiter.api.Assertions.*;

class PlantCostTest {
    static final Step FEED=new Step(6400,80),REFINE=new Step(80,1);
    @Test void firstBucketKeepsThreeIndependentSurpluses(){
        var r=fuel(1,new Crop(120,FEED),new Crop(80,FEED),REFINE,250,4096);
        assertEquals(new Feed(5,96,32000),r.oil());
        assertEquals(new Feed(7,56,44800),r.alcohol());
        assertEquals(63,r.cycles());
        assertEquals(1008,r.made());
        assertEquals(8,r.left());
        assertEquals(40,r.dose());
        assertEquals(250,r.ticks());
        assertEquals(81840,r.cost());
        assertEquals(942160,r.balance());
    }
    @Test void everyCropPairAtEveryOrderSizeConservesBothInputsAndOutput(){
        for(int a:new int[]{20,40,60,80,120})for(int b:new int[]{20,40,50,80,100,250})for(int i=1;i<=64;i++){
            var r=fuel(i,new Crop(a,FEED),new Crop(b,FEED),REFINE,250,4096);
            assertEquals(8*r.cycles(),r.oil().items()*a-r.oil().extra());
            assertEquals(8*r.cycles(),r.alcohol().items()*b-r.alcohol().extra());
            assertEquals(16*r.cycles(),r.ticks()/10*r.dose()+r.left());
            assertEquals(i*250,r.ticks());
            assertTrue(r.oil().extra()<a && r.alcohol().extra()<b && r.left()<16);
        }
    }
    @Test void changedRatesChargeWholeTenTickDosesAndMayRunAtALoss(){
        var r=fuel(1,new Crop(120,new Step(6411,80)),new Crop(80,FEED),REFINE,333,1);
        assertEquals(32000,r.oil().energy());
        assertEquals(30,r.dose());
        assertEquals(330,r.ticks());
        assertEquals(18,r.left());
        assertTrue(r.balance()<0);
        assertThrows(IllegalArgumentException.class,()->fuel(1,null,null,null,10001,1));
        assertThrows(IllegalArgumentException.class,()->new Step(5,10));
        assertThrows(IllegalArgumentException.class,()->new Crop(0,FEED));
    }
    @Test void steelAllocatesTheLastWholeCokeAndKeepsTheOil(){
        var r=steel(49,1800,500,2400,1200,new Step(2400,60));
        assertEquals(25,r.coal());
        assertEquals(1200,r.excess());
        assertEquals(45000,r.cooking());
        assertEquals(12500,r.oil().oil());
        assertEquals(500,r.oil().minimumDrain());
        assertEquals(117600,r.press());
        assertThrows(IllegalArgumentException.class,()->steel(1,1,0,0,1,FEED));
    }
    @Test void nativeSteelRatesCompareWholeCoalBlocksAndWasteHeat(){
        for(int n=1;n<=1024;n++){
            var r=steel(n,1800,500,1200,1200,new Step(2400,60));
            var m=compressed(r,1200,12000,1800,16200,500,5000);
            assertEquals(n-n/10,m.coal());
            assertEquals(0,m.excess());
            assertEquals(n/10,m.blocks());
            assertEquals(n*500,m.oil().oil());
            assertEquals(m.coal()*1800,m.cooking());
        }
    }
    @Test void coalBlocksAreNotAssumedToBeDiscountedOnChangedServers(){
        var r=steel(32,1800,500,1200,1200,new Step(2400,60));
        assertEquals(0,compressed(r,1200,9600,1800,16200,500,5000).blocks());
        assertEquals(29,compressed(r,1200,12000,1800,16200,500,5000).coal());
    }
    @Test void electricSteelChargesAllThreeMachinesButParallelSlotsShareElectrodeWear(){
        var r=electric(13,new Step(2400,50),new Step(204800,400),new Step(2400,60),4000);
        assertEquals(13*(2400+204800+2400),r.power());
        assertEquals(5200,r.serial());
        assertEquals(800,r.best());
        assertEquals(2,r.sets());
        assertEquals(1,r.minimum());
    }
    @Test void peakPowerAndEnergyAreDifferentLimits(){
        assertEquals(new Load(1200L*4096,1,0),mine(1,4096,4096));
        assertEquals(-2048,mine(60,6144,4096).balance());
        assertEquals(0,mine(60,6144,4096).concurrent());
        assertEquals(72000L*Integer.MAX_VALUE,mine(60,Integer.MAX_VALUE,4096).energy());
    }
}
