package dev.expedition.bridge.content.wda;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TemplateDecorTest {
    @Test void onlyTheActualTemplateWriteIsDecorativeAndItsScopeAlwaysCloses(){
        var level=new Object();var state=new Object();var other=new Object();
        var pos=new BlockPos(15,80,-16);
        assertFalse(TemplateDecor.decorative(level,pos,state));
        assertThrows(IllegalStateException.class,()->TemplateDecor.place(level,pos,state,()->{
            assertTrue(TemplateDecor.decorative(level,pos,state));
            assertFalse(TemplateDecor.decorative(other,pos,state));
            assertFalse(TemplateDecor.decorative(level,pos.east(),state));
            assertFalse(TemplateDecor.decorative(level,pos,other));
            assertFalse(TemplateDecor.place(level,pos.above(),other,()->{
                assertFalse(TemplateDecor.decorative(level,pos,state));
                assertTrue(TemplateDecor.decorative(level,pos.above(),other));
                return false;
            }));
            assertTrue(TemplateDecor.decorative(level,pos,state));
            throw new IllegalStateException("failed clip");
        }));
        assertFalse(TemplateDecor.decorative(level,pos,state));
        assertTrue(TemplateDecor.place(level,pos,state,()->true));
        assertFalse(TemplateDecor.decorative(level,pos,state));
    }
    @Test void onlyPaintingsTakeTheTransformedCoordinatesBeforeLoad(){
        var tag=new CompoundTag();var pos=new ListTag();
        for(double d:new double[]{-0.25,409.75,45})pos.add(DoubleTag.valueOf(d));
        tag.put("Pos",pos);tag.putInt("TileX",3520);tag.putString("id","minecraft:item_frame");
        var old=tag.copy();TemplateDecor.alignPainting(tag);
        assertEquals(old,tag);
        tag.putString("id","minecraft:painting");
        TemplateDecor.alignPainting(tag);
        assertEquals(-1,tag.getInt("TileX"));assertEquals(409,tag.getInt("TileY"));assertEquals(45,tag.getInt("TileZ"));
        assertEquals(pos,tag.get("Pos"));
    }
}
