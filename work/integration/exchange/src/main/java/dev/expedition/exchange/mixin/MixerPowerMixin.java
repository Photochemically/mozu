package dev.expedition.exchange.mixin;

import blusunrize.immersiveengineering.api.energy.AveragingEnergyStorage;
import dev.expedition.exchange.MixerPower;
import net.minecraft.nbt.CompoundTag;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets="blusunrize.immersiveengineering.common.blocks.multiblocks.logic.mixer.MixerLogic$State", remap=false)
abstract class MixerPowerMixin {
    @Shadow(remap=false) public abstract AveragingEnergyStorage getEnergy();

    @Inject(method="writeSaveNBT", at=@At("RETURN"), remap=false, require=1, allow=1)
    private void exchange$savePower(CompoundTag tag, CallbackInfo ci) {
        MixerPower.write(tag, getEnergy().serializeNBT());
    }

    @Inject(method="readSaveNBT", at=@At("RETURN"), remap=false, require=1, allow=1)
    private void exchange$loadPower(CompoundTag tag, CallbackInfo ci) {
        var storage = getEnergy();
        var saved = MixerPower.read(tag, storage.getMaxEnergyStored());
        if (saved != null) storage.deserializeNBT(saved);
    }
}
