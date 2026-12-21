package dev.expedition.bridge.mixin;

import com.simibubi.create.content.kinetics.millstone.MillstoneBlockEntity;
import dev.expedition.bridge.content.wda.MillFreight;
import dev.expedition.bridge.content.wda.Freight;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Pseudo
@Mixin(targets="com.simibubi.create.content.kinetics.millstone.MillstoneBlock",remap=false)
public abstract class MillFreightPathMixin {
    @Inject(method="m_5548_",at=@At(value="INVOKE",target="Lnet/minecraftforge/items/IItemHandler;insertItem(ILnet/minecraft/world/item/ItemStack;Z)Lnet/minecraft/world/item/ItemStack;"),locals=LocalCapture.CAPTURE_FAILHARD,require=1,allow=1)
    private void expedition$fall(BlockGetter world,Entity entity,CallbackInfo ci,ItemEntity drop,MillstoneBlockEntity tile){
        if(tile.inputInv.getStackInSlot(0).isEmpty())Freight.millEnter(drop);
    }
    @Inject(method="m_5548_",at=@At("TAIL"),locals=LocalCapture.CAPTURE_FAILHARD,require=1,allow=1)
    private void expedition$inMill(BlockGetter world,Entity entity,CallbackInfo ci,ItemEntity drop,MillstoneBlockEntity tile){
        Freight.sawEntered(drop,tile.inputInv.getStackInSlot(0));
    }
    @Inject(method="lambda$use$0",at=@At("HEAD"),require=1,allow=1)
    private static void expedition$opening(Player player,MillstoneBlockEntity tile,CallbackInfo ci){
        MillFreight.beforeTake(tile,player,tile.inputInv,tile.outputInv);
    }
    @Inject(method="lambda$use$0",at=@At("TAIL"),require=1,allow=1)
    private static void expedition$taken(Player player,MillstoneBlockEntity tile,CallbackInfo ci){
        MillFreight.taken(tile,player);
    }
}
