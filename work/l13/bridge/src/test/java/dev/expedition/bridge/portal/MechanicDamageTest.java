package dev.expedition.bridge.portal;

import net.minecraft.nbt.CompoundTag;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class MechanicDamageTest {
    @Test void canceledOrZeroDamageCannotSpendArmor() {
        var state=new CompoundTag();
        state.putDouble("ArmorPool",5);
        var hit=MechanicDamage.quote(8,false,false,5);
        var event=new LivingDamageEvent(null,null,hit.damage()){
            @Override public boolean isCancelable(){return true;}
        };
        assertEquals(4f,hit.damage());
        event.setCanceled(true);
        assertEquals(0,hit.commitArmor(event,state));
        event.setCanceled(false);
        event.setAmount(0);
        assertEquals(0,hit.commitArmor(event,state));
        assertEquals(5,state.getDouble("ArmorPool"));
        event.setAmount(4);
        assertEquals(4,hit.commitArmor(event,state));
        assertEquals(1,state.getDouble("ArmorPool"));
        assertEquals(0f,MechanicDamage.quote(8,false,false,1).damage());
    }

    @Test void breakBlocksExactlyOneHitAndCancellationPreservesThePool() {
        for(float amount:new float[]{4,6,20,200}) {
            var state=new CompoundTag();
            state.putDouble("ArmorPool",2);
            var hit=MechanicDamage.quote(amount,false,false,2);
            assertEquals(0f,hit.damage());
            assertEquals(2,hit.absorbed());
            var event=new LivingDamageEvent(null,null,hit.damage()){
                @Override public boolean isCancelable(){return true;}
            };
            event.setCanceled(true);
            assertEquals(0,hit.commitArmor(event,state));
            assertEquals(2,state.getDouble("ArmorPool"));
            event.setCanceled(false);
            assertTrue(hit.accepted(event));
            assertEquals(2,hit.commitArmor(event,state));
            assertEquals(0,state.getDouble("ArmorPool"));
            assertEquals(0,hit.commitArmor(event,state));
            assertEquals(amount,MechanicDamage.quote(amount,false,false,state.copy().getDouble("ArmorPool")).damage());
        }
    }

    @Test void reductionComesBeforeTheBreakThreshold() {
        var normal=MechanicDamage.quote(8,false,false,6);
        assertEquals(4,normal.damage());
        assertEquals(4,normal.absorbed());
        assertEquals(2,MechanicDamage.quote(8,false,true,3).damage());
        assertEquals(0,MechanicDamage.quote(8,true,true,3).damage());
        assertEquals(0,MechanicDamage.quote(0,false,false,2).absorbed());
    }

    @Test void strongThenSingleGuardThenArmorUseFinalDamage() {
        assertEquals(12f,MechanicDamage.quote(8,true,false,0).damage());
        assertEquals(6f,MechanicDamage.quote(8,true,true,0).damage());
        var hit=MechanicDamage.quote(8,true,true,8);
        assertEquals(3f,hit.damage());
        assertEquals(3,hit.absorbed());
    }

    @Test void crossingBothBandsWarnsBeforeOneTriggerEvenAfterReload() {
        var s=new CompoundTag();
        assertFalse(MechanicDamage.frenzyHit(s,20,20,20,90));
        assertTrue(MechanicDamage.frenzyHit(s,20,12,20,100));
        assertFalse(MechanicDamage.frenzyDue(s,109));
        s=s.copy();
        assertTrue(MechanicDamage.frenzyDue(s,110));
        assertFalse(MechanicDamage.frenzyDue(s,111));
        assertFalse(MechanicDamage.frenzyHit(s,8,2,20,120));
    }

    @Test void separateBandsDoNotRestartWarningDelay() {
        var s=new CompoundTag();
        assertTrue(MechanicDamage.frenzyHit(s,20,5,20,100));
        assertFalse(MechanicDamage.frenzyDue(s,120));
        assertFalse(MechanicDamage.frenzyHit(s,15,5,20,121));
        assertTrue(MechanicDamage.frenzyDue(s,121));
    }

    @Test void strongWarningIsTargetSpecificAndExpires() {
        var s=new CompoundTag();
        UUID a=UUID.randomUUID(),b=UUID.randomUUID();
        assertTrue(MechanicDamage.warnStrike(s,a,10));
        assertFalse(MechanicDamage.warnStrike(s,a,11));
        assertFalse(MechanicDamage.strikeReady(s,a,19));
        assertTrue(MechanicDamage.strikeReady(s,a,20));
        assertFalse(MechanicDamage.strikeReady(s,b,21));
        assertFalse(MechanicDamage.strikeReady(s,a,60));
        assertTrue(MechanicDamage.warnStrike(s,b,61));
        assertFalse(MechanicDamage.strikeReady(s,a,72));
        MechanicDamage.warnStrike(s,null,72);
        assertFalse(MechanicDamage.strikeReady(s,b,73));
    }

    @Test void protectionNeedsMatchingInstanceGuardianAndAnOpenSlot() {
        var g=new CompoundTag();
        var ally=new CompoundTag();
        UUID instance=UUID.randomUUID(),unit=UUID.randomUUID();
        g.putUUID("Portal",instance);
        g.putUUID("Unit",unit);
        ally.putUUID("Portal",instance);
        ally.putUUID("Guardian",unit);
        ally.putInt("Native",1);
        assertTrue(MechanicState.linked(g,ally.copy()));
        ally.putInt("Native",2);
        assertFalse(MechanicState.linked(g,ally));
        ally.putInt("Native",0);
        ally.putUUID("Portal",UUID.randomUUID());
        assertFalse(MechanicState.linked(g,ally));
        ally.putUUID("Portal",instance);
        ally.putUUID("Guardian",UUID.randomUUID());
        assertFalse(MechanicState.linked(g,ally));
    }
}
