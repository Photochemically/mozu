package dev.expedition.exchange.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import dev.expedition.exchange.client.LimboRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.DisplayRenderer;
import net.minecraft.world.entity.Display;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Use only the concrete overload. The erased bridge delegates to it. */
@Mixin(value=DisplayRenderer.TextDisplayRenderer.class,remap=false)
abstract class LimboDisplayMixin {
    private static final String SIGNATURE="(Lnet/minecraft/world/entity/Display$TextDisplay;"
        +"Lnet/minecraft/world/entity/Display$TextDisplay$TextRenderState;"
        +"Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;IF)V";

    @Inject(method={"renderInner"+SIGNATURE,"m_276924_"+SIGNATURE},at=@At("HEAD"),
            cancellable=true,remap=false,require=1,allow=1)
    private void exchange$figure(Display.TextDisplay actor,Display.TextDisplay.TextRenderState state,
            PoseStack poses,MultiBufferSource buffers,int light,float interpolation,CallbackInfo ci){
        if(LimboRenderer.draw(actor,state,poses,buffers,light))ci.cancel();
    }
}
