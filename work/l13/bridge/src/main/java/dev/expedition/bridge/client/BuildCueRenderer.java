package dev.expedition.bridge.client;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.expedition.bridge.ExpeditionBridge;
import dev.expedition.bridge.domain.BuildProgress.Stage;
import dev.expedition.bridge.portal.BuildCueSync;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.gui.Font;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderGuiEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

/** Depth-tested door display. Sparks are local sprites, never server particles or entities. */
@Mod.EventBusSubscriber(modid=ExpeditionBridge.MOD_ID,value=Dist.CLIENT)
public final class BuildCueRenderer {
    private record Entry(BuildCueSync.Update door, BuildCueTimeline animation) {
        int color() { return animation.stage()==Stage.FAILED ? 0xff535e : BuildCueTimeline.color(door.door()); }
        Component label(double time) {
            var stage=animation.stage();
            var name=Component.translatable("build.expedition_bridge."+stage.name().toLowerCase(Locale.ROOT));
            return stage.measured() || stage==Stage.READY ? name.append("  "+animation.percent(time)+"%") : name;
        }
    }

    private static final Map<BlockPos,Entry> ACTIVE=new HashMap<>();
    private static final int RANGE_SQ=BuildCueSync.RANGE*BuildCueSync.RANGE;
    private static final MultiBufferSource.BufferSource BATCH=MultiBufferSource.immediate(new BufferBuilder(4096));
    private static final ResourceLocation RAIL=texture("loading/filament"), KEY=texture("loading/keystone"),
            SPARK=texture("combat/spark");
    private static ResourceLocation texture(String name) {
        return ResourceLocation.fromNamespaceAndPath(ExpeditionBridge.MOD_ID,"textures/"+name+".png");
    }

    private BuildCueRenderer() {}

    static BuildCueTimeline timeline(BlockPos pos,dev.expedition.bridge.domain.NaturalEntryPlan.Type door){
        var entry=ACTIVE.get(pos);
        return entry!=null&&entry.door.door()==door?entry.animation:null;
    }

    @SubscribeEvent public static void receive(BuildCueSync.Received event) {
        var mc=Minecraft.getInstance();
        var world=mc.level;
        var msg=event.update;
        var pos=msg.pos();
        if(world==null || mc.player==null || !valid(mc,world,msg))return;
        long now=world.getGameTime();
        var old=ACTIVE.get(pos);
        if(old==null || old.door.door()!=msg.door()) {
            if(msg.progress().stage().terminal())return; // Never replay a finish for a new observer.
            ACTIVE.put(pos,new Entry(msg,new BuildCueTimeline(msg.progress(),now)));
        } else {
            if(msg.progress().stage()==Stage.READY && old.animation.stage()!=Stage.READY)
                world.playLocalSound(pos,SoundEvents.AMETHYST_BLOCK_CHIME,SoundSource.BLOCKS,0.42f,1.2f,false);
            old.animation.accept(msg.progress(),now);
        }
    }

