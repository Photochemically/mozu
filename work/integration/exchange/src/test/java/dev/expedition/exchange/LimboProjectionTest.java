package dev.expedition.exchange;

import com.mojang.math.Transformation;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Brightness;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LimboProjectionTest {
    @Test void everyProjectionDecodesWithTheNativeTransformationAndTextCodecs(){
        for(int i=0;i<24;i++){
            var tag=LimboImages.metadata(i);
            var xform=Transformation.EXTENDED_CODEC.parse(NbtOps.INSTANCE,tag.get("transformation")).result().orElseThrow();
            var light=Brightness.CODEC.parse(NbtOps.INSTANCE,tag.get("brightness")).result().orElseThrow();
            assertEquals(15,light.sky());assertEquals(15,light.block());
            assertEquals(i<12?7:12,xform.getScale().x(),0.001);
            assertEquals("center",tag.getString("billboard"));
            assertEquals(0,tag.getInt("background"));
            var decoded=Component.Serializer.fromJson(tag.getString("text"));
            assertNotNull(decoded);
            assertEquals("expedition_exchange:limbo",decoded.getStyle().getFont().toString());
            assertEquals(0xe200+i,decoded.getString().charAt(0));
        }
    }
}
