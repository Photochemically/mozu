package dev.expedition.bridge.client;

import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.expedition.bridge.ExpeditionBridge;
import dev.expedition.bridge.portal.CombatCue;
import dev.expedition.bridge.portal.MechanicState;
import dev.expedition.bridge.portal.CombatCueChannel;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.dimdev.dimdoors.world.ModDimensions;
import java.util.*;
import static dev.expedition.bridge.client.CueTimeline.Icon;

/** One client-only, depth-tested pass for both vanilla and custom mob renderers. */
@Mod.EventBusSubscriber(modid=ExpeditionBridge.MOD_ID,value=Dist.CLIENT)
public final class CombatCueRenderer {
    private static final class Entry {
        final int entityId;
        final CueTimeline timeline=new CueTimeline();
        long received, sightAt=Long.MIN_VALUE;
        boolean visible;
        Entry(int entityId) { this.entityId=entityId; }
    }
    private record Visible(Mob mob,Vec3 feet,CueTimeline timeline,double distance) {}
    private static final Map<UUID,Entry> CACHE=new HashMap<>();
    private static final EnumMap<Icon,ResourceLocation> TEXTURES=new EnumMap<>(Icon.class);
    private static final MultiBufferSource.BufferSource BATCH=MultiBufferSource.immediate(new BufferBuilder(4096));
    static {
        for(var icon:Icon.values())TEXTURES.put(icon,ResourceLocation.fromNamespaceAndPath(
                ExpeditionBridge.MOD_ID,"textures/combat/"+icon.name().toLowerCase(Locale.ROOT)+".png"));
    }
    private CombatCueRenderer() {}

    @SubscribeEvent public static void receive(CombatCueChannel.Received event) {
        var level=Minecraft.getInstance().level;
        if(level==null || !level.dimension().equals(ModDimensions.DUNGEON))return;
        var update=event.update;
        var entry=CACHE.get(update.uuid());
        if(entry==null || entry.entityId!=update.entityId()) {
            if(update.cue().equals(CombatCue.EMPTY))return;
            entry=new Entry(update.entityId());
            CACHE.put(update.uuid(),entry);
        }
        entry.received=level.getGameTime();
        entry.timeline.update(update.cue(),update.pulse(),entry.received);
        if(entry.timeline.finished(entry.received))CACHE.remove(update.uuid());
    }

    @SubscribeEvent public static void leave(EntityLeaveLevelEvent event) {
        if(event.getLevel().isClientSide() && event.getEntity() instanceof Mob mob) {
            var old=CACHE.get(mob.getUUID());
            if(old!=null && old.entityId==mob.getId())CACHE.remove(mob.getUUID());
        }
    }
    @SubscribeEvent public static void logout(ClientPlayerNetworkEvent.LoggingOut event) { CACHE.clear(); }
    @SubscribeEvent public static void unload(LevelEvent.Unload event) {
        if(event.getLevel().isClientSide())CACHE.clear();
    }

    @SubscribeEvent public static void clientTick(TickEvent.ClientTickEvent event) {
        if(event.phase!=TickEvent.Phase.END || CACHE.isEmpty())return;
        var level=Minecraft.getInstance().level;
        if(level==null || !level.dimension().equals(ModDimensions.DUNGEON)) { CACHE.clear(); return; }
        long now=level.getGameTime();
        CACHE.entrySet().removeIf(item->{
            var e=item.getValue();
            if(e.timeline.finished(now))return true;
            var entity=level.getEntity(e.entityId);
            // Allow a short spawn-packet gap, but never paint an entity that reused a runtime id.
            return entity==null?now-e.received>40:!entity.isAlive() || !item.getKey().equals(entity.getUUID());
        });
    }

