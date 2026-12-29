package dev.expedition.exchange;

import com.mojang.math.Transformation;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Brightness;
import net.minecraft.world.entity.Display.TextDisplay.Align;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LimboProjectionTest {
    @Test void everyProjectionDecodesWithTheNativeTransformationAndTextCodecs(){
        for(int i=0;i<48;i++){
            if(i/4==LimboImages.RELIC || i/4==LimboImages.SIGNS)continue;
            var tag=LimboImages.metadata(i);
            var xform=Transformation.EXTENDED_CODEC.parse(NbtOps.INSTANCE,tag.get("transformation")).result().orElseThrow();
            var light=Brightness.CODEC.parse(NbtOps.INSTANCE,tag.get("brightness")).result().orElseThrow();
            assertEquals(15,light.sky());assertEquals(15,light.block());
            int expected=switch(i/4){case 0,1,2 -> 7;case 7,8 -> 9;case 9 -> 16;default -> 12;};
            assertEquals(expected,xform.getScale().x(),0.001);
            assertEquals("center",tag.getString("billboard"));
            assertEquals(Align.CENTER,Align.CODEC.parse(NbtOps.INSTANCE,tag.get("alignment")).result().orElseThrow());
            assertEquals(0,tag.getInt("background"));
            var decoded=Component.Serializer.fromJson(tag.getString("text"));
            assertNotNull(decoded);
            assertEquals("expedition_exchange:limbo",decoded.getStyle().getFont().toString());
            assertEquals(0xe200+i,decoded.getString().charAt(0));
        }
    }
}
