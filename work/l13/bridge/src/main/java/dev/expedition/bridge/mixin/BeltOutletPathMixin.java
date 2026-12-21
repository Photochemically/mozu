package dev.expedition.bridge.mixin;

import com.simibubi.create.content.kinetics.belt.transport.*;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import dev.expedition.bridge.content.wda.Freight;

@Pseudo
@Mixin(targets="com.simibubi.create.content.kinetics.belt.transport.BeltFunnelInteractionHandler",remap=false)
public abstract class BeltOutletPathMixin {
    @Inject(method="checkForFunnels",at=@At(value="INVOKE",ordinal=1,
            target="Lcom/simibubi/create/foundation/blockEntity/behaviour/inventory/InvManipulationBehaviour;insert(Lnet/minecraft/world/item/ItemStack;)Lnet/minecraft/world/item/ItemStack;"),require=1,allow=1)
    private static void expedition$beforeOutlet(BeltInventory belt,TransportedItemStack token,float next,CallbackInfoReturnable<Boolean> ci){
        Freight.beforeOutlet(token,token.stack);
    }
    @Inject(method="checkForFunnels",at=@At("RETURN"),require=1)
    private static void expedition$afterOutlet(BeltInventory belt,TransportedItemStack token,float next,CallbackInfoReturnable<Boolean> ci){
        Freight.afterOutlet(token,token.stack);
    }
}
