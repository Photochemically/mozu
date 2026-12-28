package dev.expedition.exchange;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.ArcRates.*;

class RecoveryTest {
    @Test void threeStylesTwoMetalsAndConvertedShapesCannotBreakEven() {
        int checked=0;
        for(String name:new String[]{"steel","alu"}) {
            var paths=new java.util.ArrayList<String>();
            paths.add(name+"_slope");
            for(String style:new String[]{"standard","wooden_top","grate_top"})
                for(String form:new String[]{"","stairs_","slab_"})paths.add(form+name+"_scaffolding_"+style);
            for(String path:paths) {
                var rule=lookup(PREFIX+path);
                boolean steel=name.equals("steel");
                var metal=IE+"ingot_"+(steel?"steel":"aluminum");
                assertTrue(rule.accepts(PREFIX+path,IE+path,metal,1,1,0.375),path);
                assertEquals(path.startsWith("slab_")?2:1,rule.batch());
                // Mirror IE addOutputToList's double -> int truncation, including the network round trip.
                double fraction=Double.longBitsToDouble(Double.doubleToLongBits(rule.amount()));
                int grains=(int)(fraction*9);
                assertEquals(steel?2:1,grains);
                // Even four whole blocks plus the 2:1 wire route are worth less than one emerald.
                assertTrue(4*grains*(steel?1:2)<9);
                assertFalse(rule.accepts(PREFIX+path,IE+path,metal,1,1,fraction/rule.batch()));
                checked++;
            }
        }
        assertEquals(20,checked);
    }

    @Test void unrelatedRecipesAndUnknownAlloysAreUntouched() {
        for(String name:new String[]{"steel_scaffolding","slab_steel_slope","treated_scaffolding",
                "alu_scaffolding_standard_extra","armor_steel_helmet","hammer","wire_aluminum_extra","component_steel",
                "slab_stairs_alu_scaffolding_standard"})assertNull(lookup(PREFIX+name));
        assertNull(lookup("another:recycling/steel_scaffolding_standard"));
        assertNull(lookup(IE+"arc_furnace/steel_scaffolding_standard"));
        var recipe=PREFIX+"steel_scaffolding_standard";
        var item=IE+"steel_scaffolding_standard";
        var rule=lookup(recipe);
        assertFalse(rule.accepts(recipe,"other:steel_scaffolding_standard",rule.ingot(),1,1,0.75));
        assertFalse(rule.accepts(recipe,item,"minecraft:iron_ingot",1,1,0.75));
        assertFalse(rule.accepts(recipe,item,rule.ingot(),2,1,0.75));
        assertFalse(rule.accepts(recipe,item,rule.ingot(),1,2,0.75));
        for(double n:new double[]{0,-1,0.2,Double.NaN,Double.POSITIVE_INFINITY})
            assertFalse(rule.accepts(recipe,item,rule.ingot(),1,1,n));
    }

    @Test void theBacktankCanReturnItsCopperBillButCannotSubsidizeTheNextOne() {
        var recipe=PREFIX+"copper_backtank";
        var rule=lookup(recipe);
        assertTrue(rule.accepts(recipe,"create:copper_backtank","minecraft:copper_ingot",1,1,12));
        assertEquals(9d,rule.amount());
        assertFalse(rule.accepts(recipe,"create:copper_backtank","minecraft:copper_ingot",1,1,9));
        assertFalse(rule.accepts(recipe,"other:copper_backtank","minecraft:copper_ingot",1,1,12));
        assertFalse(rule.accepts(recipe,"create:copper_backtank","minecraft:copper_ingot",1,2,12));
        assertNull(lookup(PREFIX+"netherite_backtank"));
    }

    @Test void slabBatchRespectsRemaindersWithoutMintingGrains() {
        int size=lookup(PREFIX+"slab_alu_scaffolding_standard").batch();
        assertEquals(new YieldPreview.Batch(0,1,1),YieldPreview.divide(1,size));
        assertEquals(new YieldPreview.Batch(31,1,0),YieldPreview.divide(63,size));
        assertEquals(new YieldPreview.Batch(32,0,0),YieldPreview.divide(64,size));
    }

    @Test void steelHelmetFieldQuoteDistinguishesThresholdFromDeduction() throws Exception {
        var rule=Maintenance.read(MaintenanceTest.input()).targets().get(IE+"armor_steel_helmet");
        var plan=Maintenance.plan(rule,231,173,0,4,30,false);
        assertEquals(new Maintenance.Quote(2,160,4),plan.full());
        assertEquals(plan.full(),plan.affordable());
        assertEquals("铁砧要求 4 级，神化预计扣 40 点经验",Maintenance.fee(4,30,false,true,n->n*(n+6)));
        assertEquals("铁砧要求 4 级，原版预计扣 4 级",Maintenance.fee(4,30,false,false,n->fail()));
        assertEquals("铁砧报价 4 级，创造模式免经验",Maintenance.fee(4,0,true,true,n->fail()));
    }

    @Test void noFakeVanillaQuoteOnMissingProvider() {
        var fee=Maintenance.fee(4,2,false,true,n->{throw new NoClassDefFoundError();});
        assertTrue(fee.contains("还差 2 级") && fee.contains("暂无法估算") && !fee.contains("原版"));
        assertEquals(fee,Maintenance.fee(4,2,false,true,n->0));
    }

    @Test void smallerRepairsCarryPriorWorkAndRequireRealMaterials() {
        var rule=new Maintenance.Rule("part",25,64,2,3);
        var reduced=Maintenance.plan(rule,200,140,3,3,5,false);
        assertEquals(new Maintenance.Quote(3,140,9),reduced.full());
        assertEquals(new Maintenance.Quote(1,50,5),reduced.affordable());
        assertNull(Maintenance.plan(rule,200,140,3,2,4,false).affordable());
        var poor=Maintenance.plan(rule,200,140,3,1,39,false);
        assertEquals(2,poor.missing());
        assertEquals(reduced.affordable(),poor.affordable());
        assertNull(Maintenance.plan(rule,200,140,3,0,0,true).affordable());
        assertEquals(reduced.full(),Maintenance.plan(rule,200,140,3,4,0,true).affordable());
        assertNull(Maintenance.plan(rule,200,0,0,1,4,false));
        assertNull(Maintenance.plan(rule,200,140,38,3,45,false));
    }

    @Test void actualPriceBothStacksAndCurrentStockLimitSingleOffer() {
        assertEquals(1,TradeDesk.availableTrades(16,3,20,24,8,0));
        assertEquals(5,TradeDesk.availableTrades(4,3,20,24,8,0));
        assertEquals(2,TradeDesk.availableTrades(4,3,20,24,8,6));
        assertEquals(1,TradeDesk.availableTrades(4,3,20,5,8,0));
        assertEquals(0,TradeDesk.availableTrades(4,3,20,2,8,0));
        assertEquals(0,TradeDesk.availableTrades(4,3,20,24,8,8));
        assertEquals(0,TradeDesk.availableTrades(0,3,20,24,8,0));
    }
}
