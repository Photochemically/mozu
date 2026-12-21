package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.NativeTransfers;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(ItemEntity.class)
public abstract class ItemPickupReceiptMixin {
    @Group(name="expedition$pickupReceipt",min=1,max=1)
    @Redirect(method="playerTouch",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/entity/player/Inventory;add(Lnet/minecraft/world/item/ItemStack;)Z"),require=0,allow=1,remap=false)
    private boolean expedition$pickupNamed(Inventory inv,ItemStack stack,Player player){
        return NativeTransfers.receive(inv,stack,player,null,(ItemEntity)(Object)this);
    }

    @Group(name="expedition$pickupReceipt",min=1,max=1)
    @Redirect(method="m_6123_",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/entity/player/Inventory;m_36054_(Lnet/minecraft/world/item/ItemStack;)Z"),require=0,allow=1,remap=false)
    private boolean expedition$pickupSrg(Inventory inv,ItemStack stack,Player player){
        return NativeTransfers.receive(inv,stack,player,null,(ItemEntity)(Object)this);
    }
}