    @SubscribeEvent public static void render(RenderLevelStageEvent event) {
        if(event.getStage()!=RenderLevelStageEvent.Stage.AFTER_ENTITIES || CACHE.isEmpty())return;
        var mc=Minecraft.getInstance();
        if(mc.level==null || mc.player==null || mc.options.hideGui
                || !mc.level.dimension().equals(ModDimensions.DUNGEON))return;
        var camera=event.getCamera();
        var eye=camera.getPosition();
        var look=camera.getLookVector();
        long tick=mc.level.getGameTime();
        double time=tick+event.getPartialTick();
        var visible=new HashMap<UUID,Visible>();
        Mob focus=null;
        double best=0.996;
        for(var item:CACHE.entrySet()) {
            var e=item.getValue();
            if(!(mc.level.getEntity(e.entityId) instanceof Mob mob) || !item.getKey().equals(mob.getUUID())
                    || !mob.isAlive() || mob.isInvisibleTo(mc.player)
                    || mob.distanceToSqr(mc.player)>CombatCue.RANGE*CombatCue.RANGE
                    || !event.getFrustum().isVisible(mob.getBoundingBox().inflate(1.2)))continue;
            if(e.sightAt!=tick) {
                e.sightAt=tick;
                e.visible=mc.player.hasLineOfSight(mob);
            }
            if(!e.visible)continue;
            var feet=mob.getPosition(event.getPartialTick());
            var delta=feet.add(0,mob.getBbHeight()*0.68,0).subtract(eye);
            double length=delta.length();
            if(length<0.1)continue;
            double score=mc.crosshairPickEntity==mob?2:(delta.x*look.x+delta.y*look.y+delta.z*look.z)/length;
            if(score>best && !e.timeline.badges().isEmpty()) { focus=mob;best=score; }
            visible.put(item.getKey(),new Visible(mob,feet,e.timeline,length));
        }
        if(visible.isEmpty())return;
        var stack=event.getPoseStack();
        try {
            for(var v:visible.values()) {
                UUID id=v.timeline.cue().activeGuard();
                var guard=id==null?null:visible.get(id);
                if(guard!=null && guard.timeline.cue().guard() && v.feet.distanceToSqr(guard.feet)<=MechanicState.GUARD_RADIUS_SQUARED)
                    link(stack,camera,v,guard,time);
                UUID other=v.timeline.cue().activePartner();
                if(other!=null && v.mob.getUUID().compareTo(other)<0) {
                    var partner=visible.get(other);
                    if(partner!=null && v.mob.getUUID().equals(partner.timeline.cue().activePartner())
                            && v.feet.distanceToSqr(partner.feet)<=MechanicState.SYMBIOSIS_RADIUS_SQUARED)
                        bond(stack,camera,v,partner,time);
                }
                badges(stack,camera,mc.font,v,focus==v.mob,time);
            }
        } finally { BATCH.endBatch(); }
    }

    private static void billboard(PoseStack stack,Camera camera,Vec3 pos,float unit) {
        var eye=camera.getPosition();
        stack.pushPose();
        stack.translate(pos.x-eye.x,pos.y-eye.y,pos.z-eye.z);
        stack.mulPose(camera.rotation());
        stack.scale(-unit,-unit,unit);
    }

    /** A short strand of moving diamonds, only when both endpoints are visible and still in range. */
    private static void link(PoseStack stack,Camera camera,Visible a,Visible b,double t) {
        var start=b.feet.add(0,b.mob.getBbHeight()*0.68,0);
        var end=a.feet.add(0,a.mob.getBbHeight()*0.68,0);
        int n=Math.min(16,Math.max(3,(int)(start.distanceTo(end)*2.0)));
        double phase=(t%18)/18;
        for(int i=0;i<n;i++) {
            double u=(i+phase)/n;
            if(u<0.06 || u>0.94)continue;
            var pt=start.lerp(end,u).add(0,0.14*Math.sin(Math.PI*u),0);
            billboard(stack,camera,pt,0.009f);
            try {
                float size=i%3==0?15:9;
                quad(stack,Icon.SPARK,-size/2,-size/2,size,size,0,0,1,1,i%3==0?0xbfffff:0x41e3cc);
            } finally { stack.popPose(); }
        }
    }

