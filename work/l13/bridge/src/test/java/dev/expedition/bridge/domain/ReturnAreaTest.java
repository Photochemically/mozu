package dev.expedition.bridge.domain;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ReturnAreaTest {
    @Test void negativeCoordinatesUseFloorDivisionAndExactlyNineChunks() {
        var area=ReturnArea.around(new PortalRecord.Site("minecraft:overworld",-1,70,-17));
        assertEquals(new ReturnArea(-32,-48,15,-1),area);
        assertEquals(48,area.maxX()-area.minX()+1);assertEquals(48,area.maxZ()-area.minZ()+1);
        assertTrue(area.contains(-32,-48));assertTrue(area.contains(15,-1));assertFalse(area.contains(16,-1));
    }
    @Test void allDoorPositionsWithinTheSameChunkShareTheSameReturnArea() {
        assertEquals(ReturnArea.around(new PortalRecord.Site("minecraft:overworld",0,64,0)),
                ReturnArea.around(new PortalRecord.Site("minecraft:overworld",15,90,15)));
        assertNotEquals(ReturnArea.around(new PortalRecord.Site("minecraft:overworld",15,64,0)),
                ReturnArea.around(new PortalRecord.Site("minecraft:overworld",16,64,0)));
    }
    @Test void widerSearchCoversEveryOuterColumnExactlyOnceAcrossNegativeChunks() {
        var area=ReturnArea.around(new PortalRecord.Site(SourceDimensions.END,-1,65,-17));
        var outer=area.expanded();var visited=new java.util.HashSet<String>();
        area.search(123,null,(x,z)->{
            assertTrue(area.contains(x,z));assertTrue(visited.add(x+","+z));return java.util.Optional.empty();
        });
        assertEquals(48*48,visited.size());
        outer.search(123,area,(x,z)->{
            assertTrue(outer.contains(x,z));assertFalse(area.contains(x,z));
            assertTrue(visited.add(x+","+z));return java.util.Optional.empty();
        });
        assertEquals(80*80,visited.size());
    }
    @Test void fallbackFindsOnlySafeColumnInFarSouthEastCorner() {
        var primary=ReturnArea.around(new PortalRecord.Site(SourceDimensions.NETHER,0,65,0));
        var outer=primary.expanded();
        assertEquals("safe",outer.search(17,primary,(x,z)->x==47 && z==47
                ?java.util.Optional.of("safe"):java.util.Optional.empty()).orElseThrow());
    }
}
