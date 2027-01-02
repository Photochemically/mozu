package dev.expedition.exchange.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.expedition.exchange.LimboRole;
import dev.expedition.exchange.LimboEffect;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Display.TextDisplay.TextRenderState;
import static dev.expedition.exchange.client.LimboShapes.*;

/** Client-only. Uses the current display transform and the level depth buffer, with no extra entities. */
public final class LimboRenderer {
    private LimboRenderer(){}
    private static final ResourceLocation STONE=ResourceLocation.parse("minecraft:textures/block/white_concrete.png");
    private static final ResourceLocation LIMBO=ResourceLocation.parse("dimdoors:limbo");
    private static final int[][] QUADS={{1,3,7,5},{4,6,2,0},{2,6,7,3},{0,1,5,4},{4,5,7,6},{0,2,3,1}};
    private static final Part[][] CACHE=new Part[LimboRole.COUNT*4*STEPS][];

    // Only small immutable geometry is cached. No entities, viewer identities or world references.
    private static final Part[][] ENTRY=new Part[LimboRole.COUNT*4*20][];
    private static final Part[][] FX=new Part[LimboEffect.values().length*4*40][];
    private static final Part[] EMPTY={};
    static Part[] figure(LimboRole role,int cue,float age){
        int signal=variant(role,cue);
        if(age<LimboMotion.arrival(role)){
            int key=(role.ordinal()*4+signal)*20+(int)age;
            if(ENTRY[key]==null)ENTRY[key]=LimboMotion.enter(role,signal,(int)age).toArray(Part[]::new);
            return ENTRY[key];
        }
        int step=(int)(age*(role==LimboRole.MOTH?2f:.75f))&(STEPS-1);
        int key=(role.ordinal()*4+signal)*STEPS+step;
        if(CACHE[key]==null)CACHE[key]=model(role,signal,step).toArray(Part[]::new);
        return CACHE[key];
    }
    static Part[] overlay(LimboEffect effect,int cue,int age){
        if(effect.looping)age%=effect.ticks;
        if(age>=effect.ticks)return EMPTY;
        int key=(effect.ordinal()*4+cue)*40+age;
        if(FX[key]==null)FX[key]=LimboMotion.effect(effect,cue,age).toArray(Part[]::new);
        return FX[key];
    }
    public static boolean draw(Display.TextDisplay actor,TextRenderState state,PoseStack poses,
                               MultiBufferSource buffers,int light){
        if(!LIMBO.equals(actor.level().dimension().location()))return false;
        var text=state.text();
        var role=LimboRole.identify(text);
        var fx=role==null?LimboEffect.identify(text):null;
        if(role==null && fx==null)return false;
        int cue=text.getString().charAt(0)&3;
        int tick=Math.max(0,actor.tickCount);
        Part[] parts=fx!=null?overlay(fx,cue,tick):figure(role,cue,tick+Minecraft.getInstance().getFrameTime());
        if(parts.length==0)return true;
        var out=buffers.getBuffer(RenderType.entitySolid(STONE));
        var pose=poses.last();
        for(var part:parts)drawPart(pose,out,light,part);
        return true;
    }
    static void drawPart(PoseStack.Pose pose,VertexConsumer out,int light,Part p){
        drawVolume(pose,out,light,p,160f);
    }
    // Display dioramas use 160 scene units per block. Physical entities already use world units.
    static void drawVolume(PoseStack.Pose pose,VertexConsumer out,int light,Part p,float unitsPerBlock){
        int c=p.color();
        for(int face=0;face<6;face++){
            double nx=face<2?p.ax():face<4?p.bx():p.cx();
            double ny=face<2?p.ay():face<4?p.by():p.cy();
            double nz=face<2?p.az():face<4?p.bz():p.cz();
            double norm=(face%2==0?1:-1)/Math.sqrt(nx*nx+ny*ny+nz*nz);
            for(int j=0;j<4;j++){
                int i=QUADS[face][j],a=(i&1)*2-1,b=(i&2)-1,d=((i&4)>>1)-1;
                float x=(float)(p.x()+a*p.ax()+b*p.bx()+d*p.cx())/unitsPerBlock;
                float y=(float)(p.y()+a*p.ay()+b*p.by()+d*p.cy())/unitsPerBlock;
                float z=(float)(p.z()+a*p.az()+b*p.bz()+d*p.cz())/unitsPerBlock;
                out.vertex(pose.pose(),x,y,z).color(c>>16,(c>>8)&255,c&255,255)
                    .uv(j==0 || j==3?0:1,j<2?1:0).overlayCoords(OverlayTexture.NO_OVERLAY).uv2(light)
                    .normal(pose.normal(),(float)(nx*norm),(float)(ny*norm),(float)(nz*norm)).endVertex();
            }
        }
    }
}
