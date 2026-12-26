package dev.expedition.bridge.worldgen;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.SlabType;

/** Only the known C1 path, not an assertion that vanilla AI has walked it.
 * Coordinates are template local. No pathfinder, loads, block removal or POI queries here. */
final class FarmAccess {
    private FarmAccess(){}
    enum State { CLEAR,UNLOADED,WEB,BLOCKED }
    enum Step { ROOM,DOOR,LANDING,HALF,EARTH,PATH }
    record Routes(State room,State door,State stairs,State station,State field){
        State entrance(){return worse(room,worse(door,stairs));}
        State toJob(){return worse(entrance(),station);}
        State toField(){return worse(entrance(),field);}
    }
    interface Check { State at(int x,int y,int z,Step step); }
    private static State worse(State a,State b){return a.ordinal()>b.ordinal()?a:b;}
    private static State better(State a,State b){return a.ordinal()<b.ordinal()?a:b;}
    static Routes trace(Check check){
        // Two parallel aisles, with a possible crossing on every row. Neither the bed
        // nor the chest behind the south wall may be used to bypass the west exit.
        State left=State.BLOCKED,right=State.CLEAR;
        for(int z=4;z<=8;z++){
            State a=check.at(11,2,z,Step.ROOM),b=check.at(12,2,z,Step.ROOM);
            State l=worse(left,a),r=worse(right,b);
            left=better(l,worse(r,a));
            right=better(r,worse(l,b));
        }
        State door=check.at(10,2,8,Step.DOOR);
        State stairs=worse(check.at(9,2,8,Step.LANDING),
                worse(check.at(9,2,7,Step.HALF),check.at(9,1,6,Step.EARTH)));
        return new Routes(left,door,stairs,check.at(9,1,5,Step.PATH),
                worse(check.at(8,1,6,Step.EARTH),check.at(7,1,6,Step.PATH)));
    }
    static Routes inspect(ServerLevel level,FarmSite site){
        return trace((x,y,z,step)->pass(level,site.at(x,y,z),step,site.rotation().rotate(Direction.WEST)));
    }
    private static State pass(ServerLevel level,BlockPos pos,Step step,Direction west){
        var floor=FarmWork.loaded(level,pos.below());
        var feet=FarmWork.loaded(level,pos);
        var head=FarmWork.loaded(level,pos.above());
        if(floor==null||feet==null||head==null)return State.UNLOADED;
        if(feet.is(Blocks.COBWEB)||head.is(Blocks.COBWEB))return State.WEB;
        if(!floor.getFluidState().isEmpty()||!feet.getFluidState().isEmpty()||!head.getFluidState().isEmpty())return State.BLOCKED;
        boolean valid=switch(step){
            case ROOM -> floor.is(Blocks.SPRUCE_PLANKS);
            case DOOR -> floor.is(Blocks.BRICKS);
            case LANDING,HALF -> floor.is(Blocks.SPRUCE_SLAB)
                    &&floor.getValue(SlabBlock.TYPE)==(step==Step.HALF?SlabType.BOTTOM:SlabType.TOP);
            case EARTH,PATH -> floor.is(Blocks.DIRT_PATH)||floor.is(Blocks.DIRT)||floor.is(Blocks.COARSE_DIRT)||floor.is(Blocks.GRASS_BLOCK);
        };
        if(!valid)return State.BLOCKED;
        if(step==Step.DOOR)return matching(normalized(feet,DoubleBlockHalf.LOWER,west),normalized(head,DoubleBlockHalf.UPPER,west))
                ?State.CLEAR:State.BLOCKED;
        return clear(step,feet)&&clear(step,head)?State.CLEAR:State.BLOCKED;
    }
    // A2 and B both have grass on the coarse dirt at (9,1,6). It is
    // non-colliding; wet blocks, hazards and webs were rejected above.
    private static boolean clear(Step step,BlockState block){
        return open(step,block.isAir(),block.is(Blocks.GRASS)||block.is(Blocks.TALL_GRASS)||block.is(Blocks.FERN));
    }
    static boolean open(Step step,boolean air,boolean grass){
        return air||grass&&(step==Step.EARTH||step==Step.PATH);
    }
    private static BlockState normalized(BlockState part,DoubleBlockHalf half,Direction west){
        if(!part.is(Blocks.SPRUCE_DOOR)||part.getValue(DoorBlock.HALF)!=half||part.getValue(DoorBlock.FACING)!=west)return null;
        return part.setValue(DoorBlock.HALF,DoubleBlockHalf.LOWER);
    }
    private static boolean matching(BlockState lower,BlockState upper){return lower!=null&&lower==upper;}
    static boolean door(ServerLevel level,FarmSite f){
        return pass(level,f.at(10,2,8),Step.DOOR,f.rotation().rotate(Direction.WEST))==State.CLEAR;
    }
    static boolean bedside(ServerLevel level,FarmSite f){
        return pass(level,f.at(12,2,8),Step.ROOM,f.rotation().rotate(Direction.WEST))==State.CLEAR;
    }
    static boolean margin(ServerLevel level,FarmSite f,int z){
        return z>=3&&z<=10&&pass(level,f.at(7,1,z),Step.PATH,f.rotation().rotate(Direction.WEST))==State.CLEAR;
    }
}
