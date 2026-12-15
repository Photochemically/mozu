package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.BoardingRouteSearch.Cell;
import dev.expedition.bridge.domain.InteriorBlockRules.Type;
import net.minecraft.core.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.properties.*;

record CaravanProbe(ServerLevel world, InteriorBlockProbe blocks) implements CaravanRoute.Probe {
    CaravanProbe(ServerLevel world) { this(world,new InteriorBlockProbe(world)); }
    public Type at(Cell p) { return blocks.at(p); }
    public boolean originalChest(Cell p) {
        var pos=new BlockPos(p.x(),p.y(),p.z());
        return world.getBlockState(pos).is(Blocks.CHEST) && world.getBlockState(pos.above()).isAir()
                && world.getBlockEntity(pos) instanceof RandomizableContainerBlockEntity chest
                && "minecraft:chests/shater".equals(chest.saveWithoutMetadata().getString("LootTable"));
    }
    public boolean spruceStep(Cell p, Direction facing) {
        var state=world.getBlockState(new BlockPos(p.x(),p.y(),p.z()));
        return state.is(Blocks.SPRUCE_STAIRS) && state.getFluidState().isEmpty()
                && state.getValue(StairBlock.HALF)==Half.BOTTOM && state.getValue(StairBlock.FACING)==facing
                && state.getValue(StairBlock.SHAPE)==StairsShape.STRAIGHT;
    }
    public boolean mangroveDoor(Cell p, Direction facing) { return blocks.door(p,Blocks.MANGROVE_DOOR,facing); }
}