    /** A single rose arc per visible pair. Pulses travel independently, including simultaneous hits. */
    private static void bond(PoseStack stack,Camera camera,Visible a,Visible b,double t) {
        var start=a.feet.add(0,a.mob.getBbHeight()*0.62,0);
        var end=b.feet.add(0,b.mob.getBbHeight()*0.62,0);
        int n=Math.min(16,Math.max(4,(int)(start.distanceTo(end)*2)));
        for(int i=1;i<n;i++) {
            float size=(float)(8+2*Math.cos(t*0.32-i*0.7));
            bead(stack,camera,start,end,(double)i/n,size,(i&1)==0?0xff6ab3:0xffb1dc);
        }
        float forward=a.timeline.transfer(t),back=b.timeline.transfer(t);
        if(forward<1)bead(stack,camera,start,end,forward,23,0xfff3e4);
        if(back<1)bead(stack,camera,start,end,1-back,23,0xfff3e4);
    }

    private static void bead(PoseStack stack,Camera camera,Vec3 a,Vec3 b,double u,float size,int tint) {
        billboard(stack,camera,a.lerp(b,u).add(0,-0.30*Math.sin(Math.PI*u),0),0.01f);
        try { spark(stack,0,0,size,tint); }
        finally { stack.popPose(); }
    }

    private static int schoolColor(CombatCue.School school) {
        return switch(school) {
            case MELEE -> 0xffcf86;
            case PROJECTILE -> 0x82f7bd;
            case EXPLOSION -> 0xff984d;
            case FIRE -> 0xff7272;
            case MAGIC -> 0xd69cff;
            case OTHER -> 0x90eaff;
        };
    }

    private static void badges(PoseStack stack,Camera camera,Font font,Visible v,boolean focus,double t) {
        CueTimeline fx=v.timeline;
        var list=fx.badges();
        float unit=(float)Math.min(0.043,0.022+v.distance*0.00063);
        double height=v.mob.getBbHeight()+(v.mob.hasCustomName()?0.82:0.47)+unit*4;
        billboard(stack,camera,v.feet.add(0,height,0),unit);
        try {
            for(int i=0;i<list.size();i++) {
                var badge=list.get(i);
                float x=(i-(list.size()-1)/2f)*20;
                float pulse=(float)(0.5+0.5*Math.sin(t*0.65));
                int color=badge.color();
                boolean warning=badge.icon()==Icon.FRENZY && fx.cue().frenzy()==CombatCue.Stage.WARNING
                        || badge.icon()==Icon.STRONG && fx.cue().strike()==CombatCue.Stage.WARNING;
                boolean active=badge.icon()==Icon.FRENZY && fx.cue().frenzy()==CombatCue.Stage.ACTIVE
                        || badge.icon()==Icon.STRONG && fx.cue().strike()==CombatCue.Stage.ACTIVE;
                float extra=warning?3*pulse:active?2:0;
                if(badge.icon()==Icon.TOUGH)extra+=5*fx.heart(t);
                if(badge.icon()==Icon.STRONG)extra+=6*fx.strike(t);
                if(badge.icon()==Icon.ARMOR)extra+=4*fx.flash(t);
                if(badge.icon()==Icon.ADAPTATION)extra+=4*fx.crystal(t);
                if(badge.icon()==Icon.SYMBIOSIS && fx.transfer(t)<1)extra+=3*(1-fx.transfer(t));
                float size=16+extra;
                quad(stack,badge.icon(),x-size/2,-size/2,size,size,0,0,1,1,0xffffff);
                if(badge.icon()==Icon.ARMOR) {
                    int lit=(fx.cue().armor()+19)/20;
                    for(int k=0;k<5;k++)rect(stack,x-7+k*3,9,2.5f,2,k<lit?(fx.flash(t)>0?0xffffff:0x82d8ff):0x38415a);
                }
                if(badge.icon()==Icon.ADAPTATION) {
                    int row=0;
                    for(var r:fx.cue().highest()) {
                        float y=9+row++*2;
                        rect(stack,x-8,y,16,1.5f,0x3a315d);
                        rect(stack,x-8,y,Math.max(1,16*r.percent()/100f),1.5f,schoolColor(r.school()));
                    }
                    if(fx.crystal(t)>0)burst(stack,x,fx.crystal(t),0xc6aeff);
                }
                if(warning) {
                    rect(stack,x-1,-15,2,4,color);
                    rect(stack,x-1,-10,2,1.5f,color);
                }
                if(active || (badge.icon()==Icon.GUARDIAN && fx.cue().projecting())) {
                    spark(stack,x-9,-5+2*pulse,5,color);
                    spark(stack,x+9,-5+2*pulse,5,color);
                }
                if(badge.icon()==Icon.STRONG && fx.strike(t)>0)burst(stack,x,fx.strike(t),0xffc750);
                if(badge.icon()==Icon.ARMOR && fx.flash(t)>0)burst(stack,x,fx.flash(t),0xbbecff);
            }
            if(focus && !list.isEmpty()) {
                var text=Component.empty();
                for(var badge:list) {
                    if(!text.getSiblings().isEmpty())text.append("  ");
                    var label=badge.icon()==Icon.ARMOR?Component.translatable("cue.expedition_bridge.armor",fx.cue().armor())
                            :Component.translatable("cue.expedition_bridge."+badge.label());
                    text.append(label.withStyle(style->style.withColor(badge.color())));
                    if(badge.icon()==Icon.ADAPTATION)for(var r:fx.cue().highest()) {
                        String key="cue.expedition_bridge.resist."+r.school().name().toLowerCase(Locale.ROOT);
                        text.append(" ").append(Component.translatable(key,r.percent())
                                .withStyle(style->style.withColor(schoolColor(r.school()))));
                    }
                }
                font.drawInBatch(text,-font.width(text)/2f,-27,0xffffffff,false,stack.last().pose(),BATCH,
                        Font.DisplayMode.NORMAL,0x960a101c,LightTexture.FULL_BRIGHT);
            }
        } finally { stack.popPose(); }
        float f=fx.shatter(t);
        if(f<1)shatter(stack,camera,v,f);
    }

