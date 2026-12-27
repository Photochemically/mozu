package dev.expedition.bridge.portal;

import dev.expedition.bridge.domain.BlockBounds;
import net.minecraft.core.*;
import java.util.*;
import java.util.function.Predicate;

/** Keep the original entrance behind the visitor and reserve a clear step forward. No terrain edits. */
public final class EntryApproach {
    public record Choice(BlockPos feet,Direction forward) {}
    private static final List<Direction> DEFAULT=List.of(Direction.NORTH,Direction.EAST,Direction.SOUTH,Direction.WEST);
    // IslandPlan reserves its first perimeter exit east of the building. Prefer looking inward.
    private static final List<Direction> EAST_RIM=List.of(Direction.WEST,Direction.NORTH,Direction.SOUTH,Direction.EAST);
    private EntryApproach() {}

    /** Revalidate the exact corridor selected before dismount, never a newly chosen alternative. */
    static boolean stillClear(BlockPos door,BlockPos feet,Predicate<BlockPos> clear) {
        for(var direction:DEFAULT)for(int distance=1;distance<=2;distance++) {
            if(!door.relative(direction,distance).equals(feet))continue;
            for(int step=1;step<=distance+1;step++)if(!clear.test(door.relative(direction,step)))return false;
            return true;
        }
        return false;
    }
    public static Optional<Choice> find(BlockPos door,BlockBounds bounds,Predicate<BlockPos> clear) {
        return find(door,bounds,clear,false);
    }
    static Optional<Choice> find(BlockPos door,BlockBounds bounds,Predicate<BlockPos> clear,boolean eastRim) {
        return find(door,bounds,clear,eastRim,p->true);
    }
    // A teammate passing through the corridor must not disqualify a different landing in it.
    static Optional<Choice> find(BlockPos door,BlockBounds bounds,Predicate<BlockPos> clear,boolean eastRim,
                                 Predicate<BlockPos> available) {
        for(int distance=2;distance>=1;distance--)for(var facing:eastRim?EAST_RIM:DEFAULT) {
            boolean usable=true;
            for(int step=1;step<=distance+1;step++) {
                var p=door.relative(facing,step);
                if(!bounds.contains(p.getX(),p.getY(),p.getZ()) || !clear.test(p)){usable=false;break;}
            }
            if(usable && available.test(door.relative(facing,distance)))return Optional.of(new Choice(door.relative(facing,distance),facing));
        }
        return Optional.empty();
    }
}
