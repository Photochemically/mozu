package dev.expedition.exchange.mixin;

import dev.expedition.exchange.LinePorts;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

@Pseudo
@Mixin(targets="blusunrize.immersiveengineering.api.multiblocks.blocks.registry.MultiblockBlockEntityDummy", remap=false)
abstract class LinePartMixin extends BlockEntity {
    private LinePartMixin(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    // Forge invokes this on both removal and chunk unload. IE delegates the capability
    // to the master, which can remain loaded after this individual part has gone.
    @Override public void invalidateCaps() {
        super.invalidateCaps();
        LinePorts.detach(this);
    }
}
