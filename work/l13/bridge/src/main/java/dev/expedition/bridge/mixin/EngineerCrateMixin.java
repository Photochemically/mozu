package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.CrateAccess;
import net.minecraft.core.NonNullList;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;

@Pseudo
@Mixin(targets="blusunrize.immersiveengineering.common.blocks.wooden.WoodenCrateBlockEntity",remap=false)
public abstract class EngineerCrateMixin {
    @Inject(method="getInventory",at=@At("HEAD"),require=1,allow=1,remap=false)
    private void expedition$engineerList(CallbackInfoReturnable<NonNullList<ItemStack>> ci) {
        CrateAccess.unpack(this,false);
    }
    @Inject(method="getBlockEntityDrop",at=@At("HEAD"),require=1,allow=1,remap=false)
    private void expedition$engineerDrop(CallbackInfo ci) {
        CrateAccess.unpack(this,true);
    }
}
