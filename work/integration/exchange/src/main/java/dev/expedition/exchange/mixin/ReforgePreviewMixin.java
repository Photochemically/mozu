package dev.expedition.exchange.mixin;

import dev.expedition.exchange.EnhancementSafety;
import dev.shadowsoffire.apotheosis.adventure.socket.SocketHelper;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.spongepowered.asm.mixin.injection.ModifyArg;

@Pseudo
@Mixin(targets="dev.shadowsoffire.apotheosis.adventure.affix.reforging.ReforgingMenu",remap=false)
abstract class ReforgePreviewMixin {
    @ModifyArg(method="m_6199_(Lnet/minecraft/world/Container;)V",
            at=@At(value="INVOKE",target="Ldev/shadowsoffire/placebo/cap/InternalItemHandler;setStackInSlot(ILnet/minecraft/world/item/ItemStack;)V",
                    ordinal=0,remap=false),index=1,require=1,allow=1,remap=false)
    private ItemStack exchange$preview(ItemStack result) {
        return EnhancementSafety.preview(((AbstractContainerMenu)(Object)this).getSlot(0).getItem(),result,SocketHelper::getSockets);
    }
}
