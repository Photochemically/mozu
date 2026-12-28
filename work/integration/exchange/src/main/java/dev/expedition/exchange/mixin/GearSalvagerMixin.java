package dev.expedition.exchange.mixin;

import dev.expedition.exchange.EnhancementSafety;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="net.silentchaos512.gear.block.salvager.SalvagerTileEntity",remap=false)
abstract class GearSalvagerMixin {
    @Inject(method="getRecipe",at=@At("HEAD"),cancellable=true,require=1,remap=false)
    private void exchange$gearSalvage(ItemStack input,CallbackInfoReturnable<?> cir) {
        if(EnhancementSafety.protectedInput(input)) cir.setReturnValue(null);
    }
}
