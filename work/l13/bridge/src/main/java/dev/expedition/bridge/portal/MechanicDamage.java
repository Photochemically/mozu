package dev.expedition.bridge.portal;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.event.entity.living.LivingDamageEvent;
import java.util.UUID;

/** Server-side damage arithmetic. No world lookup or persistent mutation in the quote. */
final class MechanicDamage {
    static final int WARNING_TICKS=10;
    static final int STRIKE_WINDOW=40;

    /** Damage categories the adaptation mechanic tracks. Order is part of the saved format. */
    static final int MELEE=0, PROJECTILE=1, EXPLOSION=2, FIRE=3, MAGIC=4, OTHER=5;
    static final int ADAPT_CATEGORIES=6;

    record Hit(float damage,double absorbed,double partner) {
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
        return quote(incoming,strong,guard,armor,false,0);
    }

    /**
     * Fixed pipeline: attacker strong multiplier, victim guard reduction, victim armor pool,
     * then the symbiosis split (the partner receives half of the post-armor remainder before
     * the victim's own adaptation applies) and finally the victim's adaptation resistance.
     * The partner's share is settled separately through the partner's own defenses and never
     * re-splits; adaptation never reaches 1, so no category is ever immune.
     */
    static Hit quote(float incoming,boolean strong,boolean guard,double armor,boolean symbiont,double adaptResist) {
        if(incoming<=0 || !Float.isFinite(incoming))return new Hit(incoming,0,0);
        double value=strong?incoming*MechanicState.STRONG_MULTIPLIER:incoming;
        if(guard)value*=1-MechanicState.GUARD_REDUCTION;
        double absorbed=MechanicState.armorShare(armor,value);
        double health=MechanicState.armorHealthDamage(armor,value,absorbed);
        double partner=0;
        if(symbiont && health>0) {
            partner=health*MechanicState.SYMBIOSIS_SHARE;
            health-=partner;
        }
        if(adaptResist>0 && health>0)health*=1-adaptResist;
        return new Hit((float)Math.min(Float.MAX_VALUE,health),absorbed,partner);
    }

    // --- adaptation ---------------------------------------------------------

    /** Tag-level classification, testable without a world. Tag booleans come from the source. */
    static int classify(String typeId,boolean fireTag,boolean projectileTag,boolean explosionTag) {
        if(fireTag)return FIRE;
        if(explosionTag)return EXPLOSION;
        if(projectileTag)return PROJECTILE;
        switch(typeId) {
            case "mob_attack","mob_attack_no_aggro","player_attack","mace_smash","sting" -> {return MELEE;}
            case "magic","indirect_magic","dragon_breath","wither","sonic_boom" -> {return MAGIC;}
            default -> {return OTHER;}
        }
    }

    /** Damage-category classification for a live damage source. */
    static int category(DamageSource source) {
        var key=source.typeHolder().unwrapKey().map(k->k.location()).orElse(null);
        return classifyKey(key,source.is(DamageTypeTags.IS_FIRE),
                source.is(DamageTypeTags.IS_PROJECTILE),source.is(DamageTypeTags.IS_EXPLOSION));
    }

    static int classifyKey(ResourceLocation key,boolean fire,boolean projectile,boolean explosion) {
        String id=key!=null && key.getNamespace().equals("minecraft") ? key.getPath() : "";
        return classify(id,fire,projectile,explosion);
    }

    // A zero stack is a valid first hit, not an opt-out. A bypass has category -1.
    static boolean needsSettlement(boolean otherEffects,int category) {
        return otherEffects || category>=0;
    }

    static double recordHit(CompoundTag state,int category,float effective) {
        if(category<0 || category>=ADAPT_CATEGORIES || !(effective>0) || !Float.isFinite(effective))return 0;
        var cfg=state.getCompound(MechanicState.ADAPT);
        return build(state,category,cfg.getDouble("Step"),cfg.getDouble("Cap"));
    }

    /** Current resistance of one category; missing state means zero. */
    static double resist(CompoundTag state,int category) {
        var list=state.getList(MechanicState.ADAPT_RESISTANCE,Tag.TAG_DOUBLE);
        return category>=0 && category<list.size() ? list.getDouble(category) : 0;
    }

    /** Adds one step of resistance after an effective hit, capped; returns the new value. */
    static double build(CompoundTag state,int category,double step,double cap) {
        var list=state.getList(MechanicState.ADAPT_RESISTANCE,Tag.TAG_DOUBLE);
        while(list.size()<ADAPT_CATEGORIES)list.add(DoubleTag());
        double before=resist(state,category);
        double next=Math.min(cap,before+step);
        list.set(category,DoubleTag(next));
        state.put(MechanicState.ADAPT_RESISTANCE,list);
        return next;
    }

    /** Linear decay of every category; returns true while any resistance remains. */
    static boolean decay(CompoundTag state,double decayPerTick) {
        var list=state.getList(MechanicState.ADAPT_RESISTANCE,Tag.TAG_DOUBLE);
        if(list.isEmpty())return false;
        boolean any=false;
        for(int i=0;i<list.size();i++) {
            double value=Math.max(0,list.getDouble(i)-decayPerTick);
            list.set(i,DoubleTag(value));
            if(value>0)any=true;
        }
        if(!any)list.clear();
        state.put(MechanicState.ADAPT_RESISTANCE,list);
        return any;
    }

    private static net.minecraft.nbt.DoubleTag DoubleTag(double value){return net.minecraft.nbt.DoubleTag.valueOf(value);}
    private static net.minecraft.nbt.DoubleTag DoubleTag(){return net.minecraft.nbt.DoubleTag.valueOf(0);}

    // --- frenzy / strong -----------------------------------------------------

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
