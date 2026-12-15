package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.BoardingRouteSearch.Cell;
import dev.expedition.bridge.domain.InteriorBlockRules.Type;
import net.minecraft.world.level.block.state.properties.SlabType;
import java.util.List;

/** Follow the original spiral, one tread per work unit. No terrain writes or path carving. */
final class LookoutRoute extends TowerRoute {
    // Feet and headroom in half blocks, relative to the bottom of the template.
    private record Step(int x,int height,int z) {}
    private static final int[][] RING={{6,7},{7,7},{7,6},{7,5},{6,5},{5,5},{5,6},{5,7}};
    private static final String SPIRIT="born_in_chaos_v1:restless_spirit";
    private static final int TREADS=87;
    private final LookoutLayout tower;
    private final Probe world;
    private final DryPerimeterRoute ground;
    private Step last=new Step(6,2,8);
    private int index,landings;

    LookoutRoute(LookoutLayout tower,IslandPlan island,int exits,Probe world) {
        super(tower,world);
        this.tower=tower;
        this.world=world;
        ground=new DryPerimeterRoute(island,exits,world,List.of(tower.at(4,1,4)),List.of(tower.at(6,1,8)));
        chest(4,1,3,"basic_chest");
        chest(4,14,8,"basic_chest");
        chest(9,25,2,"basic_chest");
        chest(5,25,10,"chest_level_1");
        chest(4,34,5,"basic_chest");
        cage(4,10,4,SPIRIT,null);
        cage(10,25,3,"minecraft:spider","minecraft:spider");
        // The top cage starts with a spirit but its only subsequent candidate is a vex.
        cage(3,31,6,SPIRIT,"minecraft:vex");
        barrel(3,1,9,14);
        barrel(4,1,9,14);
        barrel(8,1,9,21);
        barrel(9,1,9,15);
        barrel(9,2,9,13);
        barrel(2,25,8,15);
        barrel(2,25,9,13);
        barrel(2,26,9,10);
    }

    @Override public boolean getAsBoolean() {
        if(index==TREADS)return ground.step();
        int[] point=RING[index%RING.length];
        var next=new Step(point[0],last.height,point[1]);
        if(!slab(next)) {
            next=new Step(point[0],last.height+1,point[1]);
            if(!slab(next))throw new IllegalStateException("Missing lookout tread "+index);
        }
        connect(last,next);
        last=next;
        index++;
        // Each branch ends immediately beside an unopened chest. The highest chest is on the spiral itself.
        if(next.equals(new Step(5,27,7))) {
            connect(next,new Step(5,28,8));
            landings++;
        } else if(next.equals(new Step(6,49,5))) {
            connect(next,new Step(6,49,4),new Step(6,50,3),new Step(7,50,3),new Step(8,50,3),new Step(9,50,3));
            landings++;
        } else if(next.equals(new Step(5,50,6))) {
            connect(next,new Step(4,49,6),new Step(4,49,7),new Step(4,49,8),new Step(4,50,9),new Step(5,50,9));
            landings++;
        } else if(next.equals(new Step(5,67,5)))landings++;
        if(index==TREADS && (landings!=4 || !next.equals(new Step(5,68,6))))
            throw new IllegalStateException("Incomplete lookout route");
        return false;
    }

    private boolean slab(Step step) {
        return world.slab(tower.at(step.x,(step.height-1)/2,step.z),
                step.height%2==0 ? SlabType.TOP : SlabType.BOTTOM);
    }

    private void connect(Step from,Step... path) {
        for(var to:path) {
            if(Math.abs(to.x-from.x)+Math.abs(to.z-from.z)!=1 || Math.abs(to.height-from.height)>1)
                throw new IllegalStateException("Disconnected lookout steps");
            int ceiling=Math.max(from.height,to.height)+4;
            clearance(from,ceiling);
            clearance(to,ceiling);
            from=to;
        }
    }

    private void clearance(Step step,int ceiling) {
        if(step.height%2==0 ? world.at(tower.at(step.x,step.height/2-1,step.z))!=Type.SUPPORT : !slab(step))
            throw new IllegalStateException("Unsupported lookout step "+step);
        for(int y=(step.height+1)/2;y*2<ceiling;y++) {
            var p=tower.at(step.x,y,step.z);
            // A top slab can form the ceiling if only the lower half of this cell is needed.
            if(world.at(p)!=Type.AIR && !(y*2+1==ceiling && world.slab(p,SlabType.TOP)))
                throw new IllegalStateException("Blocked lookout passage at "+p);
        }
    }
}
