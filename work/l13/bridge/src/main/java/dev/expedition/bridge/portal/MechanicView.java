package dev.expedition.bridge.portal;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.Mob;
import java.util.*;

/**
 * Read-only runtime view of the paid combat mechanics, for pre-battle identification and visual
 * feedback (DUNGEON_MONSTER_ECOSYSTEM.md#combat-feedback). The bridge owns state and lifecycle;
 * this view never mutates entity data, never applies effects and never loads chunks. The client
 * presentation is implemented separately from these fields; {@link Snapshot} carries everything
 * needed to describe guard links and reach, armor pool, frenzy stage, strong charge window and
 * toughness, and round-trips through NBT for networking.
 */
public final class MechanicView {
    public static final int SCHEMA=1;

    private MechanicView(){}

    /** One bound ally of a guardian: whether it is loaded and alive, and currently inside the band. */
    public record GuardedUnit(UUID id,boolean aliveAndLoaded,boolean inRange) {
        public CompoundTag write(CompoundTag tag) {
            tag.putUUID("Id",id);
            tag.putBoolean("AliveAndLoaded",aliveAndLoaded);
            tag.putBoolean("InRange",inRange);
            return tag;
        }
        static GuardedUnit read(CompoundTag tag) {
            return new GuardedUnit(tag.getUUID("Id"),tag.getBoolean("AliveAndLoaded"),tag.getBoolean("InRange"));
        }
    }

    /** Immutable per-mob mechanic snapshot; NBT round-trip keeps it usable in packets. */
    public record Snapshot(
            List<String> assigned,
            boolean guarded,UUID guardian,boolean guardActive,
            List<UUID> guardedUnits,List<GuardedUnit> guardedUnitStates,
            boolean armor,boolean armorBroken,double armorPool,double armorMax,
            boolean frenzyWarned,boolean frenzyTriggered,boolean frenzyPending,long frenzyReadyAt,
            boolean strongCharged,boolean strongWindowOpen,UUID strongTarget,long strongReadyAt,
            double toughMultiplier) {

        public CompoundTag write(CompoundTag tag) {
            tag.putInt("Schema",SCHEMA);
            var ids=new ListTag();
            for(var id:assigned)ids.add(StringTag.valueOf(id));
            tag.put("Ids",ids);
            tag.putBoolean("Guarded",guarded);
            if(guardian!=null)tag.putUUID("Guardian",guardian);
            tag.putBoolean("GuardActive",guardActive);
            var units=new ListTag();
            for(var id:guardedUnits)units.add(NbtUtils.createUUID(id));
            tag.put("GuardedUnits",units);
            var states=new ListTag();
            for(var unit:guardedUnitStates)states.add(unit.write(new CompoundTag()));
            tag.put("GuardedUnitStates",states);
            tag.putBoolean("Armor",armor);
            tag.putBoolean("ArmorBroken",armorBroken);
            tag.putDouble("ArmorPool",armorPool);
            tag.putDouble("ArmorMax",armorMax);
            tag.putBoolean("FrenzyWarned",frenzyWarned);
            tag.putBoolean("FrenzyTriggered",frenzyTriggered);
            tag.putBoolean("FrenzyPending",frenzyPending);
            tag.putLong("FrenzyReadyAt",frenzyReadyAt);
            tag.putBoolean("StrongCharged",strongCharged);
            tag.putBoolean("StrongWindowOpen",strongWindowOpen);
            if(strongTarget!=null)tag.putUUID("StrongTarget",strongTarget);
            tag.putLong("StrongReadyAt",strongReadyAt);
            tag.putDouble("ToughMultiplier",toughMultiplier);
            return tag;
        }

        public static Snapshot read(CompoundTag tag) {
            if(!tag.contains("Schema",Tag.TAG_INT) || tag.getInt("Schema")!=SCHEMA)
                throw new IllegalArgumentException("Unsupported mechanic view schema");
            var ids=new ArrayList<String>();
            for(var raw:tag.getList("Ids",Tag.TAG_STRING))ids.add(raw.getAsString());
            var units=new ArrayList<UUID>();
            for(var raw:tag.getList("GuardedUnits",Tag.TAG_INT_ARRAY))units.add(NbtUtils.loadUUID(raw));
            var states=new ArrayList<GuardedUnit>();
            for(var raw:tag.getList("GuardedUnitStates",Tag.TAG_COMPOUND))
                states.add(GuardedUnit.read((CompoundTag)raw));
            return new Snapshot(
                    List.copyOf(ids),
                    tag.getBoolean("Guarded"),tag.hasUUID("Guardian")?tag.getUUID("Guardian"):null,
                    tag.getBoolean("GuardActive"),
                    List.copyOf(units),List.copyOf(states),
                    tag.getBoolean("Armor"),tag.getBoolean("ArmorBroken"),
                    tag.getDouble("ArmorPool"),tag.getDouble("ArmorMax"),
                    tag.getBoolean("FrenzyWarned"),tag.getBoolean("FrenzyTriggered"),
                    tag.getBoolean("FrenzyPending"),tag.getLong("FrenzyReadyAt"),
                    tag.getBoolean("StrongCharged"),tag.getBoolean("StrongWindowOpen"),
                    tag.hasUUID("StrongTarget")?tag.getUUID("StrongTarget"):null,
                    tag.getLong("StrongReadyAt"),
                    tag.getDouble("ToughMultiplier"));
        }
    }

