package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.HandlerPath;
import org.spongepowered.asm.mixin.*;

@Pseudo
@Mixin(targets="com.simibubi.create.content.contraptions.mounted.ItemHandlerModifiableFromIInventory",remap=false)
public abstract class CreateMountedPathMixin implements HandlerPath.Backing {
    @Shadow @Final private net.minecraft.world.Container inventory;
    @Override public Object expedition$source(){return inventory;}
}