    private static boolean valid(Minecraft mc,ClientLevel world,BuildCueSync.Update msg) {
        var p=msg.pos();
        return world.dimension().location().equals(msg.dimension())
                && mc.player.distanceToSqr(p.getX()+0.5,p.getY()+0.5,p.getZ()+0.5)<=RANGE_SQ
                && world.hasChunkAt(p)
                && BuiltInRegistries.BLOCK.getKey(world.getBlockState(p).getBlock()).toString().equals(msg.door().block);
    }

    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) { ACTIVE.clear(); }
    @SubscribeEvent public static void unload(LevelEvent.Unload event) {
        if(event.getLevel().isClientSide())ACTIVE.clear();
    }
    @SubscribeEvent public static void tick(TickEvent.ClientTickEvent event) {
        if(event.phase!=TickEvent.Phase.END || ACTIVE.isEmpty())return;
        var mc=Minecraft.getInstance();
        var world=mc.level;
        if(world==null || mc.player==null) { ACTIVE.clear();return; }
        ACTIVE.values().removeIf(e -> e.animation.expired(world.getGameTime()) || !valid(mc,world,e.door));
    }

    @SubscribeEvent public static void render(RenderLevelStageEvent event) {
        if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_ENTITIES || ACTIVE.isEmpty())return;
        var mc=Minecraft.getInstance();
        if(mc.level==null || mc.player==null || mc.options.hideGui)return;
        var stack=event.getPoseStack();
        var camera=event.getCamera();
        double now=mc.level.getGameTime()+event.getPartialTick();
        try {
            for(var entry:ACTIVE.values()) {
                var pos=entry.door.pos();
                if(!valid(mc,mc.level,entry.door) || !event.getFrustum().isVisible(new AABB(pos).inflate(1,2,1)))continue;
                double x=pos.getX()+0.5,y=pos.getY(),z=pos.getZ()+0.5;
                double distance=camera.getPosition().distanceToSqr(x,y+1,z);
                // A close-up version moves below the crosshair when the lintel is above the viewport.
                if(distance>4) {
                    billboard(stack,camera,x,y+2.23,z,(float)Math.min(0.036,0.014+Math.sqrt(distance)*0.0013));
                    try { gauge(stack,mc.font,entry,now); }
                    finally { stack.popPose(); }
                }
                var particles=mc.options.particles().get();
                if(particles!=ParticleStatus.MINIMAL && distance<256 && entry.animation.stage()!=Stage.FAILED) {
                    var state=mc.level.getBlockState(pos);
                    var facing=state.getOptionalValue(BlockStateProperties.HORIZONTAL_FACING).orElse(Direction.NORTH);
                    sparks(stack,camera,entry,facing,now,particles==ParticleStatus.ALL ? 6 : 2);
                }
            }
        } finally { BATCH.endBatch(); }
    }

    private static void billboard(PoseStack stack,Camera camera,double x,double y,double z,float unit) {
        var eye=camera.getPosition();
        stack.pushPose();
        stack.translate(x-eye.x,y-eye.y,z-eye.z);
        stack.mulPose(camera.rotation());
        stack.scale(-unit,-unit,unit);
    }

    private static void gauge(PoseStack stack,Font font,Entry e,double now) {
        int color=e.color();
        float fill=(float)(96*e.animation.value(now)/1000);
        for(int i=0;i<96;i+=16) {
            quad(stack,RAIL,i-48,-4,16,8,1,0,0.5f,0xffffff);
            float width=Math.min(16,fill-i);
            if(width>0)quad(stack,RAIL,i-48,-4,width,8,width/16,0.5f,1,color);
        }
        for(int side:new int[]{-1,1})quad(stack,KEY,side*50-8,-8,16,16,1,0,1,color);
        if(!e.animation.stage().terminal()) {
            // When a total is unknowable, sweep a small light above the rail without advancing it.
            boolean measured=e.animation.stage().measured();
            float x=measured ? fill-48 : (float)(42*Math.sin(now*0.14));
            float r=(float)(4+Math.sin(now*0.38));
            quad(stack,SPARK,x-r,(measured?0:-6)-r,2*r,2*r,1,0,1,0xffffff);
        }
        var text=e.label(now);
        font.drawInBatch(text,-font.width(text)/2f,-19,color|0xff000000,false,stack.last().pose(),BATCH,
                Font.DisplayMode.NORMAL,0xdf0a1020,LightTexture.FULL_BRIGHT);
    }

    private static void sparks(PoseStack stack,Camera camera,Entry e,Direction normal,double now,int count) {
        var p=e.door.pos();
        boolean ready=e.animation.stage()==Stage.READY;
        double age=e.animation.elapsed(now);
        if(ready && age>14)return;
        double fill=e.animation.value(now)/1000;
        double side=(camera.getPosition().x-p.getX()-0.5)*normal.getStepX()
                   +(camera.getPosition().z-p.getZ()-0.5)*normal.getStepZ();
        double offset=side<0 ? -0.54 : -0.23;
        for(int i=0;i<count;i++) {
            double t=(now/38.0+i*0.382)%1;
            double dx=(i%2==0 ? -1 : 1)*(0.53+0.045*Math.sin(now*0.18+i*2)+(ready?age*0.036:0));
            double y=ready ? 0.45+1.6*i/count+age*0.025 : 0.13+(0.32+fill*1.64)*t;
            float r=(float)(ready ? 0.095*(1-age/15) : 0.035+0.04*Math.sin(t*Math.PI));
            billboard(stack,camera,p.getX()+0.5+dx*normal.getStepZ()+offset*normal.getStepX(),
                    p.getY()+y,p.getZ()+0.5-dx*normal.getStepX()+offset*normal.getStepZ(),r);
            try { quad(stack,SPARK,-1,-1,2,2,1,0,1,i%3==0 ? 0xffffff : e.color()); }
            finally { stack.popPose(); }
        }
    }

    private static void quad(PoseStack stack,ResourceLocation texture,float x,float y,float w,float h,
                             float u,float v0,float v1,int tint) {
        var vertices=BATCH.getBuffer(RenderType.text(texture));
        var matrix=stack.last().pose();
        int color=tint|0xff000000;
        vertices.vertex(matrix,x,y,0).color(color).uv(0,v0).uv2(LightTexture.FULL_BRIGHT).endVertex();
        vertices.vertex(matrix,x,y+h,0).color(color).uv(0,v1).uv2(LightTexture.FULL_BRIGHT).endVertex();
        vertices.vertex(matrix,x+w,y+h,0).color(color).uv(u,v1).uv2(LightTexture.FULL_BRIGHT).endVertex();
        vertices.vertex(matrix,x+w,y,0).color(color).uv(u,v0).uv2(LightTexture.FULL_BRIGHT).endVertex();
    }

    @SubscribeEvent public static void closeUp(RenderGuiEvent.Post event) {
        if(ACTIVE.isEmpty())return;
        var mc=Minecraft.getInstance();
        if(mc.level==null || mc.player==null || mc.options.hideGui)return;
        var eye=mc.gameRenderer.getMainCamera().getPosition();
        Entry closest=null;
        double best=4;
        for(var e:ACTIVE.values()) {
            var p=e.door.pos();
            double d=eye.distanceToSqr(p.getX()+0.5,p.getY()+1,p.getZ()+0.5);
            if(d<=best && valid(mc,mc.level,e.door)) { closest=e;best=d; }
        }
        if(closest==null)return;
        var gui=event.getGuiGraphics();
        double now=mc.level.getGameTime()+event.getPartialTick();
        int x=gui.guiWidth()/2,y=gui.guiHeight()/2+34;
        var text=closest.label(now);
        int color=closest.color()|0xff000000;
        int half=Math.max(53,mc.font.width(text)/2+4);
        gui.fill(x-half,y-15,x+half,y+5,0xcd090e20);
        gui.drawCenteredString(mc.font,text,x,y-13,color);
        gui.fill(x-48,y-2,x+48,y+2,0xff354064);
        int fill=(int)(96*closest.animation.value(now)/1000);
        if(fill>0)gui.fill(x-48,y-2,x-48+fill,y+2,color);
        if(!closest.animation.stage().measured() && !closest.animation.stage().terminal()) {
            int light=x+(int)(44*Math.sin(now*0.14));
            gui.fill(light-1,y-3,light+2,y-1,0xffffffff);
        }
    }
}
