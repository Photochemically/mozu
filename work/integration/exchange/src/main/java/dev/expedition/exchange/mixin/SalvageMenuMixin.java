package dev.expedition.exchange.mixin;

import dev.expedition.exchange.EnhancementSafety;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.entity.player.Player;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="dev.shadowsoffire.apotheosis.adventure.affix.salvaging.SalvagingMenu",remap=false)
abstract class SalvageMenuMixin {
    @Inject(method="findMatch",at=@At("HEAD"),cancellable=true,require=1,remap=false)
    private static void exchange$match(Level level,ItemStack stack,CallbackInfoReturnable<?> cir) {
        if(EnhancementSafety.protectedInput(stack)) cir.setReturnValue(null);
    }

    // salvageAll clears even an unmatched slot. Recheck all twelve before invoking it.
    @Inject(method="m_6366_(Lnet/minecraft/world/entity/player/Player;I)Z",at=@At("HEAD"),
            cancellable=true,require=1,remap=false)
    private void exchange$batch(Player player,int button,CallbackInfoReturnable<Boolean> cir) {
        if(button!=0) return;
        var menu=(AbstractContainerMenu)(Object)this;
        for(int i=0;i<12;i++) {
            var input=menu.getSlot(i).getItem();
            if(input.isEmpty()) continue;
            if(EnhancementSafety.protectedInput(input) || input.getCount()!=1 ||
                    dev.shadowsoffire.apotheosis.adventure.affix.salvaging.SalvagingMenu.findMatch(player.level(),input)==null) {
                if(!player.level().isClientSide) player.displayClientMessage(
                    Component.literal("第 "+(i+1)+" 格暂时无法拆解，请先取回该物品。"),true);
                cir.setReturnValue(false);
                return;
            }
        }
    }
}
