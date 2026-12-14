package dev.expedition.bridge.portal;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SharedDamageTest {
    @Test void freshAdaptationSettlesFirstHitAndCanRestartAfterDecay() {
        var state=new CompoundTag();
        var cfg=new CompoundTag();
        cfg.putDouble("Step",0.05);cfg.putDouble("Cap",0.35);
        state.put(MechanicState.ADAPT,cfg);
        int melee=MechanicDamage.MELEE;
        assertEquals(0,MechanicDamage.resist(state,melee));
        assertTrue(MechanicDamage.needsSettlement(false,melee));
        assertFalse(MechanicDamage.needsSettlement(false,-1));
        assertEquals(0,MechanicDamage.recordHit(state,melee,0));
        assertEquals(0.05,MechanicDamage.recordHit(state,melee,8));
        assertEquals(7.6,MechanicDamage.quote(8,false,false,0,false,MechanicDamage.resist(state,melee)).damage(),0.0001);
        assertEquals(0,MechanicDamage.resist(state,MechanicDamage.PROJECTILE));
        assertFalse(MechanicDamage.decay(state,0.05));
        assertEquals(0.05,MechanicDamage.recordHit(state,melee,8));
    }

    @Test void registeredKeysKeepNamespacesAndTagPrecedence() {
        for(String path:new String[]{"player_attack","mob_attack","mob_attack_no_aggro"})
            assertEquals(MechanicDamage.MELEE,MechanicDamage.classifyKey(ResourceLocation.parse("minecraft:"+path),false,false,false));
        for(String path:new String[]{"indirect_magic","dragon_breath","magic"})
            assertEquals(MechanicDamage.MAGIC,MechanicDamage.classifyKey(ResourceLocation.parse("minecraft:"+path),false,false,false));
        var mod=ResourceLocation.parse("test:player_attack");
        assertEquals(MechanicDamage.OTHER,MechanicDamage.classifyKey(mod,false,false,false));
        assertEquals(MechanicDamage.OTHER,MechanicDamage.classifyKey(null,false,false,false));
        assertEquals(MechanicDamage.FIRE,MechanicDamage.classifyKey(mod,true,true,true));
        assertEquals(MechanicDamage.EXPLOSION,MechanicDamage.classifyKey(mod,false,true,true));
        assertEquals(MechanicDamage.PROJECTILE,MechanicDamage.classifyKey(mod,false,true,false));
    }

    @Test void refusalCancellationAndArmorBreakAreNotConfused() {
        assertEquals(8,SharedDamage.settle(8,8,4,x->false));
        assertEquals(0,SharedDamage.settle(0,8,4,x->{fail();return true;}));
        assertEquals(8,SharedDamage.settle(8,8,0,x->{fail();return true;}));
        var blocked=new SharedDamage.Receipt(null,null);
        blocked.result(0,false);
        assertFalse(blocked.delivered(true,false));
        var armor=new SharedDamage.Receipt(null,null);
        armor.result(0,true);
        assertTrue(armor.delivered(true,false));
        assertFalse(armor.delivered(false,false));
        var absorption=new SharedDamage.Receipt(null,null);
        assertFalse(absorption.delivered(true,false));
        assertTrue(absorption.delivered(true,true));
    }

    @Test void eachEffectiveHitSplitsOnceAfterLaterModifiersAndBeforePartnersDefenses() {
        double[] losses={0,0};
        for(int side=0;side<2;side++) {
            int partner=1-side;
            losses[side]+=SharedDamage.settle(6,8,4,x->{losses[partner]+=x;return true;});
        }
        assertArrayEquals(new double[]{6,6},losses);
        assertEquals(3,SharedDamage.settle(6,6,4,x->{assertEquals(4,x);return true;}));
    }
}
