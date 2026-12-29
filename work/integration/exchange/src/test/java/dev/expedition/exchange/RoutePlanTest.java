package dev.expedition.exchange;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static dev.expedition.exchange.RoutePlan.*;

class RoutePlanTest {
    @Test void exactFormsDoNotCrossMetals(){
        String ie=WorkshopPrices.IE;
        for(String m:java.util.List.of("iron","copper","aluminum","steel","electrum")){
            var p=of(ie+"plate_"+m);
            assertEquals(Form.PLATE,p.form());
            assertEquals(m,p.metal());
            assertEquals(!m.equals("iron"),p.wire());
            assertEquals(!m.equals("copper")&&!m.equals("electrum"),p.rods());
            assertEquals(p.metal(),of(p.sheet()).metal());
        }
        assertEquals(Form.INGOT,of("minecraft:gold_ingot").form());
        for(String metal:java.util.List.of("gold","brass","nickel")){
            var raw=of(FactoryPlan.ingot(metal));
            assertFalse(raw.rods());
            assertFalse(raw.wire());
            assertEquals(metal,of(raw.sheet()).metal());
            assertEquals(metal,of(FactoryPlan.scrap(metal).get(0)).metal());
        }
        assertNull(of(ie+"plate_brass"));
        assertNull(of("create:gold_sheet"));
        assertNull(of("other:iron_sheet"));
        assertEquals(Form.NUGGET,of("create:copper_nugget").form());
        assertEquals(of("create:copper_nugget"),of(ie+"nugget_copper"));
        assertNotEquals(of(ie+"plate_iron"),of("create:iron_sheet"));
    }
    @Test void handPressAndSawAreAlternativesAndDoNotLoseRemainders(){
        for(int n=1;n<=64;n++){
            var hand=run(n,2,4,0,0);
            var press=run(n,1,2,2400,60);
            assertEquals(press.product(),hand.product()+2*hand.left());
            assertEquals(2*run(n,1,1,0,0).product(),run(n,1,2,0,50).product());
            var scrap=run(n,9,2,2400,60);
            assertEquals(n,scrap.product()/2*9+scrap.left());
            assertEquals(2400L*(n/9),scrap.fe());
            assertEquals(204800L*n,run(n,1,1,204800,400).fe());
        }
        assertEquals(0,run(8,9,2,2400,60).fe());
        assertEquals(128,run(64,1,2,2400,60).product());
        assertEquals(64L*Integer.MAX_VALUE,run(64,1,1,Integer.MAX_VALUE,400).fe());
        assertThrows(IllegalArgumentException.class,()->run(5,0,1,1200,60));
        assertThrows(IllegalArgumentException.class,()->run(5,1,2,-1,60));
    }
}
