package dev.expedition.bridge.portal;

import dev.expedition.bridge.domain.BossEncounter;
import dev.expedition.bridge.domain.PocketPopulation;
import dev.expedition.bridge.domain.PortalRecord;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.phys.AABB;
import org.dimdev.dimdoors.world.ModDimensions;

/** Only the three BiC caller procedures. The regular Forge admission event still owns the quota. */
public final class TowerSummons {
    private static final String PARENT="expedition_bridge:tower_caller";
    private static final String INSTANCE="expedition_bridge:tower_instance";
    private TowerSummons() {}

    static boolean summoned(Mob mob) {
        return mob.getSpawnType()==MobSpawnType.MOB_SUMMONED
                || (mob.getPersistentData().hasUUID(PARENT) && mob.getPersistentData().hasUUID(INSTANCE));
    }

    enum Action { NATIVE, REJECT, BIND }

    static Action decide(PortalRecord from,PortalRecord to,String parent,String child) {
        if(!BossEncounter.callerTower(from) && !BossEncounter.callerTower(to))return Action.NATIVE;
        if(from==null || from!=to)return Action.REJECT;
        if(dev.expedition.bridge.domain.DarkSite.selected(from)
                && (from.effectiveTier()<4||from.effectiveTier()<5&&PocketPopulation.IMP.equals(child)))return Action.REJECT;
        boolean valid=switch(parent) {
            case "born_in_chaos_v1:bonescaller_not_despawn" -> PocketPopulation.BABY.equals(child);
            case BossEncounter.TOWER_CALLER, BossEncounter.STAGE_TWO -> PocketPopulation.IMP.equals(child);
            default -> false;
        };
        return valid?Action.BIND:Action.REJECT;
    }

    static boolean fits(dev.expedition.bridge.domain.BlockBounds bounds,AABB box) {
        return box.minX>=bounds.minX() && box.maxX<=bounds.maxX()+1.0
                && box.minY>=bounds.minY() && box.maxY<=bounds.maxY()+1.0
                && box.minZ>=bounds.minZ() && box.maxZ<=bounds.maxZ()+1.0;
    }

    public static Entity spawn(EntityType<?> type,ServerLevel level,BlockPos pos,MobSpawnType reason,Entity parent) {
        if(reason!=MobSpawnType.MOB_SUMMONED || !level.dimension().equals(ModDimensions.DUNGEON))
            return type.spawn(level,pos,reason);
        var from=InstanceSpawnGuard.ownerAt(level,parent.blockPosition());
        var to=InstanceSpawnGuard.ownerAt(level,pos);
        var action=decide(from,to,BuiltInRegistries.ENTITY_TYPE.getKey(parent.getType()).toString(),
                BuiltInRegistries.ENTITY_TYPE.getKey(type).toString());
        if(action==Action.NATIVE)return type.spawn(level,pos,reason);
        if(action==Action.REJECT || parent.level()!=level || !parent.isAlive())return null;
        // Original offsets can point into the wall. Never relocate to an adjacent room or load new chunks.
        var box=type.getDimensions().makeBoundingBox(pos.getX()+0.5,pos.getY(),pos.getZ()+0.5);
        if(!fits(from.destination().bounds(),box) || !level.hasChunkAt(pos) || !level.noCollision(box))return null;
        var added=type.spawn(level,null,child->{
            child.getPersistentData().putUUID(PARENT,parent.getUUID());
            child.getPersistentData().putUUID(INSTANCE,from.id());
        },pos,reason,false,false);
        return added!=null && level.getEntity(added.getUUID())==added ? added : null;
    }
}
