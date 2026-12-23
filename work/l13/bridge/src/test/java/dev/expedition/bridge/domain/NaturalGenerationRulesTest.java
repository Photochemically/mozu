package dev.expedition.bridge.domain;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class NaturalGenerationRulesTest {
    @Test void singleDoorPlaceholderDoesNotMakeTheKeepEligibleForWorldSuppression(){
        var stub=new DungeonSpec("test:keep_kayra",DungeonSpec.Provider.WDA,KayraSite.TARGET,
                java.util.Set.of(1,2,3,4,5),1,BicPilot.ENVIRONMENT,1);
        assertThrows(IllegalArgumentException.class,()->new DungeonCatalog(true,java.util.List.of(stub),java.util.List.of(1,1,1,1,1)));
    }
    @Test void validOverworldDrawNeedsAnEnabledTargetAndNeverConsumesFunctionalBuildings() {
        String dim="minecraft:overworld",ns="dungeons_arise";
        var names=java.util.List.of("greenwood_pub","merchant_campsite","monastery","keep_kayra");
        var entries=names.stream().map(name->name.equals("keep_kayra")?KayraSite.spec():new DungeonSpec("test:"+name,DungeonSpec.Provider.WDA,ns+":"+name,
                java.util.Set.of(1,2,3,4,5),1,BicPilot.ENVIRONMENT,1)).toList();
        var on=new DungeonCatalog(true,entries,java.util.List.of(1,1,1,1,1));
        var off=new DungeonCatalog(false,entries,java.util.List.of());
        for(var name:names) {
            boolean allowed=name.equals("keep_kayra");
            assertEquals(allowed,NaturalGenerationRules.suppress(true,dim,ns,name));
            assertEquals(allowed,NaturalGenerationRules.consumeValidDraw(true,dim,ns,name,on));
            assertFalse(NaturalGenerationRules.consumeValidDraw(true,dim,ns,name,off));
            assertFalse(NaturalGenerationRules.consumeValidDraw(false,dim,ns,name,on));
            assertFalse(NaturalGenerationRules.consumeValidDraw(true,SourceDimensions.END,ns,name,on));
        }
        assertFalse(NaturalGenerationRules.consumeValidDraw(true,dim,ns,"missing",on));
        assertFalse(NaturalGenerationRules.deferred(dim,"dimdoors"));
    }
    @Test void suppressesWdaAndAllSevenNativeOverworldGatewayStructures() {
        assertTrue(NaturalGenerationRules.suppress(true,"minecraft:overworld","dungeons_arise","keep_kayra"));
        for(String name:new String[]{"enclosed_gateway","enclosed_endstone_gateway","enclosed_mud_gateway","enclosed_prismarine_gateway",
                "enclosed_quartz_gateway","enclosed_red_sandstone_gateway","enclosed_sandstone_gateway"})
            assertTrue(NaturalGenerationRules.suppress(true,"minecraft:overworld","dimdoors",name));
    }
    @Test void preservesDungeonAndUnknownDimensionsModsNativeFeaturesAndDisabledMode() {
        for(String dim:new String[]{"dimdoors:dungeon_pockets","other:overworld"}) {
            assertFalse(NaturalGenerationRules.suppress(true,dim,"dungeons_arise","keep_kayra"));
            assertFalse(NaturalGenerationRules.suppress(true,dim,"dimdoors","enclosed_gateway"));
        }
        assertFalse(NaturalGenerationRules.suppress(true,"minecraft:overworld","minecraft","village_plains"));
        assertFalse(NaturalGenerationRules.suppress(true,"minecraft:overworld","dimdoors","unrelated_structure"));
        assertFalse(NaturalGenerationRules.suppress(false,"minecraft:overworld","dungeons_arise","keep_kayra"));
    }
    @Test void suppressesWdaAndGatewaysInNetherAndEndAsManagedEntranceDimensions() {
        for(String dim:new String[]{"minecraft:the_nether","minecraft:the_end"}) {
            assertTrue(NaturalGenerationRules.suppress(true,dim,"dungeons_arise","keep_kayra"));
            assertTrue(NaturalGenerationRules.suppress(true,dim,"dimdoors","enclosed_gateway"));
        }
        assertFalse(NaturalGenerationRules.suppress(false,"minecraft:the_nether","dungeons_arise","keep_kayra"));
    }
}
