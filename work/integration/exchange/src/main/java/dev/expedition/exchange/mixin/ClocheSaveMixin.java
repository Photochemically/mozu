package dev.expedition.exchange.mixin;

import blusunrize.immersiveengineering.common.blocks.metal.ClocheBlockEntity;
import dev.expedition.exchange.ClocheCheckpoint;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets="blusunrize.immersiveengineering.common.blocks.metal.ClocheBlockEntity",remap=false)
abstract class ClocheSaveMixin {
    @Shadow private float growth;
    @Unique private final ClocheCheckpoint exchange$clocheState = new ClocheCheckpoint();

    // IE updates its GUI but can finish a crop without dirtying the chunk.
    // Mark just the loaded master chunk. No packet, comparator update or disk flush.
    @Inject(method="tickServer",at={@At("HEAD"),@At("RETURN")},remap=false,require=2,allow=2)
    private void exchange$clocheSave(CallbackInfo ci) {
        var machine = (ClocheBlockEntity)(Object)this;
        if (machine.dummy != 0) return;
        var items = machine.getInventory();
        if (!exchange$clocheState.changed(growth, machine.fertilizerAmount,
                machine.energyStorage.getEnergyStored(), machine.tank.getFluidAmount(),
                items.get(3).getCount(), items.get(4).getCount(),
                items.get(5).getCount(), items.get(6).getCount())) return;
        BlockEntity master = machine;
        var level = master.getLevel();
        if (level != null && !level.isClientSide) level.blockEntityChanged(master.getBlockPos());
    }
}
