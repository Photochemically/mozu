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
            FRENZY="frenzy", GUARD="guard", SYMBIOSIS="symbiosis", ADAPTATION="adaptation";

    /** Armor pool is half of the base max health and absorbs half of each hit until empty. */
    public static final double ARMOR_RATIO=0.5;
    public static final double TOUGH_MULTIPLIER=1.5;
    public static final double TOUGH_RARE_MULTIPLIER=2.0;
    public static final double STRONG_MULTIPLIER=1.5;
    public static final double GUARD_REDUCTION=0.5;
    public static final double GUARD_RADIUS=10.0;
    public static final double GUARD_RADIUS_SQUARED=GUARD_RADIUS*GUARD_RADIUS;
    static final String GUARDED="expedition_bridge:guarded";
    /** Guardian-side mirror of the settled links: the ally UUIDs this guardian protects. */
    static final String GUARDED_UNITS="GuardedUnits";
    /** A guardian protects at most three settled allies; the mirror never grows beyond that. */
    static final int MAX_GUARDED_UNITS=MechanicRegistry.MAX_GUARDED_UNITS;
    /** Symbiosis share radius and split; separation beyond the radius breaks the pair. */
    public static final double SYMBIOSIS_RADIUS=8.0;
    public static final double SYMBIOSIS_RADIUS_SQUARED=SYMBIOSIS_RADIUS*SYMBIOSIS_RADIUS;
    public static final double SYMBIOSIS_SHARE=0.5;
    /** Adaptation per-mob state keys inside the mechanic compound. */
    static final String ADAPT="Adapt", ADAPT_RESISTANCE="AdaptResistance";
    public static final double FRENZY_TRIGGER_RATIO=0.5;
    public static final double FRENZY_WARN_RATIO=0.75;
    public static final int FRENZY_TICKS=160;

    private MechanicState(){}

    // The tags only skip work. Each enabled path still checks the paid NBT assignment.
    static boolean needsTick(java.util.Set<String> tags){
        return tags.contains(GUARDED)||tags.contains(TAG_PREFIX+GUARD)||tags.contains(TAG_PREFIX+STRONG)
                ||tags.contains(TAG_PREFIX+FRENZY)||tags.contains(TAG_PREFIX+ADAPTATION);
    }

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
     * armor pool never resets. A symbiosis link stores its partner UUID; the paid mechanic id
     * already occupies one of the two per-mob slots.
     */
    public static void bind(Mob mob,UUID portal,EncounterBudget.Plan plan,int index,UUID guardian,UUID symbiont) {
        var mechanics=plan.squadMechanics().get(index);
        if((plan.guards().get(index)>=0)!=(guardian!=null))
            throw new IllegalArgumentException("Guardian link does not match settled squad");
        if((plan.symbionts().get(index)>=0)!=(symbiont!=null))
            throw new IllegalArgumentException("Symbiosis link does not match settled squad");
        if(mechanics.isEmpty() && guardian==null && symbiont==null)return;
        if(mob.getPersistentData().contains(KEY))return;
        int nativeSlots=plan.registry().nativeCount(plan.squad().get(index));
        if(nativeSlots+mechanics.size()+(guardian==null?0:1)>MechanicRegistry.MAX_ACTIVE
                || (guardian!=null && (guardian.equals(mob.getUUID()) || mechanics.contains(GUARD)))
                || (symbiont!=null && (symbiont.equals(mob.getUUID()) || !mechanics.contains(SYMBIOSIS)
                        || mechanics.contains(GUARD) || guardian!=null)))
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
        if(symbiont!=null)state.putUUID("Symbiont",symbiont);
        state.put("Ids",ids);
        if(mechanics.contains(ARMOR))state.putDouble("ArmorPool",mob.getMaxHealth()*ARMOR_RATIO);
        if(mechanics.contains(FRENZY)) {
            state.putBoolean("FrenzyWarned",false);
            state.putBoolean("FrenzyTriggered",false);
        }
        if(mechanics.contains(ADAPTATION)) {
            var adapt=new CompoundTag();
            adapt.putDouble("Cap",plan.registry().adaptationCap());
            adapt.putDouble("Step",plan.registry().adaptationStep());
            adapt.putDouble("Decay",plan.registry().adaptationCap()/(plan.registry().adaptationDecaySeconds()*20.0));
            state.put(ADAPT,adapt);
            state.put(ADAPT_RESISTANCE,new ListTag());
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
        var state=successorState(from.getPersistentData().getCompound(KEY),to.getUUID(),nativeSlots);
        for(String id:ids)to.addTag(tag(id));
        to.getPersistentData().put(KEY,state);
        if(ids.contains(TOUGH) || ids.contains(TOUGH_RARE)) {
            var attribute=to.getAttribute(Attributes.MAX_HEALTH);
            attribute.setBaseValue(attribute.getBaseValue()*(ids.contains(TOUGH_RARE)?TOUGH_RARE_MULTIPLIER:TOUGH_MULTIPLIER));
            if(SpecialMobFamily.isChild(to))to.setHealth(to.getMaxHealth());
        }
    }

    /** Copy the paid balance (including a partly depleted shield), never a second roll or a stale link. */
    static CompoundTag successorState(CompoundTag source,UUID successor,int nativeSlots) {
        var state=source.copy();
        state.putUUID("Unit",successor);
        state.putInt("Native",nativeSlots);
        state.remove("Guardian");
        state.remove("Symbiont");
        state.remove(GUARDED_UNITS);
        state.remove(ADAPT);
        state.remove(ADAPT_RESISTANCE);
        return state;
    }

    /** Normal hits split evenly. Exhausting a positive pool blocks all health loss for that hit. */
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
        return armorHealthDamage(pool,amount,absorbed);
    }

    static double armorHealthDamage(double pool,double amount,double absorbed) {
        return pool>0 && absorbed>=pool?0:amount-absorbed;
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
        return guardianAlive && !sameEntity && !victimGuarded && distSq<=GUARD_RADIUS_SQUARED;
    }

    /** Reverse index is only a cache. The paid assignment on the original ally is authoritative. */
    static boolean boundAlly(Mob ally) {
        return ally.getTags().contains(GUARDED) && owned(ally) && !has(ally,GUARD)
                && ally.getPersistentData().getCompound(KEY).hasUUID("Guardian");
    }

    public static boolean protects(Mob guardian,Mob ally) {
        return guardian!=ally && guardian.level()==ally.level() && guardian.isAlive() && ally.isAlive()
                && has(guardian,GUARD) && boundAlly(ally)
                && linked(guardian.getPersistentData().getCompound(KEY),ally.getPersistentData().getCompound(KEY));
    }

    private static Mob loadedGuardian(net.minecraft.server.level.ServerLevel level,Mob ally) {
        if(ally.level()!=level || !boundAlly(ally)
                || !level.dimension().equals(org.dimdev.dimdoors.world.ModDimensions.DUNGEON))return null;
        var id=ally.getPersistentData().getCompound(KEY).getUUID("Guardian");
        return level.getEntity(id) instanceof Mob guardian && protects(guardian,ally)?guardian:null;
    }

    public static Mob activeGuardian(net.minecraft.server.level.ServerLevel level,Mob victim) {
        var guard=loadedGuardian(level,victim);
        return guard!=null && guardApplies(guard.isAlive(),guard==victim,false,victim.distanceToSqr(guard))?guard:null;
    }

    /** A paid symbiosis assignment with a saved partner UUID; the partner side is not checked. */
    static boolean boundSymbiont(Mob mob) {
        return has(mob,SYMBIOSIS) && owned(mob) && mob.getPersistentData().getCompound(KEY).hasUUID("Symbiont");
    }

    /** Tag-level mutual link check: same instance, opposite partner UUIDs, both slots intact. */
    static boolean linkedSymbionts(CompoundTag a,CompoundTag b) {
        return a.hasUUID("Portal") && b.hasUUID("Portal") && a.getUUID("Portal").equals(b.getUUID("Portal"))
                && a.hasUUID("Unit") && b.hasUUID("Unit") && b.hasUUID("Symbiont") && a.hasUUID("Symbiont")
                && a.getUUID("Unit").equals(b.getUUID("Symbiont")) && b.getUUID("Unit").equals(a.getUUID("Symbiont"))
                && slots(a)<=MechanicRegistry.MAX_ACTIVE && slots(b)<=MechanicRegistry.MAX_ACTIVE;
    }

    /**
     * The loaded, alive, in-range symbiont partner that currently shares damage with {@code mob},
     * or null. Both sides must carry the paid mechanic and mutually reference each other; an
     * unloaded or far partner simply stops sharing until it comes back.
     */
    public static Mob activeSymbiont(net.minecraft.server.level.ServerLevel level,Mob mob) {
        if(mob.level()!=level || !boundSymbiont(mob))return null;
        var id=mob.getPersistentData().getCompound(KEY).getUUID("Symbiont");
        if(!(level.getEntity(id) instanceof Mob partner) || !partner.isAlive() || partner==mob)return null;
        if(!boundSymbiont(partner) || mob.distanceToSqr(partner)>SYMBIOSIS_RADIUS_SQUARED)return null;
        return linkedSymbionts(mob.getPersistentData().getCompound(KEY),partner.getPersistentData().getCompound(KEY))
                ? partner : null;
    }

    /** Each returning ally independently repairs its own entry, even during combat or partial loads.
     * Only the UUID index is consulted. No nearby scans, chunk tickets, rebinding, or new charges. */
    static void repairMirror(net.minecraft.server.level.ServerLevel level,Mob ally,long now) {
        if(!ally.getTags().contains(GUARDED) || (ally.tickCount>1 && (now+ally.getId())%10!=0))return;
        var guard=loadedGuardian(level,ally);
        if(guard!=null)addGuardedUnit(guard,ally.getUUID());
    }

    public static List<UUID> guardedUnits(Mob guardian) {
        return guardedUnits(guardian.getPersistentData().getCompound(KEY));
    }

    public static List<UUID> guardedUnits(CompoundTag state) {
        var list=state.getList(GUARDED_UNITS,Tag.TAG_INT_ARRAY);
        var ids=new ArrayList<UUID>(MAX_GUARDED_UNITS);
        for(int i=0;i<list.size() && ids.size()<MAX_GUARDED_UNITS;i++) {
            if(list.getIntArray(i).length!=4)continue;
            var id=net.minecraft.nbt.NbtUtils.loadUUID(list.get(i));
            if(!ids.contains(id) && (!state.hasUUID("Unit") || !state.getUUID("Unit").equals(id)))ids.add(id);
        }
        return List.copyOf(ids);
    }

    public static boolean addGuardedUnit(CompoundTag state,UUID self,UUID unit) {
        if(unit==null || unit.equals(self) || !state.hasUUID("Unit") || !state.getUUID("Unit").equals(self)
                || !state.hasUUID("Portal") || slots(state)>MechanicRegistry.MAX_ACTIVE
                || !state.getList("Ids",Tag.TAG_STRING).contains(StringTag.valueOf(GUARD)))return false;
        var previous=guardedUnits(state);
        if(previous.contains(unit) || previous.size()>=MAX_GUARDED_UNITS)return false;
        var list=new ListTag();
        for(var id:previous)list.add(net.minecraft.nbt.NbtUtils.createUUID(id));
        list.add(net.minecraft.nbt.NbtUtils.createUUID(unit));
        state.put(GUARDED_UNITS,list);
        return true;
    }

    public static void addGuardedUnit(Mob guardian,UUID unit) {
        if(has(guardian,GUARD))addGuardedUnit(guardian.getPersistentData().getCompound(KEY),guardian.getUUID(),unit);
    }
}
