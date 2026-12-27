package dev.expedition.bridge.client;

import com.mojang.blaze3d.vertex.*;
import dev.expedition.bridge.ExpeditionBridge;
import dev.expedition.bridge.domain.BuildProgress.Stage;
import dev.expedition.bridge.domain.NaturalEntryPlan.Type;
import dev.expedition.bridge.portal.RiftFaceSync;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.*;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.dimdev.dimdoors.block.entity.EntranceRiftBlockEntity;

/** Draw in the same local plane as the DD model. No world writes, render-state changes or particle entities. */
@Mod.EventBusSubscriber(modid=ExpeditionBridge.MOD_ID,value=Dist.CLIENT)
public final class RiftFaceRenderer {
    private RiftFaceRenderer(){}
    private record Entry(RiftFaceSync.Face face,RiftMotion motion){}
    private static final RiftViews<Entry> views=new RiftViews<>();
    private static final Map<Type,ResourceLocation> textures=new EnumMap<>(Type.class);
    static {
        for(var type:Type.values())textures.put(type,ResourceLocation.fromNamespaceAndPath(
                ExpeditionBridge.MOD_ID,"textures/rift/"+type.name().toLowerCase(Locale.ROOT)+".png"));
    }
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event){views.clear();}
    @SubscribeEvent public static void unload(LevelEvent.Unload event){
        if(event.getLevel() instanceof net.minecraft.client.multiplayer.ClientLevel level)
            views.remove(level.dimension().location());
    }
    @SubscribeEvent public static void tick(net.minecraftforge.event.TickEvent.ClientTickEvent event){
        if(event.phase==net.minecraftforge.event.TickEvent.Phase.END&&!Minecraft.getInstance().isPaused())views.tick();
    }
    @SubscribeEvent public static void receive(RiftFaceSync.Received event){
        views.accept(event.view,(face,old)->old!=null&&old.face.equals(face)?old:new Entry(face,new RiftMotion()));
    }

    public static boolean draw(EntranceRiftBlockEntity rift,float partial,PoseStack pose,MultiBufferSource buffers){
        var pos=rift.getBlockPos();
        var mc=Minecraft.getInstance();
        var level=mc.level;
        if(level==null||rift.isRemoved()||rift.getLevel()!=level)return views.stale(rift);
        var dim=level.dimension().location();
        double distance=mc.gameRenderer.getMainCamera().getPosition().distanceToSqr(pos.getX()+.5,pos.getY()+1,pos.getZ()+.5);
        var entry=views.get(dim,pos);
        if(entry==null&&distance<=4)entry=views.crossing(dim,pos,rift);
        // Unload can precede the actual client level swap.
        if(entry==null)return views.departed(rift);
        var state=rift.getBlockState();
        var door=entry.face.door();
        if(!(state.getBlock() instanceof DoorBlock)||state.getValue(DoorBlock.HALF)!=DoubleBlockHalf.LOWER
                ||!entry.face.matches(BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString(),
                        BuiltInRegistries.BLOCK.getId(state.getBlock())))return false;
        if(distance>RiftFaceSync.RANGE*RiftFaceSync.RANGE)return false;
        if(distance<=4)views.remember(dim,pos,rift,entry);

        double now=level.getGameTime()+(double)partial;
        var progress=BuildCueRenderer.timeline(pos,door);
        boolean failed=entry.face.failed()||progress!=null&&progress.stage()==Stage.FAILED;
        boolean open=state.getValue(DoorBlock.OPEN);
        double reveal=entry.motion.aperture(open,now);
        double time=now+(pos.asLong()&255);
        int frame=RiftMotion.frame(time,failed,distance);
        double fill=progress!=null&&!progress.stage().terminal()?progress.value(now)/1000:-1;
        var texture=textures.get(door);
        pose.pushPose();
        try{
            rift.getTransformer().transform(pose);
            var solid=buffers.getBuffer(RenderType.entityCutoutNoCull(texture,false));
            float left=(float)((1-reveal)*.5);
            if(failed)panel(solid,pose,frame,2,0,1);
            else{
                if(left>0){
                    panel(solid,pose,frame,1,0,left);
                    panel(solid,pose,frame,1,1-left,1);
                }
                if(left<.5f)panel(solid,pose,frame,0,left,1-left);
            }
            int detail=switch(mc.options.particles().get()){case ALL->2;case DECREASED->1;case MINIMAL->0;};
            int count=RiftMotion.count(failed,detail,distance,open||fill>=0);
            if(count>0){
                var glow=buffers.getBuffer(RenderType.entityTranslucent(texture,false));
                for(int i=0;i<count;i++){
                    var m=RiftMotion.mote(door,i,time,fill);
                    float r=m.size()*.5f;
                    if(r<.004f)continue;
                    // Both approaches, including the outside of a closed door panel.
                    for(int side=-1;side<=1;side+=2)
                        quad(glow,pose,m.x()-r,m.x()+r,m.y()-r,m.y()+r,side*m.z(),
                                .55f/256,6.45f/256,96.55f/128,102.45f/128);
                }
            }
        }finally{pose.popPose();}
        return true;
    }

    private static void panel(VertexConsumer out,PoseStack pose,int frame,int row,float left,float right){
        float u=frame*16,v=row*32;
        quad(out,pose,.0125f+.975f*left,.0125f+.975f*right,.0125f,1.9875f,-.006f,
                (u+.05f+15.9f*left)/256,(u+.05f+15.9f*right)/256,(v+.05f)/128,(v+31.95f)/128);
    }
    private static void quad(VertexConsumer out,PoseStack pose,float l,float r,float b,float t,float z,
                             float u0,float u1,float v0,float v1){
        var transform=pose.last();
        vertex(out,transform,l,b,z,u0,v1);
        vertex(out,transform,r,b,z,u1,v1);
        vertex(out,transform,r,t,z,u1,v0);
        vertex(out,transform,l,t,z,u0,v0);
    }
    private static void vertex(VertexConsumer out,PoseStack.Pose p,float x,float y,float z,float u,float v){
        out.vertex(p.pose(),x,y,z).color(255,255,255,255).uv(u,v).overlayCoords(OverlayTexture.NO_OVERLAY)
                .uv2(LightTexture.FULL_BRIGHT).normal(p.normal(),0,0,1).endVertex();
    }
}
