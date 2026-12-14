package dev.expedition.bridge.portal;

import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Armor split, frenzy gates and the guard predicate — the pure half of the mechanic runtime. */
class MechanicStateTest {
    @Test void armorPoolStartsAtHalfMaxAndAbsorbsHalfOfEachHit() {
        var state=new CompoundTag();
        state.putDouble("ArmorPool",10.0); // a 20-health mob
        assertEquals(6.0,MechanicState.absorbArmor(state,12.0),"armor takes min(pool, 6) of a 12 hit");
        assertEquals(4.0,state.getDouble("ArmorPool"));
        assertEquals(0.0,MechanicState.absorbArmor(state,10.0),"the breaking hit cannot spill into health");
        assertEquals(0.0,state.getDouble("ArmorPool"));
    }

    @Test void overflowDoesNotReachHealthUntilTheNextHit() {
        var state=new CompoundTag();
        state.putDouble("ArmorPool",3.0);
        assertEquals(0.0,MechanicState.absorbArmor(state,10.0),"3 consumed, the remaining damage is discarded");
        assertEquals(0.0,state.getDouble("ArmorPool"));
        assertEquals(8.0,MechanicState.absorbArmor(state,8.0),"an empty pool passes everything through");
        assertEquals(0.0,MechanicState.absorbArmor(state,0.0),"zero damage never touches the pool");
        assertEquals(-2.0,MechanicState.absorbArmor(state,-2.0),"non-positive damage passes through untouched");
    }

    @Test void theArmorHalfMustReachTheRemainingPool() {
        var state=new CompoundTag();
        state.putDouble("ArmorPool",6.0);
        assertEquals(4.0,MechanicState.absorbArmor(state,8.0));
        assertEquals(2.0,state.getDouble("ArmorPool"));
        assertEquals(0.0,MechanicState.absorbArmor(state,4.0));
        assertEquals(0.0,state.getDouble("ArmorPool"));
    }

    @Test void frenzyWarnsInTheUpperBandAndTriggersOnceInTheLowerBand() {
        float max=20;
        // Warning band: surviving mob first drops to <=75% max.
        assertTrue(MechanicState.frenzyWarnGate(16f,2f,max,false,false));
        assertFalse(MechanicState.frenzyWarnGate(16f,2f,max,false,true),"the warning pulse fires once");
        assertFalse(MechanicState.frenzyWarnGate(16f,2f,max,true,false),"a triggered frenzy never warns again");
        assertFalse(MechanicState.frenzyWarnGate(20f,4f,max,false,false),"still above the band");
        assertFalse(MechanicState.frenzyWarnGate(3f,8f,max,false,false),"a lethal hit never warns");
        // Trigger band: surviving mob first drops to <=50% max.
        assertTrue(MechanicState.frenzyTriggerGate(11f,2f,max,false));
        assertFalse(MechanicState.frenzyTriggerGate(11f,2f,max,true),"the boost is one-shot");
        assertFalse(MechanicState.frenzyTriggerGate(12f,1f,max,false),"still above the trigger band");
        assertFalse(MechanicState.frenzyTriggerGate(5f,10f,max,false),"a lethal hit never triggers");
    }

    @Test void guardiansShieldOnlyOtherLivingUnguardedMobsInsideTheRadius() {
        double radiusSq=MechanicState.GUARD_RADIUS*MechanicState.GUARD_RADIUS;
        assertTrue(MechanicState.guardApplies(true,false,false,radiusSq));
        assertTrue(MechanicState.guardApplies(true,false,false,radiusSq-1));
        assertFalse(MechanicState.guardApplies(true,false,false,radiusSq+1),"out of range means no protection");
        assertFalse(MechanicState.guardApplies(true,true,false,1),"a guardian never shields itself");
        assertFalse(MechanicState.guardApplies(true,false,true,1),"guarded mobs never shield each other: no protection rings");
        assertFalse(MechanicState.guardApplies(false,false,false,1),"a dead guardian protects nobody");
    }

    @Test void tagAndStateKeysAreStable() {
        assertEquals("expedition_bridge:mechanic_armor",MechanicState.tag(MechanicState.ARMOR));
        assertEquals("expedition_bridge:mechanic_state",MechanicState.KEY);
        assertEquals(1.5,MechanicState.TOUGH_MULTIPLIER);
        assertEquals(2.0,MechanicState.TOUGH_RARE_MULTIPLIER);
        assertEquals(1.5,MechanicState.STRONG_MULTIPLIER);
        assertEquals(0.5,MechanicState.GUARD_REDUCTION);
    }
}
