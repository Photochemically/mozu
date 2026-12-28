package dev.expedition.exchange;

import static dev.expedition.exchange.WorkshopPrices.*;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class MarketLimitsTest {
    private static final String MC="minecraft:";
    private Offer iron(String job,int level,int base,int max,int xp){
        return new Offer(MC+job,level,MC+"iron_ingot",base,EM,1,true,true,max,xp,0.05f);
    }
    @Test void ironAndSteelPathsHaveTheSameFloorEvenOutsidePockets(){
        var steel=new Offer(IE+"machinist",2,IE+"ingot_steel",3,EM,1,true,true,12,10,0.05f);
        for(String smith:new String[]{"armorer","weaponsmith","toolsmith"}){
            var iron=iron(smith,2,4,12,10);
            assertTrue(MarketLimits.eligible(iron.job(),true,false));
            assertFalse(MarketLimits.eligible(iron.job(),false,true));
            for(var o:new Offer[]{iron,steel}){
                assertEquals(2,o.floor());
                assertTrue(o.tracked());
                for(int delta=-64;delta<=16;delta++)
                    assertEquals(Math.max(2,o.base()+delta),o.base()+o.adjusted(delta));
            }
        }
        assertTrue(MarketLimits.eligible(IE+"engineer",true,false));
        assertFalse(MarketLimits.eligible(IE+"outfitter",true,false));
        assertTrue(MarketLimits.eligible(IE+"outfitter",true,true));
        assertFalse(MarketLimits.eligible(MC+"farmer",true,true));
    }
    @Test void noBroadMetalOrProfessionMatching(){
        for(var o:java.util.List.of(iron("armorer",1,4,12,10),iron("cleric",2,4,12,10),
                iron("armorer",2,4,12,9),iron("toolsmith",2,4,4,10),iron("toolsmith",2,3,12,10),
                new Offer(IE+"machinist",2,IE+"ingot_steel",3,EM,1,false,true,12,10,.05f),
                new Offer(IE+"machinist",2,IE+"ingot_steel",3,EM,1,true,false,12,10,.05f),
                new Offer(IE+"machinist",2,IE+"ingot_steel",3,EM,2,true,true,12,10,.05f),
                new Offer(MC+"armorer",2,MC+"iron_ingot",4,EM,1,true,true,12,10,.2f))){
            assertEquals(-3,o.adjusted(-3));
            assertFalse(o.tracked());
        }
    }
    @Test void resaleProtectionDependsOnActualReturnAndNeverRaisesBase(){
        for(int grains=1;grains<=117;grains++){
            int price=MarketLimits.resaleFloor(grains,20);
            for(int n=1;n<=64;n++){
                assertTrue(grains*n/18<=price*n); // ingots or steel
                assertTrue((grains*n/9)*2/4<=price*n); // pressed rods
            }
        }
        assertEquals(4,MarketLimits.resaleFloor(72,9));
        assertEquals(0,MarketLimits.resaleFloor(0,9));
        assertEquals(2,MarketLimits.resaleFloor(54,2));
        assertEquals(7,MarketLimits.resaleFloor(117,20));
        var plate=new Offer(MC+"armorer",1,EM,9,MC+"iron_chestplate",1,true,true,12,1,.2f);
        assertEquals("iron",MarketLimits.resaleMetal(plate));
        assertEquals(-9,plate.adjusted(-9)); // no inferred floor from ID alone
        assertNull(MarketLimits.resaleMetal(new Offer(MC+"armorer",1,EM,9,MC+"iron_chestplate",1,true,false,12,1,.2f)));
        assertNull(MarketLimits.resaleMetal(new Offer(MC+"armorer",1,EM,9,MC+"iron_chestplate",1,true,true,12,2,.2f)));
        assertEquals("steel",MarketLimits.resaleMetal(new Offer(IE+"machinist",4,EM,33,IE+"drillhead_steel",1,true,true,3,30,.2f)));
    }
    @Test void bucketAndStandardToolQuotesRequireTheirExactVanillaChannel(){
        assertEquals("iron",MarketLimits.resaleMetal(new Offer(MC+"fisherman",1,EM,3,MC+"cod_bucket",1,true,true,16,1,.05f)));
        assertNull(MarketLimits.resaleMetal(new Offer(MC+"fisherman",1,EM,3,MC+"cod_bucket",1,true,true,16,1,.2f)));
        assertEquals("iron",MarketLimits.resaleMetal(new Offer(MC+"toolsmith",3,EM,22,MC+"iron_pickaxe",1,true,true,3,10,.2f)));
        assertNull(MarketLimits.resaleMetal(new Offer(MC+"toolsmith",2,EM,8,MC+"iron_pickaxe",1,true,true,3,10,.2f)));
        assertNull(MarketLimits.resaleMetal(new Offer(MC+"toolsmith",3,EM,23,MC+"iron_pickaxe",1,true,true,3,10,.2f)));
        assertFalse(MarketLimits.smith(MC+"fisherman"));
    }
    @Test void pairedWireAndRodRecoveryNeverCreatesAnIngot(){
        for(String name:new String[]{"stick_iron","iron_rod","stick_steel","stick_aluminum",
                "wire_copper","wire_aluminum","wire_electrum","wire_steel"}){
            var id=ArcRates.PREFIX+name;
            var r=ArcRates.lookup(id);
            var item=(name.equals("iron_rod")?"silentgear:":IE)+name;
            assertTrue(r.accepts(id,item,r.ingot(),1,1,1));
            assertFalse(r.accepts(id,item,r.ingot(),1,1,0.5));
            assertFalse(r.accepts(id,item,r.ingot(),1,1,0.3));
            assertFalse(r.accepts(id,item,r.ingot(),2,1,2));
            assertFalse(r.accepts(id,item,"minecraft:gold_ingot",1,1,1));
            assertFalse(r.accepts(id,"other:"+name,r.ingot(),1,1,1));
            assertEquals(4,(int)(9*r.amount()));
        }
    }
}
