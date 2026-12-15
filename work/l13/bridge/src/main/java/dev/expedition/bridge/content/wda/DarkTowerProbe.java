package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.BoardingRouteSearch.Cell;
import dev.expedition.bridge.domain.InteriorBlockRules.Type;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.properties.*;

record DarkTowerProbe(ServerLevel world, LookoutProbe common) implements DarkTowerRoute.Probe {
    DarkTowerProbe(ServerLevel world) { this(world,new LookoutProbe(world)); }
    private static BlockPos pos(Cell p) { return new BlockPos(p.x(),p.y(),p.z()); }
    public Type at(Cell p) { return common.at(p); }
    public CompoundTag saved(Cell p) { return common.saved(p); }

    public boolean block(Cell p,String id) {
        var state=world.getBlockState(pos(p));
        return state.getFluidState().isEmpty() && id.equals(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString());
    }
    public boolean floor(Cell p) {
        var pos=pos(p);
        var state=world.getBlockState(pos);
        return state.getFluidState().isEmpty() && !state.hasBlockEntity() && state.isFaceSturdy(world,pos,Direction.UP);
    }
    public boolean stair(Cell p,Direction direction) {
        var state=world.getBlockState(pos(p));
        return block(p,"born_in_chaos_v1:black_argillite_brick_stairs_n") && state.getBlock() instanceof StairBlock
                && state.getValue(StairBlock.HALF)==Half.BOTTOM && state.getValue(StairBlock.FACING)==direction
                && state.getValue(StairBlock.SHAPE)==StairsShape.STRAIGHT;
    }
    public boolean slab(Cell p,SlabType half) {
        var state=world.getBlockState(pos(p));
        return state.is(Blocks.DARK_OAK_SLAB) && state.getFluidState().isEmpty() && state.getValue(SlabBlock.TYPE)==half;
    }
}
