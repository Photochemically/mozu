package dev.expedition.exchange;

import com.mojang.math.Transformation;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Brightness;
import net.minecraft.world.entity.Display.TextDisplay.Align;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LimboProjectionTest {
    @Test void markersRejectOrdinaryDisplaysWrongGlyphAndCompoundText() throws Exception {
        for(var role:LimboRole.values()){
            assertEquals(role.ordinal(),LimboImages.class.getDeclaredField(role.name()).getInt(null));
            var style=role.projection(0).getStyle();
            assertNull(LimboRole.identify(Component.literal("A").setStyle(style)));
            assertNull(LimboRole.identify(LimboImages.icon((role.glyph+1)%12,0).copy().setStyle(style)));
            assertNull(LimboRole.identify(role.projection(1).copy().append("!")));
            assertNull(LimboRole.identify(Component.literal(role.projection(0).getString())
                .withStyle(s->s.withInsertion(style.getInsertion()))));
        }
    }
    @Test void yawIsFixedAtPlacementAndFacesTheViewerInEveryQuadrant(){
        for(int a=0;a<360;a+=15){
            double x=Math.sin(Math.toRadians(a)),z=Math.cos(Math.toRadians(a));
            double yaw=Math.toRadians(-LimboRole.facing(x,z));
            assertEquals(x,Math.sin(yaw),1e-6);
            assertEquals(z,Math.cos(yaw),1e-6);
        }
    }
    @Test void finalCloseUpKeepsItsOwnScaleDespiteBorrowingTheReader(){
        var key=(LimboRole.COUNT+LimboEffect.CLOSE.ordinal())*4;
        var tag=LimboImages.metadata(key);
        var xform=Transformation.EXTENDED_CODEC.parse(NbtOps.INSTANCE,tag.get("transformation")).result().orElseThrow();
        assertEquals(12,xform.getScale().x(),0.001);
        assertEquals(12,xform.getScale().y(),0.001);
        assertEquals(12,xform.getScale().z(),0.001);
    }
    @Test void everyProjectionDecodesWithTheNativeTransformationAndTextCodecs(){
        for(int i=0;i<LimboRole.values().length*4;i++){
            var form=LimboRole.of(i/4);
            var tag=LimboImages.metadata(i);
            var xform=Transformation.EXTENDED_CODEC.parse(NbtOps.INSTANCE,tag.get("transformation")).result().orElseThrow();
            var light=Brightness.CODEC.parse(NbtOps.INSTANCE,tag.get("brightness")).result().orElseThrow();
            assertEquals(15,light.sky());assertEquals(15,light.block());
            int expected=form.reader()?24:form.scale;
            assertEquals(expected,xform.getScale().y(),0.001);
            assertEquals(expected,xform.getScale().z(),0.001);
            assertEquals(expected,xform.getScale().x(),0.001);
            assertEquals("fixed",tag.getString("billboard"));
            assertEquals(Align.CENTER,Align.CODEC.parse(NbtOps.INSTANCE,tag.get("alignment")).result().orElseThrow());
            assertEquals(0,tag.getInt("background"));
            var decoded=Component.Serializer.fromJson(tag.getString("text"));
            assertNotNull(decoded);
            assertEquals("expedition_exchange:limbo",decoded.getStyle().getFont().toString());
            assertEquals(0xe200+form.glyph*4+i%4,decoded.getString().charAt(0));
            assertSame(form,LimboRole.identify(decoded));
            var wire=new net.minecraft.network.FriendlyByteBuf(io.netty.buffer.Unpooled.buffer());
            try{
                wire.writeComponent(decoded);
                assertSame(form,LimboRole.identify(wire.readComponent()));
                assertEquals(0,wire.readableBytes());
            }finally{wire.release();}
            assertNull(LimboRole.identify(LimboImages.icon(form.glyph,i%4)));
        }
    }
}
