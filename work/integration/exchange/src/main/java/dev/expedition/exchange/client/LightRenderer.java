package dev.expedition.exchange.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.expedition.exchange.LastLight;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid="expedition_exchange",bus=Mod.EventBusSubscriber.Bus.MOD,value=Dist.CLIENT)
public final class LightRenderer extends EntityRenderer<LastLight> {
    private static final ResourceLocation STONE=ResourceLocation.parse("minecraft:textures/block/white_concrete.png");
    public LightRenderer(EntityRendererProvider.Context ctx){super(ctx);shadowRadius=.52f;}
    @SubscribeEvent public static void register(EntityRenderersEvent.RegisterRenderers event){
        event.registerEntityRenderer(LastLight.TYPE.get(),LightRenderer::new);
    }
    @Override public ResourceLocation getTextureLocation(LastLight actor){return STONE;}
    static void draw(PoseStack.Pose pose,com.mojang.blaze3d.vertex.VertexConsumer out,int light,LimboShapes.Part piece){
        boolean lit=(piece.color()>>16)>200;
        LimboRenderer.drawVolume(pose,out,lit?0xf000f0:light,piece,1f);
    }
    @Override public void render(LastLight actor,float yaw,float partial,PoseStack poses,MultiBufferSource batch,int light){
        poses.pushPose();
        poses.mulPose(Axis.YP.rotationDegrees(-yaw));
        var signal=actor.signal();
        float fade=actor.deathTime>0?Math.max(.02f,1-(actor.deathTime+partial)/20):Math.min(1,(actor.tickCount+partial+1)/20);
        poses.scale(fade,fade,fade);
        if(signal%5==2)poses.mulPose(Axis.XP.rotationDegrees(12));
        if(actor.deathTime>0)poses.mulPose(Axis.YP.rotationDegrees(actor.deathTime*15));
        var out=batch.getBuffer(RenderType.entitySolid(STONE));
        for(var piece:LightShape.body(signal,actor.tickCount))draw(poses.last(),out,light,piece);
        poses.popPose();
        super.render(actor,yaw,partial,poses,batch,light);
    }
}
