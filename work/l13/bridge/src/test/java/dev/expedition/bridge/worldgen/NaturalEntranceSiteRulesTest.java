package dev.expedition.bridge.worldgen;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;
import static org.junit.jupiter.api.Assertions.*;

/** Pure decision cores for nether and end site rules, exercised with a token map (no registry bootstrap). */
class NaturalEntranceSiteRulesTest {
    private static final String AIR="air", GROUND="ground", LAVA="lava", GATEWAY="gateway";

    private static Function<BlockPos,String> map(Map<BlockPos,String> blocks) {
        return p->blocks.getOrDefault(p,AIR);
    }
    private static java.util.function.Predicate<BlockPos> solid(Map<BlockPos,String> blocks) {
        return p->GROUND.equals(blocks.get(p));
    }
    private static java.util.function.Predicate<BlockPos> everywhere() { return p->true; }

    private static Map<BlockPos,String> platform(int radius,BlockPos center) {
        var blocks=new HashMap<BlockPos,String>();
        for(int dx=-radius;dx<=radius;dx++)for(int dz=-radius;dz<=radius;dz++)blocks.put(center.offset(dx,-1,dz),GROUND);
        return blocks;
    }
    /** Platform plus an eight-step walkway in every cardinal direction, so open-ground paths exist. */
    private static Map<BlockPos,String> connected(BlockPos center) {
        var blocks=platform(2,center);
        for(var d:new int[][]{{1,0},{-1,0},{0,1},{0,-1}})for(int step=1;step<=8;step++)blocks.put(center.offset(d[0]*step,-1,d[1]*step),GROUND);
        for(var d:new int[][]{{1,0},{-1,0},{0,1},{0,-1}})blocks.putAll(platform(1,center.offset(d[0]*8,0,d[1]*8)));
        return blocks;
    }

    @Test void netherRequiresSolidFiveByFivePlatformWithoutLavaInOrBelowTheGate() {
        var center=new BlockPos(100,40,100);
        var base=connected(center);
        assertTrue(NaturalEntranceSite.netherClearAt(map(base),solid(base),everywhere(),LAVA::equals,AIR::equals,center));
        var withLava=new HashMap<BlockPos,String>(base);withLava.put(center.offset(1,0,0),LAVA);
        assertFalse(NaturalEntranceSite.netherClearAt(map(withLava),solid(withLava),everywhere(),LAVA::equals,AIR::equals,center),"lava beside the gate column");
        var lavaBelow=new HashMap<BlockPos,String>(base);lavaBelow.put(center.offset(0,-2,0),LAVA);
        assertFalse(NaturalEntranceSite.netherClearAt(map(lavaBelow),solid(lavaBelow),everywhere(),LAVA::equals,AIR::equals,center),"lava two cells below the platform");
        var missing=new HashMap<BlockPos,String>(base);missing.remove(center.offset(2,-1,2));
        assertFalse(NaturalEntranceSite.netherClearAt(map(missing),solid(missing),everywhere(),LAVA::equals,AIR::equals,center),"platform corner missing");
    }
    @Test void netherRejectsIsolatedPlatformsAndThinPillars() {
        var center=new BlockPos(0,50,0);
        var lone=platform(2,center);
        // Open-ground direction check: no direction has eight solid steps when the platform is isolated.
        assertFalse(NaturalEntranceSite.netherClearAt(map(lone),solid(lone),everywhere(),LAVA::equals,AIR::equals,center));
        var pillar=new HashMap<BlockPos,String>(lone);
        for(var d:new int[][]{{1,0},{-1,0},{0,1},{0,-1}})for(int step=1;step<=8;step++)pillar.put(center.offset(d[0]*step,-1,d[1]*step),GROUND);
        assertFalse(NaturalEntranceSite.netherClearAt(map(pillar),solid(pillar),everywhere(),LAVA::equals,AIR::equals,center),"thin dead ends are not open ground");
        pillar.putAll(connected(center));
        assertTrue(NaturalEntranceSite.netherClearAt(map(pillar),solid(pillar),everywhere(),LAVA::equals,AIR::equals,center),"all four directions open");
        var lavaPath=new HashMap<BlockPos,String>(pillar);lavaPath.put(center.offset(3,0,0),LAVA);
        assertTrue(NaturalEntranceSite.netherClearAt(map(lavaPath),solid(lavaPath),everywhere(),LAVA::equals,AIR::equals,center),"blocked east path still leaves west");
    }
    @Test void netherChecksAvailabilityAndBoundsLikeTheLiveLevel() {
        var center=new BlockPos(0,50,0);var blocks=connected(center);
        java.util.function.Predicate<BlockPos> limited=p->Math.max(Math.abs(p.getX()),Math.abs(p.getZ()))<=6;
        assertFalse(NaturalEntranceSite.netherClearAt(map(blocks),solid(blocks),limited,LAVA::equals,AIR::equals,center),"path beyond the loaded area fails");
    }
    @Test void endRejectsTheMainIsland() {
        var center=new BlockPos(500,64,200);var blocks=platform(2,center);
        assertFalse(NaturalEntranceSite.endClearAt(map(blocks),solid(blocks),everywhere(),GATEWAY::equals,center));
    }
    @Test void endOuterIslandNeedsSolidPlatformAndNoNearbyGateways() {
        var center=new BlockPos(2000,64,3000);var blocks=platform(2,center);
        assertTrue(NaturalEntranceSite.endClearAt(map(blocks),solid(blocks),everywhere(),GATEWAY::equals,center));
        var withGateway=new HashMap<BlockPos,String>(blocks);withGateway.put(center.offset(4,1,0),GATEWAY);
        assertFalse(NaturalEntranceSite.endClearAt(map(withGateway),solid(withGateway),everywhere(),GATEWAY::equals,center),"gateway within five cells");
        var rim=new HashMap<BlockPos,String>(blocks);rim.remove(center.offset(2,-1,2));
        assertFalse(NaturalEntranceSite.endClearAt(map(rim),solid(rim),everywhere(),GATEWAY::equals,center),"island rim inside the platform");
    }
    @Test void endIgnoresGatewayDeeperThanThreeCellsAbove() {
        var center=new BlockPos(2000,64,3000);var blocks=platform(2,center);
        blocks.put(center.offset(0,4,0),GATEWAY); // dy=4 is outside the -1..3 window
        assertTrue(NaturalEntranceSite.endClearAt(map(blocks),solid(blocks),everywhere(),GATEWAY::equals,center));
    }
    @Test void blockedFeetOrHeadOnEveryWalkwayRejectsTheSite() {
        var center=new BlockPos(0,60,0);
        for(int dy=0;dy<2;dy++) {
            var blocks=connected(center);
            for(var d:new int[][]{{1,0},{-1,0},{0,1},{0,-1}})blocks.put(center.offset(d[0]*4,dy,d[1]*4),GROUND);
            assertFalse(NaturalEntranceSite.netherClearAt(map(blocks),solid(blocks),everywhere(),LAVA::equals,AIR::equals,center));
        }
    }

