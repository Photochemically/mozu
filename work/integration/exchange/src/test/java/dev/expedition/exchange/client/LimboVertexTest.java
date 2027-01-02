package dev.expedition.exchange.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.expedition.exchange.LimboRole;
import dev.expedition.exchange.LimboEffect;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Pass the live vertex path through Mojang's pose and packing methods without a graphics context. */
class LimboVertexTest {
    private static final class Capture implements VertexConsumer {
        final Vector3f[] vertices={new Vector3f(),new Vector3f(),new Vector3f(),new Vector3f()};
        final Vector3f normal=new Vector3f();
        int count,rgb;
        double lo=Double.POSITIVE_INFINITY,hi=Double.NEGATIVE_INFINITY,radius;
        @Override public VertexConsumer vertex(double x,double y,double z){
            lo=Math.min(lo,y);hi=Math.max(hi,y);radius=Math.max(radius,Math.hypot(x,z));
            vertices[count%4].set((float)x,(float)y,(float)z);return this;
        }
        @Override public VertexConsumer normal(float x,float y,float z){normal.set(x,y,z);return this;}
        @Override public VertexConsumer color(int r,int g,int b,int a){
            assertEquals(rgb,(r<<16)|(g<<8)|b);assertEquals(255,a);return this;
        }
        @Override public VertexConsumer uv(float u,float v){
            assertTrue((u==0||u==1)&&(v==0||v==1));return this;
        }
        @Override public VertexConsumer uv2(int u,int v){assertEquals(240,u);assertEquals(240,v);return this;}
        @Override public VertexConsumer overlayCoords(int u,int v){assertEquals(0,u);assertEquals(10,v);return this;}
        @Override public void defaultColor(int r,int g,int b,int a){fail();}
        @Override public void unsetDefaultColor(){fail();}
        @Override public void endVertex(){
            if(++count%4!=0)return;
            for(int i=0;i<4;i++){
                var a=new Vector3f(vertices[(i+1)%4]).sub(vertices[i]);
                var b=new Vector3f(vertices[(i+2)%4]).sub(vertices[i]);
                assertEquals(1,a.cross(b).normalize().dot(normal),1e-4);
            }
        }
    }
    @Test void theLastLightActuallyDrawsAtWorldScale(){
        for(int signal=0;signal<10;signal++)for(int t=0;t<32;t++){
            var pose=new PoseStack();
            pose.mulPose(new org.joml.Quaternionf().rotationY(.47f));
            if(signal%5==2)pose.mulPose(new org.joml.Quaternionf().rotationX((float)Math.toRadians(12)));
            var out=new Capture();
            for(var part:LightShape.body(signal,t)){
                out.rgb=part.color();
                LightRenderer.draw(pose.last(),out,0xf000f0,part);
            }
            assertEquals(24*LightShape.body(signal,t).length,out.count);
            assertTrue(out.lo>-.04 && out.lo<.25,"feet "+signal+" "+out.lo);
            assertTrue(out.hi>2.33 && out.hi<2.91,"crown "+signal+" "+out.hi);
            assertTrue(out.radius>.5 && out.radius<1.6,"arms "+signal+" "+out.radius);
        }
    }
    @Test void burstFacesAlsoKeepTheirNormalsThroughTheirFullLifetime(){
        var pose=new PoseStack();
        pose.mulPose(new org.joml.Quaternionf().rotationY(-.79f));
        pose.scale(9,9,9);
        var out=new Capture();
        for(var fx:LimboEffect.values())for(int cue=0;cue<4;cue++)for(int t=0;t<fx.ticks;t++)
            for(var part:LimboRenderer.overlay(fx,cue,t)){
                out.count=0;out.rgb=part.color();
                LimboRenderer.drawPart(pose.last(),out,0xf000f0,part);
                assertEquals(24,out.count);
            }
    }
    @Test void allSixFacesWindOutwardAfterClientRotationAndScale(){
        var pose=new PoseStack();
        pose.mulPose(new org.joml.Quaternionf().rotationY(1.25f));
        pose.scale(7,7,7);
        var out=new Capture();
        for(var role:LimboRole.values())for(int cue=0;cue<4;cue++)
            for(var part:LimboShapes.model(role,cue,6)){
                out.count=0;out.rgb=part.color();
                LimboRenderer.drawPart(pose.last(),out,0xf000f0,part);
                assertEquals(24,out.count);
            }
    }
}
