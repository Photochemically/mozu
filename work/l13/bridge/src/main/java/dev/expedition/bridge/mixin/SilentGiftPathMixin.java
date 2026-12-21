package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.NativeTransfers;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;

@Pseudo
@Mixin(targets="net.silentchaos512.lib.util.PlayerUtils",remap=false)
public abstract class SilentGiftPathMixin {
    @Group(name="expedition$packageStoreReceipt",min=1,max=1)
    @Redirect(method="giveItem",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/entity/player/Inventory;add(Lnet/minecraft/world/item/ItemStack;)Z"),require=0,allow=1,remap=false)
    private static boolean expedition$packageStoreNamed(Inventory inv,ItemStack stack,Player player,ItemStack original){
        return NativeTransfers.receive(inv,stack,player,original,null);
    }

    @Group(name="expedition$packageStoreReceipt",min=1,max=1)
    @Redirect(method="giveItem",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/entity/player/Inventory;m_36054_(Lnet/minecraft/world/item/ItemStack;)Z"),require=0,allow=1,remap=false)
    private static boolean expedition$packageStoreSrg(Inventory inv,ItemStack stack,Player player,ItemStack original){
        return NativeTransfers.receive(inv,stack,player,original,null);
    }

    @Group(name="expedition$packageDropReceipt",min=1,max=1)
    @Redirect(method="giveItem",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/level/Level;addFreshEntity(Lnet/minecraft/world/entity/Entity;)Z"),require=0,allow=1,remap=false)
    private static boolean expedition$packageDropNamed(Level world,Entity entity,Player player,ItemStack original){
        boolean ok=world.addFreshEntity(entity);
        NativeTransfers.thrown(world,original,"starter",entity,ok);
        return ok;
    }

    @Group(name="expedition$packageDropReceipt",min=1,max=1)
    @Redirect(method="giveItem",at=@At(value="INVOKE",
            target="Lnet/minecraft/world/level/Level;m_7967_(Lnet/minecraft/world/entity/Entity;)Z"),require=0,allow=1,remap=false)
    private static boolean expedition$packageDropSrg(Level world,Entity entity,Player player,ItemStack original){
        boolean ok=world.addFreshEntity(entity);
        NativeTransfers.thrown(world,original,"starter",entity,ok);
        return ok;
    }
}
