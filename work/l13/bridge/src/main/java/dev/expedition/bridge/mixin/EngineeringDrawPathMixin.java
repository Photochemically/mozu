package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.ExternalDraw;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets="blusunrize.immersiveengineering.common.blocks.metal.conveyors.ExtractConveyor",remap=false)
abstract class EngineeringDrawPathMixin {
    @Inject(method="lambda$tickServer$1",at=@At("HEAD"),require=1,allow=1)
    private void expedition$beforeConveyorDraw(net.minecraft.world.level.Level level,net.minecraftforge.items.IItemHandler inv,CallbackInfo ci){
        ExternalDraw.engineering(this,level,inv);
    }
    @ModifyVariable(method="lambda$tickServer$1",at=@At("STORE"),index=5,require=1,allow=1)
    private ItemEntity expedition$observeConveyorDrop(ItemEntity item){
        ExternalDraw.emitted(this,item);return item;
    }
    @Inject(method="lambda$tickServer$1",at=@At("RETURN"),require=2,allow=2)
    private void expedition$afterConveyorDraw(CallbackInfo ci){
        ExternalDraw.finish(this);
    }
}
