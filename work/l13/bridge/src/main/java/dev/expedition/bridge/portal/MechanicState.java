package dev.expedition.bridge.portal;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import java.util.*;

/**
 * Runtime binding and persistence of combat mechanics on first-generation budget mobs
 * (DUNGEON_MONSTER_ECOSYSTEM.md#combat-mechanics). Mechanics are applied exactly once at squad
 * spawn: re-entry, reload and summons never re-apply, re-roll or grant new mechanics, and old
 * instances keep their original squads untouched. The persistent compound stores the assigned
 * ids plus mutable state (armor pool, frenzy warning/trigger flags); entity tags carry the
 * assigned ids for cheap event-time checks. Stage-two boss successors inherit the original
 * mechanic set instead of receiving free mechanics.
 */
public final class MechanicState {
    public static final String KEY="expedition_bridge:mechanic_state";
    public static final String TAG_PREFIX="expedition_bridge:mechanic_";
    public static final String ARMOR="armor", TOUGH="tough", TOUGH_RARE="tough_rare", STRONG="strong",
            FRENZY="frenzy", GUARD="guard";

    /** Armor pool is half of the base max health and absorbs half of each hit until empty. */
    public static final double ARMOR_RATIO=0.5;
    public static final double TOUGH_MULTIPLIER=1.5;
    public static final double TOUGH_RARE_MULTIPLIER=2.0;
    public static final double STRONG_MULTIPLIER=1.5;
    public static final double GUARD_REDUCTION=0.5;
    public static final double GUARD_RADIUS=8.0;
    public static final double FRENZY_TRIGGER_RATIO=0.5;
    public static final double FRENZY_WARN_RATIO=0.75;
    public static final int FRENZY_TICKS=160;

    private MechanicState(){}

    public static String tag(String id){return TAG_PREFIX+id;}

    public static boolean has(Mob mob,String id){return mob.getTags().contains(tag(id));}

    public static boolean hasAny(Mob mob) {
        return mob.getTags().stream().anyMatch(t->t.startsWith(TAG_PREFIX));
    }

    /** Ids bound to this mob, in assignment order; empty for mechanic-free mobs and old instances. */
    public static List<String> assigned(Mob mob) {
        var state=mob.getPersistentData().getCompound(KEY);
        var list=state.getList("Ids",Tag.TAG_STRING);
        var ids=new ArrayList<String>(list.size());
        for(int i=0;i<list.size();i++)ids.add(list.getString(i));
        return List.copyOf(ids);
    }

    /**
     * Bind mechanics at first-generation spawn. Idempotent: an existing state compound (reload,
     * re-entry, double callback) is left untouched, so health multipliers never stack and the
     * armor pool never resets.
     */
    public static void apply(Mob mob,List<String> mechanics) {
        if(mechanics==null || mechanics.isEmpty())return;
        if(mob.getPersistentData().contains(KEY))return;
        var ids=new ListTag();
        for(String id:mechanics) {
            if(!mob.addTag(tag(id)))throw new IllegalStateException("Cannot bind mechanic "+id);
            ids.add(StringTag.valueOf(id));
        }
        var state=new CompoundTag();
        state.put("Ids",ids);
        if(mechanics.contains(ARMOR))state.putDouble("ArmorPool",mob.getMaxHealth()*ARMOR_RATIO);
        if(mechanics.contains(FRENZY)) {
            state.putBoolean("FrenzyWarned",false);
            state.putBoolean("FrenzyTriggered",false);
        }
        if(mechanics.contains(TOUGH) || mechanics.contains(TOUGH_RARE)) {
            var attribute=mob.getAttribute(Attributes.MAX_HEALTH);
            double multiplier=mechanics.contains(TOUGH_RARE)?TOUGH_RARE_MULTIPLIER:TOUGH_MULTIPLIER;
            attribute.setBaseValue(attribute.getBaseValue()*multiplier);
            mob.setHealth(mob.getMaxHealth());
        }
        mob.getPersistentData().put(KEY,state);
    }

    /**
     * Stage-two successor inheritance: copies the assigned ids and mutable state, then re-applies
     * the health multiplier on the successor's own base value. Never assigns new mechanics.
     */
    public static void transfer(Mob from,Mob to) {
        var ids=assigned(from);
        if(ids.isEmpty())return;
        var state=from.getPersistentData().getCompound(KEY).copy();
        for(String id:ids)to.addTag(tag(id));
        to.getPersistentData().put(KEY,state);
        if(ids.contains(TOUGH) || ids.contains(TOUGH_RARE)) {
            var attribute=to.getAttribute(Attributes.MAX_HEALTH);
            attribute.setBaseValue(attribute.getBaseValue()*(ids.contains(TOUGH_RARE)?TOUGH_RARE_MULTIPLIER:TOUGH_MULTIPLIER));
        }
    }

    /**
     * Armor split for one hit: the pool absorbs min(pool, amount/2) and health carries the rest;
     * overflow beyond the pool drains life normally. Returns the damage that reaches health.
     */
    public static double absorbArmor(Mob mob,double amount) {
        return absorbArmor(mob.getPersistentData().getCompound(KEY),amount);
    }

    /** Tag-level armor split, testable without a live entity. */
    public static double absorbArmor(CompoundTag state,double amount) {
        if(amount<=0)return amount;
        double pool=state.getDouble("ArmorPool");
        if(pool<=0)return amount;
        double absorbed=Math.min(pool,amount*ARMOR_RATIO);
        state.putDouble("ArmorPool",pool-absorbed);
        return amount-absorbed;
    }

    /** Whether an armor mechanic exists and its pool is exhausted. */
    public static boolean armorBroken(Mob mob) {
        return has(mob,ARMOR) && mob.getPersistentData().getCompound(KEY).getDouble("ArmorPool")<=0;
    }

    public static boolean frenzyWarned(Mob mob){return mob.getPersistentData().getCompound(KEY).getBoolean("FrenzyWarned");}
    public static boolean frenzyTriggered(Mob mob){return mob.getPersistentData().getCompound(KEY).getBoolean("FrenzyTriggered");}
    public static void markFrenzyWarned(Mob mob){mob.getPersistentData().getCompound(KEY).putBoolean("FrenzyWarned",true);}
    public static void markFrenzyTriggered(Mob mob){mob.getPersistentData().getCompound(KEY).putBoolean("FrenzyTriggered",true);}

    // Pure gates, testable without entities.

    /** The two-pulse warning fires once when a surviving mob first drops into the warning band. */
    public static boolean frenzyWarnGate(float health,float amount,float max,boolean triggered,boolean warned) {
        return !triggered && !warned && amount<health && health-amount<=max*FRENZY_WARN_RATIO;
    }

    /** The timed frenzy fires once when a surviving mob first drops to the trigger band. */
    public static boolean frenzyTriggerGate(float health,float amount,float max,boolean triggered) {
        return !triggered && amount<health && health-amount<=max*FRENZY_TRIGGER_RATIO;
    }

    /** A guardian projects protection only onto other, unguarded, living mobs inside its radius. */
    public static boolean guardApplies(boolean guardianAlive,boolean sameEntity,boolean victimGuarded,double distSq) {
        return guardianAlive && !sameEntity && !victimGuarded && distSq<=GUARD_RADIUS*GUARD_RADIUS;
    }
}
