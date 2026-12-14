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
            double toughMultiplier,
            boolean symbiont,UUID symbiontId,boolean symbiosisActive,
            boolean adaptation,List<Double> resistances,double adaptCap) {
        public Snapshot {
            assigned=List.copyOf(assigned);
            guardedUnits=List.copyOf(guardedUnits);
            guardedUnitStates=List.copyOf(guardedUnitStates);
            resistances=List.copyOf(resistances);
        }

        public CompoundTag write(CompoundTag tag) {
            tag.putInt("Schema",SCHEMA);
            var ids=new ListTag();
            for(var id:assigned)ids.add(StringTag.valueOf(id));
            tag.put("Ids",ids);
            tag.putBoolean("Guarded",guarded);
            if(guardian!=null)tag.putUUID("Guardian",guardian); else tag.remove("Guardian");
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
            if(strongTarget!=null)tag.putUUID("StrongTarget",strongTarget); else tag.remove("StrongTarget");
            tag.putLong("StrongReadyAt",strongReadyAt);
            tag.putDouble("ToughMultiplier",toughMultiplier);
            tag.putBoolean("Symbiont",symbiont);
            if(symbiontId!=null)tag.putUUID("SymbiontId",symbiontId); else tag.remove("SymbiontId");
            tag.putBoolean("SymbiosisActive",symbiosisActive);
            tag.putBoolean("Adaptation",adaptation);
            var res=new ListTag();
            for(var r:resistances)res.add(net.minecraft.nbt.DoubleTag.valueOf(r));
            tag.put("Resistances",res);
            tag.putDouble("AdaptCap",adaptCap);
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
            var resistances=new ArrayList<Double>();
            for(var raw:tag.getList("Resistances",Tag.TAG_DOUBLE))resistances.add(((net.minecraft.nbt.DoubleTag)raw).getAsDouble());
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
                    tag.getDouble("ToughMultiplier"),
                    tag.getBoolean("Symbiont"),tag.hasUUID("SymbiontId")?tag.getUUID("SymbiontId"):null,
                    tag.getBoolean("SymbiosisActive"),
                    tag.getBoolean("Adaptation"),List.copyOf(resistances),tag.getDouble("AdaptCap"));
        }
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
        var ids=MechanicState.assigned(mob).stream().filter(id->MechanicState.has(mob,id)).toList();
        boolean guarded=MechanicState.boundAlly(mob);
        UUID guardianId=guarded?state.getUUID("Guardian"):null;
        var level=mob.level() instanceof net.minecraft.server.level.ServerLevel server?server:null;
        boolean guardActive=guarded && level!=null && MechanicState.activeGuardian(level,mob)!=null;
        var units=ids.contains(MechanicState.GUARD)?MechanicState.guardedUnits(mob):List.<UUID>of();
        var unitStates=new ArrayList<GuardedUnit>(units.size());
        for(var id:units) {
            if(level!=null && level.getEntity(id) instanceof Mob unit && MechanicState.protects(mob,unit))
                unitStates.add(new GuardedUnit(id,true,MechanicState.activeGuardian(level,unit)==mob));
            else unitStates.add(new GuardedUnit(id,false,false));
        }
        boolean armor=ids.contains(MechanicState.ARMOR);
        double pool=armor?state.getDouble("ArmorPool"):0;
        boolean frenzy=ids.contains(MechanicState.FRENZY);
        boolean strong=ids.contains(MechanicState.STRONG);
        long now=mob.level().getGameTime();
        UUID strikeTarget=strong && state.hasUUID("StrikeTarget")?state.getUUID("StrikeTarget"):null;
        if(strikeTarget!=null && (mob.getTarget()==null || !mob.getTarget().isAlive()
                || !strikeTarget.equals(mob.getTarget().getUUID())
                || now>=state.getLong("StrikeReady")+MechanicDamage.STRIKE_WINDOW))strikeTarget=null;
        long strikeReady=strikeTarget==null?0:state.getLong("StrikeReady");
        boolean window=strongWindowOpen(state,strikeTarget,now);
        double tough=ids.contains(MechanicState.TOUGH_RARE)?MechanicState.TOUGH_RARE_MULTIPLIER
                :ids.contains(MechanicState.TOUGH)?MechanicState.TOUGH_MULTIPLIER:1.0;
        boolean symbiont=MechanicState.boundSymbiont(mob);
        UUID symbiontId=symbiont?state.getUUID("Symbiont"):null;
        boolean symbiosisActive=symbiont && level!=null && MechanicState.activeSymbiont(level,mob)!=null;
        boolean adaptation=ids.contains(MechanicState.ADAPTATION);
        var resistances=new ArrayList<Double>();
        if(adaptation) {
            for(int i=0;i<MechanicDamage.ADAPT_CATEGORIES;i++)
                resistances.add(MechanicDamage.resist(state,i));
        }
        double adaptCap=adaptation?state.getCompound(MechanicState.ADAPT).getDouble("Cap"):0;
        return new Snapshot(
                ids,guarded,guardianId,guardActive,units,unitStates,
                armor,armor&&pool<=0,pool,armor?mob.getMaxHealth()*MechanicState.ARMOR_RATIO:0,
                frenzy&&state.getBoolean("FrenzyWarned"),frenzy&&state.getBoolean("FrenzyTriggered"),
                frenzy&&state.getBoolean("FrenzyPending"),frenzy?state.getLong("FrenzyReady"):0,
                strikeTarget!=null,window,strikeTarget,strikeReady,tough,
                symbiont,symbiontId,symbiosisActive,adaptation,List.copyOf(resistances),adaptCap);
    }
}
