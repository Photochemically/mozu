package dev.expedition.exchange;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.world.phys.Vec3;

class EchoMemoryTest {
    private static CompoundTag old(){
        var saved=new CompoundTag();
        saved.putString("id","minecraft:echo_shard");saved.putByte("Count",(byte)1);
        var tag=new CompoundTag();tag.putBoolean(WorldRules.RELIC,true);
        saved.put("tag",tag);return saved;
    }
    @Test void invalidAndAmbiguousStacksCannotBeExchanged(){
        for(int i=0;i<8;i++){
            var s=old();
            switch(i){
                case 0->s.remove("tag");
                case 1->s.getCompound("tag").putInt(WorldRules.RELIC,1);
                case 2->s.putString("id","minecraft:amethyst_shard");
                case 3->s.putByte("Count",(byte)2);
                case 4->s.putByte("Count",(byte)0);
                case 5->s.put("ForgeCaps",new CompoundTag());
                case 6->s.getCompound("tag").putByte(WorldRules.RELIC,(byte)2);
                case 7->s.putInt("Count",1);
            }
            var copy=s.copy();assertNull(EchoMemory.upgrade(s));assertEquals(copy,s);
        }
    }
    @Test void conversionKeepsUserNameExtrasAndInputAndDoesNotReconvert(){
        var s=old();var tag=s.getCompound("tag");
        var display=new CompoundTag();
        display.putString("Name","custom");display.put("Lore",EchoMemory.oldLore());
        tag.put("display",display);tag.putInt("other",3);
        var copy=s.copy();var converted=EchoMemory.upgrade(s);
        assertNotNull(converted);assertEquals(copy,s);
        assertEquals("expedition_exchange:weightless_echo",converted.getString("id"));
        assertEquals(1,converted.getByte("Count"));
        var result=converted.getCompound("tag");
        assertFalse(result.contains(WorldRules.RELIC));assertEquals(3,result.getInt("other"));
        assertEquals("custom",result.getCompound("display").getString("Name"));
        assertFalse(result.getCompound("display").contains("Lore"));
        assertNull(EchoMemory.upgrade(converted));
    }
    @Test void neverDeletesCustomizedLore(){
        var s=old();var lore=EchoMemory.oldLore();
        lore.add(StringTag.valueOf("custom"));
        var display=new CompoundTag();display.put("Lore",lore);
        s.getCompound("tag").put("display",display);
        assertEquals(display,EchoMemory.upgrade(s).getCompound("tag").get("display"));
    }
    @Test void brakeSlowsWithoutAddingLift(){
        var move=new Vec3(.4,-1.5,-.6);
        var brake=EchoMemory.brake(move);
        assertEquals(-.08,brake.y);assertEquals(.048,brake.x,1e-8);assertEquals(-.072,brake.z,1e-8);
        assertEquals(-.02,EchoMemory.brake(new Vec3(1,-.02,0)).y);
        var jump=new Vec3(-1,.13,3);
        assertSame(jump,EchoMemory.brake(jump));assertSame(Vec3.ZERO,EchoMemory.brake(Vec3.ZERO));
    }
}
