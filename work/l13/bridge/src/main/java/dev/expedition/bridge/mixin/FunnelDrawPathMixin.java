package dev.expedition.bridge.mixin;

import dev.expedition.bridge.content.wda.ExternalDraw;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Pseudo
@Mixin(targets="com.simibubi.create.content.logistics.funnel.FunnelBlockEntity",remap=false)
abstract class FunnelDrawPathMixin {
    @Inject(method="activateExtractor",at=@At("HEAD"),require=1,allow=1)
    private void expedition$beforeFunnelDraw(CallbackInfo ci){
        ExternalDraw.funnel(this);
    }
    @ModifyVariable(method="activateExtractor",at=@At("STORE"),index=12,require=1,allow=1)
    private ItemEntity expedition$observeFunnelDrop(ItemEntity item){
        ExternalDraw.emitted(this,item);return item;
    }
    @Inject(method="activateExtractor",at=@At("RETURN"),require=7,allow=7)
    private void expedition$afterFunnelDraw(CallbackInfo ci){
        ExternalDraw.finish(this);
    }
}
