package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.BoardingRouteSearch.Cell;
import dev.expedition.bridge.domain.InteriorBlockRules.Type;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.block.state.properties.SlabType;

record LookoutProbe(ServerLevel world,InteriorBlockProbe blocks) implements LookoutRoute.Probe {
    LookoutProbe(ServerLevel world) { this(world,new InteriorBlockProbe(world)); }
    public Type at(Cell p) { return blocks.at(p); }
    public boolean slab(Cell p,SlabType half) {
        var state=world.getBlockState(new BlockPos(p.x(),p.y(),p.z()));
        return state.is(Blocks.SPRUCE_SLAB) && state.getFluidState().isEmpty() && state.getValue(SlabBlock.TYPE)==half;
    }

    /** Never open a menu or access item slots, either would unpack pending loot. */
    public CompoundTag saved(Cell p) {
        var pos=new BlockPos(p.x(),p.y(),p.z());
        var state=world.getBlockState(pos);
        var block=world.getBlockEntity(pos);
        if(((state.is(Blocks.CHEST) || state.is(Blocks.BARREL)) && block instanceof RandomizableContainerBlockEntity)
                || (state.is(Blocks.SPAWNER) && block instanceof SpawnerBlockEntity))
            return block.saveWithId();
        throw new IllegalStateException("Missing lookout block entity at "+p);
    }
}
