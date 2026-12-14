package dev.expedition.bridge.domain;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Decision tables for the fixed "monsters must not destroy terrain" boundary. */
class EnvironmentDestructionPolicyTest {
    @Test void explosionBreakingFollowsPocketAndAttribution() {
        assertTrue(EnvironmentDestructionPolicy.explosionMayBreakBlocks(false,false),
                "outside pockets even unattributed explosions keep vanilla behaviour");
        assertTrue(EnvironmentDestructionPolicy.explosionMayBreakBlocks(false,true));
        assertFalse(EnvironmentDestructionPolicy.explosionMayBreakBlocks(true,false),
                "monster/modded explosions must not break terrain inside pockets");
        assertTrue(EnvironmentDestructionPolicy.explosionMayBreakBlocks(true,true),
                "player-attributed explosions (player or player-primed TNT) stay allowed");
    }

    @Test void mobGriefingDeniedOnlyInsidePocketsForNonPlayers() {
        assertTrue(EnvironmentDestructionPolicy.mobGriefingAllowed(false,false));
        assertTrue(EnvironmentDestructionPolicy.mobGriefingAllowed(false,true));
        assertFalse(EnvironmentDestructionPolicy.mobGriefingAllowed(true,false),
                "enderman pickup/creeper damage/wither breaking denied inside pockets");
        assertTrue(EnvironmentDestructionPolicy.mobGriefingAllowed(true,true),
                "hypothetical player-passing caller stays untouched");
    }

    @Test void livingDestructionDeniedOnlyInsidePocketsForNonPlayers() {
        assertTrue(EnvironmentDestructionPolicy.livingDestructionAllowed(false,false));
        assertTrue(EnvironmentDestructionPolicy.livingDestructionAllowed(false,true));
        assertFalse(EnvironmentDestructionPolicy.livingDestructionAllowed(true,false),
                "wither/dragon/zombie-door breaking denied inside pockets");
        assertTrue(EnvironmentDestructionPolicy.livingDestructionAllowed(true,true));
    }

    @Test void playerFreedomOutsidePocketsIsNeverReduced() {
        // Cross-check every flag combination outside a pocket: always allowed.
        for(boolean a:new boolean[]{false,true})
            for(boolean b:new boolean[]{false,true}) {
                assertTrue(EnvironmentDestructionPolicy.explosionMayBreakBlocks(false,a));
                assertTrue(EnvironmentDestructionPolicy.mobGriefingAllowed(false,b));
                assertTrue(EnvironmentDestructionPolicy.livingDestructionAllowed(false,b));
            }
    }

    @Test void monsterExplosionPerBlockDecisionClosesTheBoundaryGap() {
        // Permitted sources always keep every block, wherever it lies.
        for(boolean center:new boolean[]{false,true})
            for(boolean block:new boolean[]{false,true})
                assertTrue(EnvironmentDestructionPolicy.explosionBlockAllowed(center,block,true));
        // Monster explosion, center inside the pocket: no block survives.
        assertFalse(EnvironmentDestructionPolicy.explosionBlockAllowed(true,true,false));
        assertFalse(EnvironmentDestructionPolicy.explosionBlockAllowed(true,false,false));
        // Monster explosion, center outside: blocks inside a pocket are stripped (edge/under-island detonation).
        assertFalse(EnvironmentDestructionPolicy.explosionBlockAllowed(false,true,false));
        assertTrue(EnvironmentDestructionPolicy.explosionBlockAllowed(false,false,false),
                "blocks outside every pocket keep vanilla behaviour");
    }

    @Test void realBlockFilterIncludesMixedBoundariesAndLeavesPermittedSourcesAlone() {
        for(boolean center:java.util.List.of(true,false))for(boolean permitted:java.util.List.of(true,false)) {
            var blocks=new java.util.ArrayList<>(java.util.List.of(1,2,3,4));
            EnvironmentDestructionPolicy.protectExplosion(blocks,center,permitted,cell->{
                assertFalse(center || permitted,"no scans for trusted sources or inside centers");
                return cell%2==0;
            });
            assertEquals(permitted?java.util.List.of(1,2,3,4):center?java.util.List.of():java.util.List.of(1,3),blocks);
        }
        EnvironmentDestructionPolicy.protectExplosion(java.util.List.of(),false,false,i->{throw new AssertionError();});
    }
}
