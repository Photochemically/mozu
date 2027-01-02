package dev.expedition.exchange;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

class LightHistoryTest {
    private final BlockPos a=new BlockPos(-128,64,-1),b=new BlockPos(-129,64,-1);
    @Test void districtsRespectSignsAndAreIndependentOfHeight(){
        assertEquals(LightHistory.district(a),LightHistory.district(new BlockPos(-1,112,-128)));
        assertNotEquals(LightHistory.district(a),LightHistory.district(b));
        assertNotEquals(LightHistory.district(a),LightHistory.district(a.south()));
        assertNotEquals(LightHistory.district(a),LightHistory.district(a.east(128)));
    }
    @Test void victorySurvivesSerializationAndRepeatOnlyRenewsCooldown(){
        var h=new LightHistory();
        assertTrue(h.ready(a,0));
        assertTrue(h.remember(a,5));assertTrue(h.isDirty());
        assertFalse(h.ready(a,4));
        assertFalse(h.ready(a,12004));
        assertFalse(h.remember(a,50));
        assertTrue(h.remember(b,7));
        var data=h.save(new CompoundTag());
        var copy=LightHistory.read(data);
        assertTrue(copy.valid());assertEquals(2,copy.count());
        assertEquals(5,copy.seen(a).tick());
        assertEquals(a,copy.seen(a.above()).centre());
        assertTrue(copy.ready(a,12005));assertFalse(copy.remember(a,12005));
        assertEquals(12005,copy.seen(a).tick());
        assertEquals(2,copy.count());assertFalse(copy.ready(a,12006));
    }
    @Test void futureDataDuplicatesAndBadTicksRoundTripWithoutAwards(){
        var h=new LightHistory();h.remember(a,3);
        for(int k=0;k<6;k++){
            var tag=h.save(new CompoundTag());
            var list=tag.getList("lights",Tag.TAG_COMPOUND);
            switch(k){
                case 0 -> tag.putInt("schema",2);
                case 1 -> tag.putString("lights","unknown");
                case 2 -> list.add(list.getCompound(0).copy());
                case 3 -> list.getCompound(0).putLong("tick",-1L);
                case 4 -> list.getCompound(0).putLong("centre",new BlockPos(31000000,6,0).asLong());
                case 5 -> list.getCompound(0).putInt("tick",1);
            }
            var rejected=LightHistory.read(tag);
            assertFalse(rejected.valid());assertEquals(0,rejected.count());
            assertFalse(rejected.ready(a,30000));assertFalse(rejected.remember(a,30000));
            assertFalse(rejected.isDirty());assertEquals(tag,rejected.save(new CompoundTag()));
        }
    }
}
