package dev.expedition.bridge.portal;

import dev.expedition.bridge.ExpeditionBridge;
import java.lang.reflect.Field;
import java.util.function.DoublePredicate;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;

/** A share is part of the original hit. It neither consumes nor borrows the partner's normal hit cooldown. */
final class SharedDamage {
    private SharedDamage() {}

    static float settle(float full,float quoted,double partner,DoublePredicate deliver) {
        if(!(full>0) || !Float.isFinite(full) || !(quoted>0) || !(partner>0))return full;
        double adjusted=partner*full/quoted;
        if(!Double.isFinite(adjusted) || (float)adjusted<=0)return full;
        return deliver.test(Math.min(adjusted,Float.MAX_VALUE)) ? (float)(full*(1-MechanicState.SYMBIOSIS_SHARE)) : full;
    }

    // Only one secondary dispatch may be open on the server thread. The marker also covers
    // listener-induced hits during that dispatch. Do not interpret hurt() alone as acceptance.
    static final class Receipt {
        final Mob mob;
        final DamageSource source;
        private boolean observed,accepted;
        Receipt(Mob mob,DamageSource source) {this.mob=mob;this.source=source;}
        void result(float finalDamage,boolean armorBreak) {
            observed=true;
            accepted=finalDamage>0 && Float.isFinite(finalDamage) || armorBreak;
        }
        boolean delivered(boolean hurt,boolean absorbed) {return hurt && (observed ? accepted : absorbed);}
    }

    // Forge 47's hurt() also writes the protected lastHurt field. Resolve once, in either
    // official dev or SRG runtime names. Missing access disables splitting, never halves a hit.
    private static final class Cooldown {
        static final Field LAST=find();
        private static Field find() {
            for(String name:new String[]{"lastHurt","f_20898_"}) {
                try {
                    Field field=LivingEntity.class.getDeclaredField(name);
                    if(field.getType()==float.class && field.trySetAccessible())return field;
                } catch(NoSuchFieldException | SecurityException ignored) {}
            }
            ExpeditionBridge.LOGGER.warn("Unable to preserve damage cooldown, symbiosis sharing disabled");
            return null;
        }
    }

    static boolean deliver(Receipt receipt,float amount) {
        var target=receipt.mob;
        var field=Cooldown.LAST;
        if(field==null)return false;
        int cooldown=target.invulnerableTime;
        float absorption=target.getAbsorptionAmount();
        try {
            float previous=field.getFloat(target);
            try {
                target.invulnerableTime=0;
                boolean hurt=target.hurt(receipt.source,amount);
                return receipt.delivered(hurt,target.getAbsorptionAmount()<absorption);
            } finally {
                target.invulnerableTime=cooldown;
                field.setFloat(target,previous);
            }
        } catch(IllegalAccessException e) {
            throw new IllegalStateException("Cannot restore symbiosis cooldown",e);
        }
    }
}
