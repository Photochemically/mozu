package dev.expedition.bridge.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.expedition.bridge.client.RiftFaceRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import org.dimdev.dimdoors.block.entity.EntranceRiftBlockEntity;
import org.dimdev.dimdoors.client.EntranceRiftBlockEntityRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.*;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value=EntranceRiftBlockEntityRenderer.class,remap=false)
abstract class RiftFaceMixin {
    @Inject(method="render(Lorg/dimdev/dimdoors/block/entity/EntranceRiftBlockEntity;F"
            +"Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;II)V",
            at=@At("HEAD"),cancellable=true,require=1,allow=1,remap=false)
    private void expedition$riftFace(EntranceRiftBlockEntity rift,float partial,PoseStack pose,
            MultiBufferSource buffers,int light,int overlay,CallbackInfo ci){
        if(RiftFaceRenderer.draw(rift,partial,pose,buffers))ci.cancel();
    }
}
