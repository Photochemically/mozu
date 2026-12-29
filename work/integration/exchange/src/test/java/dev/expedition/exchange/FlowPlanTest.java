package dev.expedition.exchange;

import org.junit.jupiter.api.Test;
import static dev.expedition.exchange.FlowPlan.*;
import static dev.expedition.exchange.PlantCost.*;
import static org.junit.jupiter.api.Assertions.*;

class FlowPlanTest {
    static final GridPath MV=new GridPath(16,16,8192,1024,.025);
    static final PowerCycle.Line LINE=PowerCycleTest.LINE;
    private static void conserved(FlowPlan r){
        assertEquals(r.initial+(long)r.engineTicks*r.line.power(),r.stored+r.draw+r.spill+r.delivered+r.lost);
        assertEquals(r.oil.work()+r.alcohol.work()+r.line.refining().draw(r.batches)+
            (long)r.refineryTicks*(r.line.refining().nominal()/r.line.refining().ticks()),r.draw);
        assertEquals(r.first==0?0:(long)(r.ticks-r.first+1)*r.load,r.delivered+r.unmet);
        assertEquals(16L*r.batches,r.burned+r.diesel+r.fuel);
        assertEquals((r.engineTicks+9L)/10*r.line.dose(),r.burned);
        assertTrue(r.stored>=0 && r.stored<=BATTERY && r.diesel>=0 && r.diesel<=TANK && r.fuel>=0 && r.fuel<=TANK);
        for(var bank:new Bank[]{r.oil,r.alcohol}){
            assertTrue(bank.peak<=bank.progress.length);
            assertTrue(bank.in>=0 && bank.in<=TANK && bank.out>=0 && bank.out<=TANK);
            assertEquals((long)bank.items*bank.crop.volume(),bank.in+bank.out+8L*r.batches);
            assertEquals(bank.pumped,bank.in+8L*r.batches);
        }
    }
    @Test void moreOilDoesNotRemoveAConnectorBottleneck(){
        var one=window(LINE,1,50,MV,1024,0);
        var two=window(LINE,2,50,MV,1024,0);
        assertEquals(84,one.first);
        assertEquals(7040,one.batches*16);
        assertEquals(13920,two.batches*16);
        assertEquals(4,two.peak);
        assertEquals(3507970,two.delivered);
        assertEquals(one.delivered,two.delivered);
        assertTrue(two.limited>0 && two.lost>0);
        conserved(one);conserved(two);
    }
    @Test void valveClosureIsNotImmediateProductionLoss(){
        var shortStop=window(LINE,2,50,MV,1024,10);
        var longStop=window(LINE,2,50,MV,1024,120);
        assertEquals(0,shortStop.waiting);
        assertTrue(shortStop.blocked>0);
        assertEquals(0,shortStop.unpowered);
        assertTrue(longStop.unpowered>0 && longStop.delivered<shortStop.delivered);
        assertTrue(longStop.stored>INITIAL);
        conserved(shortStop);conserved(longStop);
    }
    @Test void closingAFullTankPausesAndThenResumesTheIdenticalJob(){
        var r=new FlowPlan(LINE,2,50,MV,0);
        r.diesel=TANK;r.oil.in=8;r.alcohol.in=8;
        r.run(10,true);
        assertEquals(10,r.waiting);
        assertEquals(0,r.draw);
        assertEquals(0,r.batches);
        r.run(1,false);
        assertEquals(1,r.batches);
        assertEquals(10,r.waiting);
        assertEquals(TANK+16,r.diesel+r.fuel+r.burned);
    }
    @Test void independentPipesDoNotMaterializeMissingInputs(){
        var r=new FlowPlan(LINE,2,1,MV,1024);
        r.run(81,false);
        assertEquals(1,r.oil.in);
        assertEquals(1,r.alcohol.in);
        assertEquals(0,r.batches);
        assertEquals(0,r.engineTicks);
        r.run(125,false);
        assertTrue(r.first>84);
        conserved(r);
    }
    @Test void lowYieldCropsPayTheirSecondBatchBeforeGeneration(){
        int extra=0;
        for(int seed:new int[]{120,80,60,40,20})for(int sugar:new int[]{80,80,40,80,20,100,50,250}){
            var line=PowerCycleTest.line(seed,sugar);
            var r=window(line,8,50,MV,1024,10);
            assertTrue(r.first>0,seed+"/"+sugar);
            long cost=13040L+(seed==20?6400:0)+(sugar==20?6400:0);
            assertEquals(Math.max(INITIAL,cost),r.initial);
            if(r.initial>INITIAL)extra++;
            conserved(r);
        }
        assertEquals(12,extra);
    }
    @Test void insufficientStartupStallsWithoutFreeExternalLoad(){
        var high=new Step(64000,80);
        var r=window(new PowerCycle.Line(new Crop(50,high),new Crop(80,high),new Step(80,1),250,4096),8,1000,MV,2048,0);
        assertEquals(0,r.first);
        assertEquals(0,r.burned);
        assertEquals(0,r.delivered);
        assertTrue(r.unpowered>0);
        conserved(r);
    }
    @Test void interruptionsAndRemaindersStayBalancedAcrossAllLaneCounts(){
        var uneven=new PowerCycle.Line(new Crop(83,new Step(1263,37)),new Crop(211,new Step(1700,25)),new Step(203,4),333,1024);
        for(int lanes=1;lanes<=8;lanes++)for(int load:new int[]{0,13,512,1024,100000}){
            var r=new FlowPlan(uneven,lanes,lanes%2==0?1000:50,MV,load);
            r.run(599,false);conserved(r);
            r.run(1800,true);conserved(r);
            r.run(1201,false);conserved(r);
        }
    }
    @Test void refuseInvalidPipeAndQueueSizes(){
        assertThrows(IllegalArgumentException.class,()->window(LINE,9,50,MV,0,0));
        assertThrows(IllegalArgumentException.class,()->window(LINE,1,0,MV,0,0));
        assertThrows(IllegalArgumentException.class,()->window(LINE,1,50,MV,0,121));
        assertThrows(IllegalArgumentException.class,()->new FlowPlan(LINE,1,50,MV,0).run(DURATION+1,false));
    }
}
