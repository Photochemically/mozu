package dev.expedition.bridge.mixin;

import dev.expedition.bridge.portal.PumpkinSummons;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Capture the real hand and actor before the native procedure drops the UseOnContext. */
@Pseudo
@Mixin(targets="net.mcreator.borninchaosv.item.TransmutingElixirItem",remap=false)
abstract class PumpkinItemMixin {
    @Inject(method={"useOn","m_6225_"},at=@At("HEAD"),cancellable=true,require=1,allow=1,remap=false)
    private void expedition$pumpkinItem(UseOnContext context,CallbackInfoReturnable<InteractionResult> cir){
        if(!(context.getLevel() instanceof ServerLevel level))return;
        Boolean result=PumpkinSummons.useElixir(level,context.getClickedPos(),context.getPlayer(),context.getItemInHand());
        if(result!=null)cir.setReturnValue(result?InteractionResult.SUCCESS:InteractionResult.FAIL);
    }
}
