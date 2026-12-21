package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.Freight;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.*;
import net.minecraft.world.item.ItemStack;
import com.simibubi.create.content.kinetics.belt.BeltBlockEntity;
import net.minecraft.world.entity.Entity;

@Pseudo
@Mixin(targets="com.simibubi.create.content.kinetics.belt.BeltBlock",remap=false)
public abstract class BeltEntryPathMixin {
    @Inject(method="lambda$entityInside$0",at=@At("HEAD"),require=1,allow=1)
    private static void expedition$beforeBelt(ItemStack stack,Entity item,BeltBlockEntity belt,CallbackInfo ci){
        Freight.direct(item);
    }
    @Inject(method="lambda$entityInside$0",at=@At("RETURN"),require=2,allow=2)
    private static void expedition$afterBelt(ItemStack stack,Entity item,BeltBlockEntity belt,CallbackInfo ci){
        Freight.finish(item);
    }
}
