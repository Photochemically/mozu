package dev.expedition.exchange.mixin;

import blusunrize.immersiveengineering.common.blocks.multiblocks.blockimpl.MultiblockBEHelperMaster;
import dev.expedition.exchange.LinePorts;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.util.LazyOptional;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="blusunrize.immersiveengineering.common.blocks.multiblocks.blockimpl.MultiblockBEHelperCommon", remap=false)
abstract class LinePortsMixin implements LinePorts.Holder {
    @Shadow(remap=false) @Final protected BlockEntity be;
    @Shadow(remap=false) protected abstract MultiblockBEHelperMaster<?> getMasterHelper();
    @Unique private LinePorts exchange$ports;

    // Only the machine logic result. Leave missing masters and secondary components alone.
    @Inject(method="getCapability", at=@At(value="RETURN", ordinal=2), cancellable=true, remap=false, require=1, allow=1)
    private <T> void exchange$guardPorts(Capability<T> cap, Direction side, CallbackInfoReturnable<LazyOptional<T>> ci) {
        var parent = ci.getReturnValue();
        if (!parent.isPresent()) return;
        if (exchange$ports == null) exchange$ports = new LinePorts();
        var view = exchange$ports.wrap(be, getMasterHelper(), cap, parent);
        if (view != parent) ci.setReturnValue(view);
    }

    @Override public void exchange$forgetPorts() {
        if (exchange$ports != null) exchange$ports.clear();
    }
}
