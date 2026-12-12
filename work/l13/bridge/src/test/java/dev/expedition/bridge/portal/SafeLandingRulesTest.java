package dev.expedition.bridge.portal;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;
import static org.junit.jupiter.api.Assertions.*;

/** Pure landing rules for cross-dimension returns, exercised with a token map (no registry bootstrap). */
class SafeLandingRulesTest {
    private static final String AIR="air", GROUND="ground", LAVA="lava";

    private static Function<BlockPos,String> map(Map<BlockPos,String> blocks) {
        return p->blocks.getOrDefault(p,AIR);
    }

    @Test void netherLandingRejectsLavaBesideOrBelowTheFeet() {
        var feet=new BlockPos(10,40,10);
        var clear=new HashMap<BlockPos,String>();clear.put(feet.below(),GROUND);
        assertTrue(SafeLanding.clearOfLava(map(clear),LAVA::equals,feet));
        var beside=new HashMap<BlockPos,String>(clear);beside.put(feet.east(),LAVA);
        assertFalse(SafeLanding.clearOfLava(map(beside),LAVA::equals,feet));
        var below=new HashMap<BlockPos,String>(clear);below.put(feet.below(2),LAVA);
        assertFalse(SafeLanding.clearOfLava(map(below),LAVA::equals,feet));
        var far=new HashMap<BlockPos,String>(clear);far.put(feet.below(3),LAVA);
        assertTrue(SafeLanding.clearOfLava(map(far),LAVA::equals,feet),"three cells below is outside the margin");
    }
    @Test void endLandingRequiresAFullThreeByThreeSolidFooting() {
        var feet=new BlockPos(0,64,0);
        var full=new HashMap<BlockPos,String>();
        for(int dx=-1;dx<=1;dx++)for(int dz=-1;dz<=1;dz++)full.put(feet.offset(dx,-1,dz),GROUND);
        java.util.function.Predicate<BlockPos> solid=full::containsKey;
        assertTrue(SafeLanding.solidEndFooting(map(full),solid,feet));
        var missing=new HashMap<BlockPos,String>(full);missing.remove(feet.offset(1,-1,1));
        java.util.function.Predicate<BlockPos> partial=missing::containsKey;
        assertFalse(SafeLanding.solidEndFooting(map(missing),partial,feet),"rim block missing into the void");
    }
}
