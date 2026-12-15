package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.BoardingRouteSearch.Cell;
import dev.expedition.bridge.domain.InteriorBlockRules.Type;
import dev.expedition.bridge.domain.IslandPlan;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.properties.SlabType;
import java.util.List;

/** The original west stair leads to the spiral. The sealed loft is not a required exit. */
final class DarkTowerRoute extends TowerRoute {
    interface Probe extends TowerRoute.Probe {
        boolean stair(Cell p,Direction direction);
        boolean floor(Cell p);
        boolean block(Cell p,String id);
    }

    private static final int[][] RING={{9,10},{9,11},{10,11},{11,11},{11,10},{11,9},{10,9},{9,9}};
    // Heights above template origin in half-block units. The last landing departs from the pattern.
    private static final int[] HEIGHTS={5,6,7,7,8,9,10,11,12,13,14,14,15,16,17,18};
    private final DarkTowerLayout tower;
    private final Probe world;
    private final DryPerimeterRoute ground;
    private int index;

    DarkTowerRoute(DarkTowerLayout tower,IslandPlan island,int exits,Probe world) {
        super(tower,world);
        this.tower=tower;
        this.world=world;
        ground=new DryPerimeterRoute(island,exits,world,List.of(),List.of(tower.at(1,1,10)),
                p->world.at(p.move(0,-1,0))==Type.SUPPORT && world.at(p.move(0,1,0))==Type.AIR
                    && (world.at(p)==Type.AIR || world.block(p,"minecraft:grass")));
        if(!world.stair(tower.at(2,1,10),tower.rotation().rotate(Direction.EAST)))
            throw new IllegalStateException("Missing original dark tower entrance stair");
        for(int x=2;x<=8;x++) {
            if(x>2 && !world.floor(tower.at(x,1,10)))throw new IllegalStateException("Missing tower floor");
            clear(x,2,10);
        }
        if(!world.floor(tower.at(6,27,9)))throw new IllegalStateException("Missing boss landing");
        clear(6,28,9);
        if(!world.block(tower.at(5,13,6),"minecraft:cobweb") ||
                !world.block(tower.at(4,23,12),"minecraft:brewing_stand"))
            throw new IllegalStateException("Changed tower web or brewing stand");
        chest(5,2,14,"basic_chest");
        cage(14,2,12,"born_in_chaos_v1:baby_skeleton",null);
        chest(6,7,15,"basic_chest");
        cage(13,7,6,"minecraft:zombie","minecraft:zombie");
        barrel(14,7,15,4);
        barrel(16,7,10,5);
        barrel(16,7,11,13);
        barrel(16,7,12,4);
        barrel(14,8,15,2);
        cage(6,9,8,"born_in_chaos_v1:decrepit_skeleton",null);
        chest(5,12,6,"chest_level_1",true);
        cage(13,12,6,"minecraft:spider","minecraft:spider");
        cage(9,13,14,"minecraft:cave_spider","minecraft:cave_spider");
        chest(10,17,4,"chest_level_1");
        cage(12,17,6,"minecraft:stray","minecraft:stray");
        cage(6,20,10,"minecraft:vex","minecraft:vex");
        chest(5,22,6,"chest_level_2");
        chest(14,22,15,"chest_level_2");
        chest(3,29,9,"chest_level_3");
        chest(10,29,17,"chest_level_3");
        barrel(6,33,7,3);
        barrel(6,33,8,4);
        barrel(12,33,14,18);
        barrel(14,33,8,5);
        chest(14,33,11,"chest_level_1");
        barrel(14,33,12,3);
        barrel(14,33,13,15);
        barrel(14,33,14,10);
        barrel(14,34,14,1);
        cage(10,35,11,"minecraft:spider","minecraft:spider");
    }

    private void clear(int x,int y,int z) {
        if(world.at(tower.at(x,y,z))!=Type.AIR || world.at(tower.at(x,y+1,z))!=Type.AIR)
            throw new IllegalStateException("Blocked tower passage at "+tower.at(x,y,z));
    }

    private static int height(int i) {
        return i>=60?i-4:HEIGHTS[i%16]+14*(i/16);
    }

    @Override public boolean getAsBoolean() {
        if(index==62)return ground.step();
        int[] point=RING[index%8];
        int height=height(index);
        int y=(height-1)/2;
        var p=tower.at(point[0],y,point[1]);
        if(!world.slab(p,height%2==0?SlabType.TOP:SlabType.BOTTOM))
            throw new IllegalStateException("Missing dark tower tread "+index+" at "+p);
        clear(point[0],y+1,point[1]);
        // A half-step up from a full-height tread also needs clearance over the trailing foot.
        if(index<61 && height%2==0 && height(index+1)>height) {
            var roof=p.move(0,3,0);
            if(world.at(roof)!=Type.AIR && !world.slab(roof,SlabType.TOP))
                throw new IllegalStateException("Blocked dark tower step transition at "+roof);
        }
        index++;
        return false;
    }
}