    private static void shatter(PoseStack stack,Camera camera,Visible v,float f) {
        billboard(stack,camera,v.feet.add(0,v.mob.getBbHeight()*0.63,0),0.045f);
        try {
            float scale=17*(1-f*f);
            for(int i=0;i<4;i++) {
                int col=i%2,row=i/2;
                float x=(col*2-1)*(8+22*f);
                float y=(row*2-1)*(8+12*f)+22*f*f-8*f;
                quad(stack,Icon.ARMOR,x-scale/2,y-scale/2,scale,scale,col/2f,row/2f,(col+1)/2f,(row+1)/2f,0xffffff);
            }
            burst(stack,0,1-f,0x9beaff);
        } finally { stack.popPose(); }
    }

    private static void burst(PoseStack stack,float x,float strength,int color) {
        for(int i=0;i<6;i++) {
            double angle=i*Math.PI/3;
            float radius=10+(1-strength)*15;
            spark(stack,x+(float)Math.cos(angle)*radius,(float)Math.sin(angle)*radius,8*strength,color);
        }
    }
    private static void spark(PoseStack stack,float x,float y,float size,int tint) {
        quad(stack,Icon.SPARK,x-size/2,y-size/2,size,size,0,0,1,1,tint);
    }
    private static void rect(PoseStack stack,float x,float y,float w,float h,int tint) {
        quad(stack,Icon.PIXEL,x,y,w,h,0,0,1,1,tint);
    }

    private static void quad(PoseStack stack,Icon icon,float x,float y,float w,float h,
                             float u0,float v0,float u1,float v1,int tint) {
        var vertices=BATCH.getBuffer(RenderType.text(TEXTURES.get(icon)));
        var m=stack.last().pose();
        int color=tint|0xff000000;
        vertices.vertex(m,x,y,0).color(color).uv(u0,v0).uv2(LightTexture.FULL_BRIGHT).endVertex();
        vertices.vertex(m,x,y+h,0).color(color).uv(u0,v1).uv2(LightTexture.FULL_BRIGHT).endVertex();
        vertices.vertex(m,x+w,y+h,0).color(color).uv(u1,v1).uv2(LightTexture.FULL_BRIGHT).endVertex();
        vertices.vertex(m,x+w,y,0).color(color).uv(u1,v0).uv2(LightTexture.FULL_BRIGHT).endVertex();
    }
}
