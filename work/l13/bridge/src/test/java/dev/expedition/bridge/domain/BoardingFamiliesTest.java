package dev.expedition.bridge.domain;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.regex.Pattern;
import static org.junit.jupiter.api.Assertions.*;

class BoardingFamiliesTest {
    @Test void repeatedProbesMatchPreviousVanillaFamilyGrammar() {
        var grammar=Pattern.compile("[a-z_]+_(planks|log|wood|hyphae|stem|concrete|terracotta|wool)");
        for(String prefix:List.of("","a","dark_oak","stripped_dark_oak","_","a__","waxed","A","i2","a/b","m.b","mod:", "a-b"))
            for(String suffix:List.of("planks","log","wood","hyphae","stem","concrete","terracotta","wool","log2","concrete_powder","fence","stems")){
                var name=prefix+"_"+suffix;
                String id="minecraft:"+name;
                assertEquals(grammar.matcher(name).matches(),support(id,"",false,false),id);
                assertFalse(support("other:"+name,"",false,false));
                assertFalse(support(id,"",true,false));
                assertFalse(support(id,"",false,true));
            }
    }

    private static boolean support(String id,String slab,boolean wet,boolean block) {
        return BoardingBlockRules.classify(id,slab,wet,block)==BoardingRouteSearch.Block.SUPPORT;
    }

    @Test void slabsRailsStairsAndFluidsKeepTheirSeparateMeanings(){
        assertTrue(support("minecraft:oak_slab","top",false,false));
        assertFalse(support("minecraft:oak_slab","bottom",false,false));
        assertFalse(support("minecraft:oak_slab","top",true,false));
        assertEquals(InteriorBlockRules.Type.PASSABLE,InteriorBlockRules.classify("expedition_bridge:mine_rail","",false,false));
        assertEquals(InteriorBlockRules.Type.SUPPORT,InteriorBlockRules.classify("minecraft:oak_stairs","","top",false,false));
        assertEquals(InteriorBlockRules.Type.BLOCKED,InteriorBlockRules.classify("minecraft:oak_stairs","","bottom",false,false));
        assertEquals(BoardingRouteSearch.Block.WATER,BoardingBlockRules.classify("minecraft:water","",true,false));
    }
}