    /** Guard reduction is active exactly when the bound guardian is alive and inside the band. */
    public static boolean guardActive(boolean guardianAlive,boolean inRange) {
        return guardianAlive && inRange;
    }

    /** Whether the strong charge window is open right now, tag-level and testable. */
    public static boolean strongWindowOpen(CompoundTag state,UUID target,long now) {
        return state.hasUUID("StrikeTarget") && target!=null
                && target.equals(state.getUUID("StrikeTarget"))
                && MechanicDamage.strikeReady(state,target,now);
    }

    /** The read-only snapshot of a mob's paid mechanics; safe for mobs without any mechanic. */
    public static Snapshot of(Mob mob) {
        var state=mob.getPersistentData().getCompound(MechanicState.KEY);
        var ids=MechanicState.assigned(mob);
        boolean owned=MechanicState.owned(mob);
        boolean guarded=owned && state.hasUUID("Guardian") && !ids.contains(MechanicState.GUARD);
        UUID guardianId=guarded?state.getUUID("Guardian"):null;
        boolean guardActive=false;
        // Entity lookups need the server's UUID index; a non-server level reports inactive links.
        if(mob.level() instanceof net.minecraft.server.level.ServerLevel level) {
            if(guarded && guardianId!=null && level.getEntity(guardianId) instanceof Mob guardian
                    && MechanicState.protects(guardian,mob))
                guardActive=mob.distanceToSqr(guardian)<=MechanicState.GUARD_RADIUS_SQUARED;
        }
        List<UUID> units=List.of();
        List<GuardedUnit> unitStates=List.of();
        if(ids.contains(MechanicState.GUARD) && owned) {
            units=MechanicState.guardedUnits(mob);
            var states=new ArrayList<GuardedUnit>(units.size());
            for(var id:units) {
                boolean aliveAndLoaded=mob.level() instanceof net.minecraft.server.level.ServerLevel level
                        && level.getEntity(id) instanceof Mob unit
                        && unit.isAlive() && MechanicState.protects(mob,unit);
                boolean inRange=aliveAndLoaded
                        && mob.distanceToSqr(((net.minecraft.server.level.ServerLevel)mob.level()).getEntity(id))<=MechanicState.GUARD_RADIUS_SQUARED;
                states.add(new GuardedUnit(id,aliveAndLoaded,inRange));
            }
            unitStates=List.copyOf(states);
        }
        boolean armor=ids.contains(MechanicState.ARMOR);
        double pool=state.getDouble("ArmorPool");
        boolean frenzy=ids.contains(MechanicState.FRENZY);
        boolean strong=ids.contains(MechanicState.STRONG);
        long now=mob.level().getGameTime();
        UUID strikeTarget=strong && state.hasUUID("StrikeTarget")?state.getUUID("StrikeTarget"):null;
        long strikeReady=state.getLong("StrikeReady");
        boolean window=strong && strikeTarget!=null && MechanicDamage.strikeReady(state,strikeTarget,now);
        double tough=ids.contains(MechanicState.TOUGH_RARE)?MechanicState.TOUGH_RARE_MULTIPLIER
                :ids.contains(MechanicState.TOUGH)?MechanicState.TOUGH_MULTIPLIER:1.0;
        return new Snapshot(
                ids,guarded,guardianId,guardActive,units,unitStates,
                armor,armor&&pool<=0,pool,mob.getMaxHealth()*MechanicState.ARMOR_RATIO,
                frenzy&&state.getBoolean("FrenzyWarned"),frenzy&&state.getBoolean("FrenzyTriggered"),
                frenzy&&state.getBoolean("FrenzyPending"),state.getLong("FrenzyReady"),
                strikeTarget!=null,window,strikeTarget,strikeReady,tough);
    }
}
