package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.NativeTransfers;
import net.minecraft.advancements.AdvancementRewards;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

@Mixin(AdvancementRewards.class)
public abstract class AdvancementReceiptMixin {
    @Group(name="expedition$awardReceipt",min=1,max=1)
    @Redirect(method="grant",at=@At(value="INVOKE",
            target="Lnet/minecraft/server/level/ServerPlayer;addItem(Lnet/minecraft/world/item/ItemStack;)Z"),require=0,allow=1,remap=false)
    private boolean expedition$awardNamed(ServerPlayer player,ItemStack stack){
        return NativeTransfers.award(player,stack);
    }

    @Group(name="expedition$awardReceipt",min=1,max=1)
    @Redirect(method="m_9989_",at=@At(value="INVOKE",
            target="Lnet/minecraft/server/level/ServerPlayer;m_36356_(Lnet/minecraft/world/item/ItemStack;)Z"),require=0,allow=1,remap=false)
    private boolean expedition$awardSrg(ServerPlayer player,ItemStack stack){
        return NativeTransfers.award(player,stack);
    }

    @Group(name="expedition$overflowReceipt",min=1,max=1)
    @Redirect(method="grant",at=@At(value="INVOKE",
            target="Lnet/minecraft/server/level/ServerPlayer;drop(Lnet/minecraft/world/item/ItemStack;Z)Lnet/minecraft/world/entity/item/ItemEntity;"),require=0,allow=1,remap=false)
    private ItemEntity expedition$overflowNamed(ServerPlayer player,ItemStack stack,boolean random){
        var drop=player.drop(stack,random);
        NativeTransfers.thrown(player.serverLevel(),stack,"advancement",drop,drop!=null);
        return drop;
    }

    @Group(name="expedition$overflowReceipt",min=1,max=1)
    @Redirect(method="m_9989_",at=@At(value="INVOKE",
            target="Lnet/minecraft/server/level/ServerPlayer;m_36176_(Lnet/minecraft/world/item/ItemStack;Z)Lnet/minecraft/world/entity/item/ItemEntity;"),require=0,allow=1,remap=false)
    private ItemEntity expedition$overflowSrg(ServerPlayer player,ItemStack stack,boolean random){
        var drop=player.drop(stack,random);
        NativeTransfers.thrown(player.serverLevel(),stack,"advancement",drop,drop!=null);
        return drop;
    }
}