    @Test void unloadedGatewayColumnsAreNeverRead() {
        var center=new BlockPos(2013,60,0);var blocks=platform(2,center);
        assertFalse(NaturalEntranceSite.endClearAt(p->{
            assertTrue(p.getX()<2016,"read across unloaded chunk boundary");return map(blocks).apply(p);
        },solid(blocks),p->p.getX()<2016,GATEWAY::equals,center));
    }

    @Test void diagonalOuterIslandsUseHorizontalRadius() {
        var pos=new BlockPos(-850,60,850);var blocks=platform(2,pos);
        assertTrue(NaturalEntranceSite.endClearAt(map(blocks),solid(blocks),everywhere(),GATEWAY::equals,pos));
    }

    @Test void logicalRoofAndHeadroomBoundBothEntryAndReturn() {
        for(int height:new int[]{2,4}) {
            assertTrue(NetherTerrain.floor(0,128,200,height,y->y>=128).isEmpty());
            assertEquals(53,NetherTerrain.floor(0,128,200,height,y->y==53 || y>=128).orElseThrow());
            assertTrue(NetherTerrain.floor(0,128,4,height,y->y<1 || y+height>128).isEmpty());
        }
    }

    @Test void searchPrefersTheAnchorsOwnCaveLayerAndHonorsCustomHeights() {
        assertEquals(61,NetherTerrain.floor(0,128,60,2,y->y==80 || y==61 || y==12).orElseThrow());
        assertEquals(-1,NetherTerrain.floor(-64,64,-2,4,y->y==-1 || y>=64).orElseThrow());
        assertTrue(NetherTerrain.floor(0,4,1,4,y->true).isEmpty());
    }
    @Test void probesWaitForExactlyTheRequiredNeighborChunksEvenAtNegativePositions() {
        assertTrue(NaturalEntranceSite.probeReady("minecraft:overworld",2,13,(x,z)->x==0 && z==0));
        assertFalse(NaturalEntranceSite.probeReady("minecraft:the_end",-3,-3,(x,z)->x==-1 && z==-1));
        assertTrue(NaturalEntranceSite.probeReady("minecraft:the_end",-3,-3,(x,z)->x>=-1 && x<=0 && z>=-1 && z<=0));
        assertFalse(NaturalEntranceSite.probeReady("minecraft:the_nether",8,8,(x,z)->x>=0 && z>=0));
        assertTrue(NaturalEntranceSite.probeReady("minecraft:the_nether",8,8,(x,z)->Math.abs(x)<=1 && Math.abs(z)<=1));
    }
}
