package dev.expedition.bridge.portal;

import dev.expedition.bridge.domain.EncounterBudget;
import dev.expedition.bridge.domain.MechanicRegistry;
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
    public static final double GUARD_RADIUS_SQUARED=GUARD_RADIUS*GUARD_RADIUS;
    static final String GUARDED="expedition_bridge:guarded";
    /** Guardian-side mirror of the settled links: the ally UUIDs this guardian protects. */
    static final String GUARDED_UNITS="GuardedUnits";
    /** A guardian protects at most two settled allies; the mirror never grows beyond that. */
    static final int MAX_GUARDED_UNITS=2;
    public static final double FRENZY_TRIGGER_RATIO=0.5;
    public static final double FRENZY_WARN_RATIO=0.75;
    public static final int FRENZY_TICKS=160;

    private MechanicState(){}

    public static String tag(String id){return TAG_PREFIX+id;}

    public static boolean has(Mob mob,String id) {
        if(!mob.getTags().contains(tag(id)) || !owned(mob))return false;
        // Scoreboard tags are a fast filter. Only the paid, saved assignment grants a trait.
        var state=mob.getPersistentData().getCompound(KEY);
        return slots(state)<=MechanicRegistry.MAX_ACTIVE && state.getList("Ids",Tag.TAG_STRING).contains(StringTag.valueOf(id));
    }

    static boolean owned(Mob mob) {
        var data=mob.getPersistentData().getCompound(KEY);
        return data.hasUUID("Portal") && data.hasUUID("Unit") && mob.getUUID().equals(data.getUUID("Unit"));
    }

    static int slots(CompoundTag state) {
        return state.getInt("Native")+state.getList("Ids",Tag.TAG_STRING).size();
    }

    static boolean linked(CompoundTag guard,CompoundTag ally) {
        return guard.hasUUID("Portal") && ally.hasUUID("Portal") && guard.getUUID("Portal").equals(ally.getUUID("Portal"))
                && guard.hasUUID("Unit") && ally.hasUUID("Guardian") && guard.getUUID("Unit").equals(ally.getUUID("Guardian"))
                && slots(ally)<MechanicRegistry.MAX_ACTIVE;
    }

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
    public static void bind(Mob mob,UUID portal,EncounterBudget.Plan plan,int index,UUID guardian) {
        var mechanics=plan.squadMechanics().get(index);
        if((plan.guards().get(index)>=0)!=(guardian!=null))
            throw new IllegalArgumentException("Guardian link does not match settled squad");
        if(mechanics.isEmpty() && guardian==null)return;
        if(mob.getPersistentData().contains(KEY))return;
        int nativeSlots=plan.registry().nativeCount(plan.squad().get(index));
        if(nativeSlots+mechanics.size()+(guardian==null?0:1)>MechanicRegistry.MAX_ACTIVE
                || (guardian!=null && (guardian.equals(mob.getUUID()) || mechanics.contains(GUARD))))
            throw new IllegalArgumentException("Incompatible mechanic assignment");
        var ids=new ListTag();
        for(String id:mechanics) {
            if(!mob.addTag(tag(id)))throw new IllegalStateException("Cannot bind mechanic "+id);
            ids.add(StringTag.valueOf(id));
        }
        var state=new CompoundTag();
        state.putUUID("Portal",portal);
        state.putUUID("Unit",mob.getUUID());
        state.putInt("Native",nativeSlots);
        if(guardian!=null) {
            state.putUUID("Guardian",guardian);
            if(!mob.addTag(GUARDED))throw new IllegalStateException("Cannot bind guardian");
        }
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
        if(ids.isEmpty() || !owned(from) || to.getPersistentData().contains(KEY))return;
        // A successor cannot inherit traits beyond its own native allowance.
        int nativeSlots=MechanicRegistry.EMPTY.nativeCount(net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(to.getType()).toString());
        if(nativeSlots+ids.size()>MechanicRegistry.MAX_ACTIVE)return;
        var state=from.getPersistentData().getCompound(KEY).copy();
        state.putUUID("Unit",to.getUUID());
        state.putInt("Native",nativeSlots);
        state.remove("Guardian");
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
        double absorbed=armorShare(pool,amount);
        state.putDouble("ArmorPool",pool-absorbed);
        return amount-absorbed;
    }

    static double armorShare(double pool,double damage) {
        return Math.min(Math.max(0,pool),damage*ARMOR_RATIO);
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

    /** The warning fires once when a surviving mob first drops into the warning band. */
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

    /**
     * Whether {@code guardian} currently protects {@code ally}: the guardian carries the paid guard
     * mechanic, the ally is owned, alive and bound to this guardian inside the same instance. No
     * world writes and no chunk loads; only the ally's saved binding is read.
     */
    public static boolean protects(Mob guardian,Mob ally) {
        if(guardian==ally || !guardian.isAlive() || !ally.isAlive() || !has(guardian,GUARD)
                || !owned(guardian) || !owned(ally))return false;
        var data=ally.getPersistentData().getCompound(KEY);
        return data.hasUUID("Guardian") && data.getUUID("Guardian").equals(guardian.getUUID())
                && linked(guardian.getPersistentData().getCompound(KEY),data);
    }

    /**
     * The guardian that currently projects its reduction onto {@code victim}, or null. Loaded
     * entities only: an unloaded guardian simply does not protect until its chunks come back.
     */
    public static Mob activeGuardian(net.minecraft.server.level.ServerLevel level,Mob victim) {
        if(!victim.getTags().contains(GUARDED) || !owned(victim) || has(victim,GUARD))return null;
        var data=victim.getPersistentData().getCompound(KEY);
        if(data.hasUUID("Guardian") && level.getEntity(data.getUUID("Guardian")) instanceof Mob guard
                && has(guard,GUARD) && linked(guard.getPersistentData().getCompound(KEY),data)
                && guardApplies(guard.isAlive(),guard==victim,false,victim.distanceToSqr(guard)))return guard;
        return null;
    }

    /**
     * Settled ally UUIDs mirrored onto the guardian, in link order; empty for mobs without a
     * guard mechanic and for links settled before the mirror existed (recovered lazily at
     * runtime). Idempotent, read-only.
     */
    public static List<UUID> guardedUnits(Mob guardian) {
        return guardedUnits(guardian.getPersistentData().getCompound(KEY));
    }

    /** Tag-level mirror read, testable without a live entity. */
    public static List<UUID> guardedUnits(CompoundTag state) {
        var list=state.getList(GUARDED_UNITS,Tag.TAG_INT_ARRAY);
        var ids=new ArrayList<UUID>(Math.min(list.size(),MAX_GUARDED_UNITS));
        for(int i=0;i<list.size();i++)ids.add(net.minecraft.nbt.NbtUtils.loadUUID(list.get(i)));
        return List.copyOf(ids);
    }

    /**
     * Mirrors a settled link onto the guardian after all squad members are bound. Tag-level core:
     * only a paid guard assignment records links, self-links and duplicates are refused and the
     * list is capped at the settled two-ally limit. Returns whether the unit was recorded.
     */
    public static boolean addGuardedUnit(CompoundTag state,UUID self,UUID unit) {
        if(unit==null || unit.equals(self))return false;
        var ids=state.getList("Ids",Tag.TAG_STRING);
        if(!ids.contains(StringTag.valueOf(GUARD)))return false;
        var list=state.getList(GUARDED_UNITS,Tag.TAG_INT_ARRAY);
        for(int i=0;i<list.size();i++)if(net.minecraft.nbt.NbtUtils.loadUUID(list.get(i)).equals(unit))return false;
        if(list.size()>=MAX_GUARDED_UNITS)return false;
        list.add(net.minecraft.nbt.NbtUtils.createUUID(unit));
        state.put(GUARDED_UNITS,list);
        return true;
    }

    /**
     * Mob-facing mirror write used by the first-generation batch and the runtime self-heal. Only
     * a properly bound guardian records links.
     */
    public static void addGuardedUnit(Mob guardian,UUID unit) {
        if(!has(guardian,GUARD) || !owned(guardian))return;
        var data=guardian.getPersistentData();
        var state=data.getCompound(KEY);
        if(addGuardedUnit(state,guardian.getUUID(),unit))data.put(KEY,state);
    }
}
