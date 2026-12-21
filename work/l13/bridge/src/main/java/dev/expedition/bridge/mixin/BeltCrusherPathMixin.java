package dev.expedition.bridge.mixin;

import com.simibubi.create.content.kinetics.belt.transport.*;
import com.simibubi.create.content.kinetics.crusher.CrushingWheelControllerBlockEntity;
import dev.expedition.bridge.content.wda.MillFreight;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets="com.simibubi.create.content.kinetics.belt.transport.BeltCrusherInteractionHandler",remap=false)
public abstract class BeltCrusherPathMixin {
    @ModifyVariable(method="checkForCrushers",at=@At("STORE"),index=16,require=1,allow=1)
    private static CrushingWheelControllerBlockEntity expedition$crusher(CrushingWheelControllerBlockEntity tile,
            BeltInventory belt,TransportedItemStack token,float position){
        MillFreight.offer(token,token.stack,tile,tile.inventory);
        return tile;
    }
    @Inject(method="checkForCrushers",at=@At(value="INVOKE",target="Lcom/simibubi/create/content/kinetics/belt/BeltBlockEntity;notifyUpdate()V"),require=1,allow=1)
    private static void expedition$consumed(BeltInventory belt,TransportedItemStack token,float position,CallbackInfoReturnable<Boolean> ci){
        MillFreight.accept(token,token.stack);
    }
}
