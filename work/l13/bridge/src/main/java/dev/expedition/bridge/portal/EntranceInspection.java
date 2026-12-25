package dev.expedition.bridge.portal;

import dev.expedition.bridge.domain.PortalRecord;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import org.dimdev.dimdoors.block.door.DimensionalDoorBlock;
import org.dimdev.dimdoors.block.entity.EntranceRiftBlockEntity;

/** Read only the recorded position and resident block entities. Never load a
 * chunk, materialize a rift or acquire ownership by matching a block name. */
public record EntranceInspection(State state,boolean doorPresent,boolean riftPresent) {
    public enum State { UNLOADED, CLEAR, MISMATCH, NO_RIFT, WRONG_TARGET, LOWER_ONLY, INTACT }
    public enum Action { WAIT, FINISH, REMOVE_LOWER, REMOVE_PAIR }

    static State classify(boolean empty,boolean lower,boolean pair,boolean openAbove,boolean rift,boolean linked) {
        if(empty)return State.CLEAR;
        if(!lower||(!pair&&!openAbove))return State.MISMATCH;
        if(!rift)return State.NO_RIFT;
        if(!linked)return State.WRONG_TARGET;
        return pair?State.INTACT:State.LOWER_ONLY;
    }
    public static EntranceInspection inspect(ServerLevel level,PortalRecord portal) {
        var site=portal.entrance();
        if(level==null||!site.dimension().equals(level.dimension().location().toString()))
            return new EntranceInspection(State.UNLOADED,false,false);
        var chunk=level.getChunkSource().getChunkNow(site.x()>>4,site.z()>>4);
        if(chunk==null)return new EntranceInspection(State.UNLOADED,false,false);
        var pos=new BlockPos(site.x(),site.y(),site.z());
        if(level.isOutsideBuildHeight(pos)||level.isOutsideBuildHeight(pos.above()))
            return new EntranceInspection(State.MISMATCH,false,false);
        var lower=chunk.getBlockState(pos);
        var upper=chunk.getBlockState(pos.above());
        boolean door=lower.getBlock() instanceof DimensionalDoorBlock;
        boolean expected=door&&portal.door().block.equals(BuiltInRegistries.BLOCK.getKey(lower.getBlock()).toString())
                &&lower.getValue(DoorBlock.HALF)==DoubleBlockHalf.LOWER;
        boolean pair=expected&&upper.is(lower.getBlock())&&upper.getValue(DoorBlock.HALF)==DoubleBlockHalf.UPPER
                &&lower.getValue(DoorBlock.FACING)==upper.getValue(DoorBlock.FACING);
        var entity=chunk.getBlockEntities().get(pos);
        var above=chunk.getBlockEntities().get(pos.above());
        boolean rift=entity instanceof EntranceRiftBlockEntity&&!entity.isRemoved();
        boolean linked=rift&&((EntranceRiftBlockEntity)entity).getDestination() instanceof ManagedEntranceTarget target
                &&portal.id().equals(target.portalId());
        boolean openAbove=upper.isAir()&&above==null;
        boolean empty=lower.isAir()&&entity==null&&openAbove;
        return new EntranceInspection(classify(empty,expected,pair,openAbove,rift,linked),
                door||upper.getBlock() instanceof DimensionalDoorBlock,rift||above instanceof EntranceRiftBlockEntity);
    }
    public Action retirement(PortalRecord record) {
        if(record.phase()!=PortalRecord.Phase.CLOSING||!record.kind().closesAfterVisit()
                ||!record.visits().allSafelyExited()||!record.livingVisitors().isEmpty())return Action.WAIT;
        return switch(state){
            case CLEAR -> Action.FINISH;
            case INTACT -> Action.REMOVE_PAIR;
            case LOWER_ONLY -> Action.REMOVE_LOWER;
            default -> Action.WAIT;
        };
    }

    /** Only called for recorded exits of an identity-checked pocket. */
    static int returnBlock(ServerLevel level,PortalRecord owner,PortalRecord.Site site,BlockPos pos){
        if(!site.dimension().equals(level.dimension().location().toString())
                ||level.isOutsideBuildHeight(pos)||level.isOutsideBuildHeight(pos.above()))return -1;
        var chunk=level.getChunkSource().getChunkNow(site.x()>>4,site.z()>>4);
        if(chunk==null)return -1;
        var lower=chunk.getBlockState(pos);
        var upper=chunk.getBlockState(pos.above());
        if(!(lower.getBlock() instanceof DimensionalDoorBlock)||!upper.is(lower.getBlock())
                ||lower.getValue(DoorBlock.HALF)!=DoubleBlockHalf.LOWER||upper.getValue(DoorBlock.HALF)!=DoubleBlockHalf.UPPER
                ||lower.getValue(DoorBlock.FACING)!=upper.getValue(DoorBlock.FACING)
                ||!(chunk.getBlockEntities().get(pos) instanceof EntranceRiftBlockEntity rift)||rift.isRemoved()
                ||!(rift.getDestination() instanceof ManagedExitTarget link)||!owner.id().equals(link.portalId()))return -1;
        return BuiltInRegistries.BLOCK.getId(lower.getBlock());
    }
}
