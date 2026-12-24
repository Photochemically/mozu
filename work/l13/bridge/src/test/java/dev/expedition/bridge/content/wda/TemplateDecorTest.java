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
    @Test void pubCorrectsOnlyTheTwoUpwardFramesAndKeepsContents(){
        for(int[] xyz:new int[][]{{-99,-32,-208},{-106,-32,-216}}){
            var tag=new CompoundTag();
            tag.putString("id","minecraft:item_frame");
            tag.putInt("TileX",xyz[0]);tag.putInt("TileY",xyz[1]);tag.putInt("TileZ",xyz[2]);
            tag.putByte("Facing",(byte)1);
            var food=new CompoundTag();food.putString("id","minecraft:cookie");tag.put("Item",food);
            var pos=new ListTag();
            for(double d:new double[]{-261.5,69.03125,236.5})pos.add(DoubleTag.valueOf(d));
            tag.put("Pos",pos);
            var copy=tag.copy();TemplateDecor.alignPubFrame(copy);
            assertEquals(-262,copy.getInt("TileX"));assertEquals(69,copy.getInt("TileY"));assertEquals(236,copy.getInt("TileZ"));
            assertEquals(food,copy.get("Item"));assertEquals(xyz[0],tag.getInt("TileX"));
            for(String other:new String[]{"Facing","TileZ","TileY","TileX","id","Pos"}){
                var unrelated=tag.copy();unrelated.remove(other);
                var before=unrelated.copy();TemplateDecor.alignPubFrame(unrelated);
                assertEquals(before,unrelated);
            }
        }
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
