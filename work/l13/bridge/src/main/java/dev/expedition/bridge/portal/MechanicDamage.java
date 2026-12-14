package dev.expedition.bridge.portal;

import net.minecraft.nbt.CompoundTag;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import java.util.UUID;

/** Server-side damage arithmetic. No world lookup or persistent mutation in the quote. */
final class MechanicDamage {
    static final int WARNING_TICKS=10;
    static final int STRIKE_WINDOW=40;

    record Hit(float damage,double absorbed) {
        boolean accepted(LivingDamageEvent event) {
            // A zero deliberately quoted by this mechanic must spend the last armor.
            // Cancellation or an unrelated listener zeroing a normal hit still vetoes it.
            float actual=event.getAmount();
            return !event.isCanceled() && Float.isFinite(actual)
                    && (actual>0 || (actual==0 && damage==0 && absorbed>0));
        }
        double commitArmor(LivingDamageEvent event,CompoundTag state) {
            if(!accepted(event) || absorbed<=0)return 0;
            double pool=state.getDouble("ArmorPool");
            double paid=Math.min(pool,absorbed);
            state.putDouble("ArmorPool",Math.max(0,pool-paid));
            return paid;
        }
    }

    static Hit quote(float incoming,boolean strong,boolean guard,double armor) {
        if(incoming<=0 || !Float.isFinite(incoming))return new Hit(incoming,0);
        double value=strong?incoming*MechanicState.STRONG_MULTIPLIER:incoming;
        if(guard)value*=1-MechanicState.GUARD_REDUCTION;
        double absorbed=MechanicState.armorShare(armor,value);
        double health=MechanicState.armorHealthDamage(armor,value,absorbed);
        return new Hit((float)Math.min(Float.MAX_VALUE,health),absorbed);
    }

    // If a single hit crosses both thresholds, still give the player a visible warning.
    static boolean frenzyHit(CompoundTag state,float health,float damage,float max,long now) {
        if(damage<=0 || !Float.isFinite(damage) || health<=damage || state.getBoolean("FrenzyTriggered"))return false;
        boolean warn=MechanicState.frenzyWarnGate(health,damage,max,false,state.getBoolean("FrenzyWarned"));
        if(warn) {
            state.putBoolean("FrenzyWarned",true);
            state.putLong("FrenzyReady",now+WARNING_TICKS);
        }
        if(MechanicState.frenzyTriggerGate(health,damage,max,false))
            state.putBoolean("FrenzyPending",true);
        return warn;
    }

    static boolean frenzyDue(CompoundTag state,long now) {
        if(!state.getBoolean("FrenzyPending") || state.getBoolean("FrenzyTriggered")
                || now<state.getLong("FrenzyReady"))return false;
        state.remove("FrenzyPending");
        state.putBoolean("FrenzyTriggered",true);
        return true;
    }

    static boolean warnStrike(CompoundTag state,UUID target,long now) {
        if(target==null) {
            state.remove("StrikeTarget");
            return false;
        }
        if(state.hasUUID("StrikeTarget") && target.equals(state.getUUID("StrikeTarget"))
                && now<state.getLong("StrikeReady")+STRIKE_WINDOW)return false;
        state.putUUID("StrikeTarget",target);
        state.putLong("StrikeReady",now+WARNING_TICKS);
        return true;
    }

    static boolean strikeReady(CompoundTag state,UUID target,long now) {
        long at=state.getLong("StrikeReady");
        return state.hasUUID("StrikeTarget") && target.equals(state.getUUID("StrikeTarget"))
                && now>=at && now<at+STRIKE_WINDOW;
    }

    private MechanicDamage(){}
}
