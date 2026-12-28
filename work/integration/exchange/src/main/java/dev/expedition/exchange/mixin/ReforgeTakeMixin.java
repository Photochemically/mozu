package dev.expedition.exchange.mixin;

import dev.expedition.exchange.EnhancementSafety;
import dev.shadowsoffire.apotheosis.adventure.affix.reforging.ReforgingMenu;
import dev.shadowsoffire.apotheosis.adventure.socket.SocketHelper;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="dev.shadowsoffire.apotheosis.adventure.affix.reforging.ReforgingMenu$ReforgingResultSlot",remap=false)
abstract class ReforgeTakeMixin {
    @Shadow(remap=false) @Final private ReforgingMenu this$0;

    // A live stack or a dynamic socket provider may change while the preview is open.
    // Never override a native denial or touch the inventory, experience or random seed.
    @Inject(method="m_8010_(Lnet/minecraft/world/entity/player/Player;)Z",at=@At("HEAD"),
            cancellable=true,require=1,allow=1,remap=false)
    private void exchange$take(Player player,CallbackInfoReturnable<Boolean> cir) {
        var source=((AbstractContainerMenu)this$0).getSlot(0).getItem();
        var result=((Slot)(Object)this).getItem();
        if(EnhancementSafety.preview(source,result,SocketHelper::getSockets).isEmpty())
            cir.setReturnValue(false);
    }
}
