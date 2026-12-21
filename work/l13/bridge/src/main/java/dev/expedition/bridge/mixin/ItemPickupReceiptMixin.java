package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.NativeTransfers;
import dev.expedition.bridge.content.wda.GroundSensors;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraftforge.common.util.ITeleporter;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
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

    @Inject(method={"merge(Lnet/minecraft/world/entity/item/ItemEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/item/ItemEntity;Lnet/minecraft/world/item/ItemStack;)V","m_32017_(Lnet/minecraft/world/entity/item/ItemEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/item/ItemEntity;Lnet/minecraft/world/item/ItemStack;)V"},
            at=@At("HEAD"),require=1,allow=1,remap=false)
    private static void expedition$beforeMerge(ItemEntity dst,ItemStack base,ItemEntity src,ItemStack offered,CallbackInfo ci){
        GroundSensors.merging(dst,base,src,offered);
    }
    @Inject(method={"merge(Lnet/minecraft/world/entity/item/ItemEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/item/ItemEntity;Lnet/minecraft/world/item/ItemStack;)V","m_32017_(Lnet/minecraft/world/entity/item/ItemEntity;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/item/ItemEntity;Lnet/minecraft/world/item/ItemStack;)V"},
            at=@At("RETURN"),require=1,allow=1,remap=false)
    private static void expedition$afterMerge(ItemEntity dst,ItemStack base,ItemEntity src,ItemStack offered,CallbackInfo ci){
        GroundSensors.merged(dst,src);
    }
    @ModifyVariable(method="changeDimension(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraftforge/common/util/ITeleporter;)Lnet/minecraft/world/entity/Entity;",
            at=@At("STORE"),index=3,require=1,allow=1,remap=false)
    private Entity expedition$afterTravel(Entity result,ServerLevel target,ITeleporter teleporter){
        GroundSensors.travelled((ItemEntity)(Object)this,target,result);
        return result;
    }
}
