package dev.expedition.bridge.portal;

import java.util.UUID;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CaravanSurgeTest {
    @Test void retainedCostLimitsAlliesEvenWithAnOlderPinnedBudget(){
        for(int tier=1;tier<=5;tier++) {
            assertEquals(Math.max(0,tier-2),CaravanSurge.allies(tier,tier));
            assertEquals(0,CaravanSurge.allies(tier,2));
            assertTrue(CaravanSurge.allies(tier,99)<=3);
        }
    }
    @Test void rejectCopiesWrongInstancesAndFullMechanicSlots(){
        UUID a=new UUID(1,2),b=new UUID(2,3),unit=new UUID(3,4);
        var n=new CompoundTag();
        n.putUUID("Owner",a);n.putUUID("Unit",unit);n.putBoolean("Leader",false);n.putInt("Slots",1);
        assertTrue(CaravanSurge.member(n,a,unit,false));
        assertFalse(CaravanSurge.member(n,b,unit,false));
        assertFalse(CaravanSurge.member(n,a,b,false));
        assertFalse(CaravanSurge.member(n,a,unit,true));
        n.putInt("Slots",2);
        assertFalse(CaravanSurge.member(n,a,unit,false));
        var state=new CompoundTag();
        assertTrue(CaravanSurge.available(state,a,unit));
        state.putUUID("Portal",a);state.putUUID("Unit",unit);state.putInt("Native",1);
        assertTrue(CaravanSurge.available(state,a,unit));
        assertFalse(CaravanSurge.available(state,b,unit));
        state.putUUID("Guardian",b);
        assertFalse(CaravanSurge.available(state,a,unit));
        state.remove("Guardian");
        var ids=new ListTag();ids.add(StringTag.valueOf("armor"));state.put("Ids",ids);
        assertFalse(CaravanSurge.available(state,a,unit));
    }
}
