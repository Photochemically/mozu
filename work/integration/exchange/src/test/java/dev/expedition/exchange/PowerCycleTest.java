package dev.expedition.exchange;

import org.junit.jupiter.api.Test;
import static dev.expedition.exchange.PlantCost.*;
import static dev.expedition.exchange.PowerCycle.*;
import static org.junit.jupiter.api.Assertions.*;

class PowerCycleTest {
    static final Step FEED=new Step(6400,80),REFINE=new Step(80,1);
    static final Line LINE=line(120,80);
    static Line line(int a,int b){return new Line(new Crop(a,FEED),new Crop(b,FEED),REFINE,250,4096);}
    static PowerCycle run(boolean buffered,int load,boolean protect){
        var r=new PowerCycle(LINE,buffered,16000,EMPTY,protect);
        r.run(1200,load,false);
        return r;
    }

    @Test void noFreePowerOrSecondPaymentFromTails(){
        for(int mb=0;mb<=41;mb++)for(int clock=-5;clock<=11;clock++)
            assertEquals(clock<=10 && mb>0 && (clock>1 || mb>=40),allowed(mb,clock,250));
        assertFalse(allowed(40,Integer.MIN_VALUE,250));
        assertFalse(allowed(8000,10,0));
        assertFalse(allowed(1,0,10001));
        assertTrue(allowed(30,1,333));
        assertFalse(allowed(29,1,333));
    }
    @Test void emptyTankFreezesTheNinePaidTicksAndRefillDoesNotDoubleCharge(){
        var r=new PowerCycle(LINE,false,0,new Stock(0,0,40,0));
        r.run(60,1,false);
        assertEquals(1,r.engineTicks);
        assertEquals(40,r.burned);
        assertEquals(10,r.clock);
        var s=new PowerCycle(LINE,false,0,new Stock(0,0,1,r.clock));
        s.run(60,1,false);
        assertEquals(9,s.engineTicks);
        assertEquals(0,s.burned);
        assertEquals(1,s.clock);
        assertEquals(1,s.diesel);
    }
    @Test void exportCeilingDebitsEachIngredientAndRespectsGeneratorCapacity(){
        // 2048 FE/t gross minus 2 * (6400/240 + 6400/160 + 80/16).
        assertEquals(1904,LINE.exportLimit());
        assertEquals(2938,line(120,250).exportLimit());
        var strong=line(250,250);
        assertEquals(2.0*250/80,strong.ceiling());
        assertEquals(3973,strong.exportLimit());
        var weak=new Line(LINE.oil(),LINE.alcohol(),REFINE,250,10);
        assertTrue(weak.exportLimit()<0);
    }
    @Test void exactBootstrapDoesNotSpendTheReserveOnExternalLoad(){
        assertEquals(13040,LINE.startCost());
        assertEquals(2.0,LINE.ceiling());
        var low=new PowerCycle(LINE,true,13039,EMPTY);
        low.run(200,512,false);
        assertEquals(0,low.firstSupply);
        assertEquals(32,low.diesel);
        assertEquals(79,low.stored);
        assertEquals(0,low.delivered);
        var exact=new PowerCycle(LINE,true,13040,EMPTY);
        exact.run(83,512,false);
        assertEquals(48,exact.diesel);
        assertEquals(0,exact.stored);
        exact.run(1,512,false);
        assertEquals(84,exact.firstSupply);
        assertEquals(512,exact.delivered);
    }
    @Test void directCouplingSpillsPowerAndCanStallWhileStorageCarriesTheLine(){
        var d=run(false,512,false);
        assertEquals(105584,d.spill);
        assertEquals(18032,d.delivered);
        assertTrue(d.shortage>1000);
        var b=run(true,512,false);
        assertEquals(571904,b.delivered);
        assertEquals(202720,b.work);
        assertEquals(840,b.burned);
        assertEquals(0,b.unmet+b.spill+b.shortage);
        assertEquals(new Stock(560,0,1400,2),b.stock());
        assertEquals(97440,b.stored);
    }
    @Test void sheddingExportPreservesFuelButDoesNotGuaranteeTheLoad(){
        var b=run(true,4096,false);
        var r=run(true,4096,true);
        assertTrue(b.shortage>0);
        assertEquals(0,r.shortage);
        assertEquals(2062896,r.delivered);
        assertTrue(r.delivered>b.delivered && r.unmet>0);
        assertEquals(0,r.spill);
        assertEquals(13040,r.reserve);
    }
    @Test void pausedLinePreservesWorkInProgressAndTheClockAcrossUnevenWindows(){
        var a=new PowerCycle(LINE,true,16000,EMPTY);
        a.run(479,512,false);
        var stock=a.stock();
        long work=a.work, charge=a.stored;
        int inProgress=a.oilProgress;
        a.run(240,512,true);
        assertEquals(inProgress,a.oilProgress);
        assertEquals(stock,a.stock());
        assertEquals(work,a.work);
        assertEquals(charge,a.stored);
        a.run(481,512,false);
        var b=new PowerCycle(LINE,true,16000,EMPTY);
        b.run(960,512,false);
        assertEquals(b.stock(),a.stock());
        assertEquals(b.delivered,a.delivered);
        assertEquals(b.burned,a.burned);
        assertEquals(b.stored,a.stored);
        assertEquals(b.work,a.work);
        assertEquals(480,16*(run(true,512,false).batches-a.batches));
    }
    @Test void fullTanksAndFullBatteryDoNotBurnOrAdvanceWork(){
        var a=new PowerCycle(LINE,true,ACCUMULATOR,new Stock(16000,16000,24000,6));
        a.run(300,0,false);
        assertEquals(0,a.engineTicks+a.work+a.burned+a.spill);
        assertEquals(6,a.clock);
        assertEquals(300,a.full);
        a.run(3,4096,false);
        assertTrue(a.engineTicks>0);
        assertTrue(a.diesel<=24000);
    }
    @Test void allNativeFeedPairsConserveLiquidsPowerAndLoadThroughAShutdown(){
        for(int a:new int[]{120,80,60,40,20})for(int b:new int[]{80,80,40,80,20,100,50,250})
            for(int mode=0;mode<3;mode++)for(int demand:new int[]{0,512,4096,6000}){
                var r=new PowerCycle(line(a,b),mode!=0,16000,EMPTY,mode==2);
                r.run(1972,demand,false);
                r.run(49,demand,true);
                r.run(3979,demand,false);
                assertEquals(r.oilBatches*a,r.oil+r.batches*8);
                assertEquals(r.sugarBatches*b,r.alcohol+r.batches*8);
                assertEquals(r.batches*16,r.diesel+r.burned);
                assertEquals(r.engineTicks+Math.max(0,r.clock-1),r.burned/40*10);
                assertEquals(16000L+4096L*r.engineTicks,r.stored+r.work+r.delivered+r.spill);
                assertEquals((long)(r.elapsed-r.primingTicks-r.paused)*demand,r.delivered+r.unmet);
                assertEquals(6400L*(r.oilBatches+r.sugarBatches)+80L*(r.oilProgress+r.sugarProgress+r.batches),r.work);
                assertTrue(r.stored>=0 && r.stored<=ACCUMULATOR);
                assertNotNull(r.stock());
            }
    }
    @Test void nonIntegerStepCostsAndSmallGeneratorsDoNotPrintEnergy(){
        var l=new Line(new Crop(120,new Step(6411,80)),new Crop(80,FEED),REFINE,333,7);
        assertEquals(12960,l.startCost());
        var r=new PowerCycle(l,false,12960,EMPTY);
        r.run(200,1,false);
        assertEquals(0,r.stored);
        assertEquals(12960,r.work);
        assertEquals(10,r.delivered);
        assertEquals(60,r.spill);
    }
    @Test void eachBucketCarriesThreeIndependentBalances(){
        var a=refill(LINE,1,0,0,0);
        assertEquals(96,a.oil().extra());
        assertEquals(56,a.sugar().extra());
        assertEquals(8,a.extra());
        var b=refill(LINE,1,96,56,8);
        assertEquals(62,b.cycles());
        assertEquals(4,b.oil().items());
        assertEquals(6,b.sugar().items());
        assertEquals(0,b.extra());
        assertEquals(150800,a.fee()+b.fee());
        assertEquals(12880,2*a.fee()-a.fee()-b.fee());
    }
    @Test void takingFromStockDoesNotGenerateSpareItemsOrNegativeCosts(){
        var r=refill(LINE,1,480,640,2300);
        assertEquals(new Feed(0,480,0),r.oil());
        assertEquals(new Feed(0,640,0),r.sugar());
        assertEquals(1300,r.extra());
        assertEquals(0,r.fee());
    }
    @Test void splitWithdrawalsCostTheSameAsOneOrder(){
        for(int a:new int[]{20,40,60,80,120})for(int b:new int[]{20,40,50,80,100,250}){
            var l=line(a,b);
            var once=refill(l,64,83,125,1601);
            var split=refill(l,1,83,125,1601);
            long fee=split.fee();
            for(int n=1;n<64;n++){
                split=refill(l,1,split.oil().extra(),split.sugar().extra(),split.extra());
                fee+=split.fee();
            }
            assertEquals(once.fee(),fee);
            assertEquals(once.oil().extra(),split.oil().extra());
            assertEquals(once.sugar().extra(),split.sugar().extra());
            assertEquals(once.extra(),split.extra());
        }
    }
    @Test void invalidStocksRatesAndRunawayOrdersFailClosed(){
        assertThrows(IllegalArgumentException.class,()->refill(LINE,1,-1,0,0));
        assertThrows(IllegalArgumentException.class,()->refill(LINE,1,0,16001,0));
        assertThrows(IllegalArgumentException.class,()->refill(LINE,1,0,0,24001));
        assertThrows(IllegalArgumentException.class,()->refill(LINE,65,0,0,0));
        assertThrows(IllegalArgumentException.class,()->new PowerCycle(LINE,true,100001,EMPTY));
        assertThrows(IllegalArgumentException.class,()->new Line(LINE.oil(),LINE.alcohol(),REFINE,0,1000));
        var r=new PowerCycle(LINE,true,1,EMPTY);
        assertThrows(IllegalArgumentException.class,()->r.run(6001,0,false));
        assertThrows(IllegalArgumentException.class,()->r.run(1,-1,false));
    }
}
