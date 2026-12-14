package dev.expedition.bridge.portal;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.SpecialFamilyLedger.*;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.dimdev.dimdoors.world.ModDimensions;

/** Synchronous adapters at the three native creation calls. Never guess parentage from a radius. */
public final class SpecialMobEvents {
    private static String id(EntityType<?> type){return BuiltInRegistries.ENTITY_TYPE.getKey(type).toString();}

    private static PortalRecord owner(ServerLevel level,Mob root,CompoundTag tag) {
        if(!level.dimension().equals(ModDimensions.DUNGEON) || !level.getServer().isSameThread()
                || root.level()!=level || root.isRemoved() || !tag.hasUUID("Portal")
                || !tag.contains("Pocket",Tag.TAG_INT) || !root.getUUID().equals(SpecialMobFamily.familyOfState(tag))
                || !id(root.getType()).equals(tag.getString("Root")))return null;
        var portal=ExpeditionSavedData.get(level.getServer()).get(tag.getUUID("Portal"));
        if(portal==null || portal.phase()!=PortalRecord.Phase.READY || portal.destination()==null
                || portal.destination().nativePocketId()!=tag.getInt("Pocket")
                || !inside(portal,root.blockPosition())
                || !GoldPortalService.nativeIdentityMatches(level.getServer(),portal))return null;
        return portal;
    }

    private static boolean inside(PortalRecord p,BlockPos pos) {
        return p.destination().bounds().contains(pos.getX(),pos.getY(),pos.getZ());
    }

    // Preserve native spawn/finalize and rotation. A veto can still return a non-null object.
    public static Entity split(EntityType<?> type,ServerLevel level,BlockPos requested,MobSpawnType reason,Entity source) {
        if(!(source instanceof Mob root) || !SpecialMobFamily.isRoot(root))
            return type.spawn(level,requested,reason);
        var state=SpecialMobFamily.state(root);
        var portal=owner(level,root,state);
        String rootId=id(root.getType()), childId=id(type);
        if(portal==null || reason!=MobSpawnType.MOB_SUMMONED
                || !SpecialMobCompat.familyChildren(rootId).contains(childId))return null;
        var family=portal.specialFamilies().forRoot(root.getUUID(),rootId);
        var result=family.attempt(()->{
            var pos=landing(level,portal,root,type,requested);
            if(pos==null)return Addition.failed(Result.UNSAFE);
            // Mirror EntityType.spawn(...,false,false). Prepare *only* the new mob before
            // add so StartTracking sees its paid cue. A rejected object owns no receipt.
            var created=type.create(level,null,null,pos,reason,false,false);
            if(!(created instanceof Mob child) || !child.addTag(SpecialMobFamily.CHILD_TAG))
                return Addition.failed(Result.REJECTED);
            boolean heir=family.heir()==null;
            child.getPersistentData().put(SpecialMobFamily.KEY,SpecialMobFamily.childState(state,childId,heir));
            child.setPersistenceRequired();
            if(heir)MechanicState.transfer(root,child);
            level.addFreshEntityWithPassengers(child);
            if(!present(level,child))return Addition.failed(Result.REJECTED);
            if(!inside(portal,child.blockPosition()) || !SpecialMobFamily.isChild(child)) {
                child.discard();
                return Addition.failed(Result.REJECTED);
            }
            if(heir) {
                SpecialMobFamily.recordHeir(state,child.getUUID());
                ReinforcementEvents.adoptReceipt(root,child);
            }
            return Addition.accepted(child.getUUID());
        });
        observe(level,result,true);
        if(result!=Result.ADMITTED)return null;
        var units=family.members();
        return level.getEntity(units.get(units.size()-1));
    }

    /** Both native procedures otherwise discard the root unconditionally, even on two vetoes. */
    public static boolean keepRoot(Entity entity) {
        return entity instanceof Mob mob && SpecialMobFamily.isRoot(mob)
                && !SpecialMobFamily.hasHeir(SpecialMobFamily.state(mob));
    }

    /** Only the zombie created by this exact update(summoner) consumes that summoner's slots. */
    public static boolean resurrect(Level world,Entity entity,Object source) {
        if(!(source instanceof Mob root) || !SpecialMobFamily.isRoot(root))return world.addFreshEntity(entity);
        if(!(world instanceof ServerLevel level) || !(entity instanceof Mob child)
                || !SpecialMobCompat.MUTANT_ZOMBIE.equals(id(root.getType())))return false;
        var state=SpecialMobFamily.state(root);
        var portal=owner(level,root,state);
        if(portal==null)return false;
        var family=portal.specialFamilies().forRoot(root.getUUID(),SpecialMobCompat.MUTANT_ZOMBIE);
        var result=family.attempt(()->{
            if(!SpecialMobCompat.isResurrectedZombie(id(child.getType()))
                    || !inside(portal,child.blockPosition()) || !ReinforcementEvents.awayFromDoors(portal,child.blockPosition()))
                return Addition.failed(Result.UNSAFE);
            if(!level.addFreshEntity(child) || !present(level,child))return Addition.failed(Result.REJECTED);
            if(!inside(portal,child.blockPosition()) || !child.addTag(SpecialMobFamily.SUMMON_TAG)) {
                child.discard();
                return Addition.failed(Result.REJECTED);
            }
            child.getPersistentData().put(SpecialMobFamily.KEY,SpecialMobFamily.summonState(state));
            return Addition.accepted(child.getUUID());
        });
        observe(level,result,false);
        return result==Result.ADMITTED;
    }

    private static boolean present(ServerLevel level,Mob child) {
        return level.getEntity(child.getUUID())==child && child.isAlive() && !child.isRemoved();
    }

    private static void observe(ServerLevel level,Result result,boolean split) {
        ExpeditionSavedData.get(level.getServer()).setDirty();
        boolean ok=result==Result.ADMITTED;
        if(split)(ok?SpawnGuardCounters.SPECIAL_CHILD_ADOPTED:SpawnGuardCounters.SPECIAL_CHILD_DENIED).incrementAndGet();
        else (ok?SpawnGuardCounters.SPECIAL_SUMMON_ADOPTED:SpawnGuardCounters.SPECIAL_SUMMON_DENIED).incrementAndGet();
    }

    /** Only genuine destruction releases a seat. Distance, dimension travel and chunk unload do not. */
    @SubscribeEvent public void left(EntityLeaveLevelEvent event) {
        if(!(event.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread()
                || !(event.getEntity() instanceof Mob mob) || mob.getRemovalReason()==null
                || !mob.getRemovalReason().shouldDestroy() || !SpecialMobFamily.isSummon(mob))return;
        var state=SpecialMobFamily.state(mob);
        if(!state.hasUUID("Portal") || !state.hasUUID("Family"))return;
        var data=ExpeditionSavedData.get(level.getServer());
        var p=data.get(state.getUUID("Portal"));
        if(p==null || p.destination()==null || p.destination().nativePocketId()!=state.getInt("Pocket"))return;
        var family=p.specialFamilies().all().get(state.getUUID("Family"));
        if(family!=null && family.release(mob.getUUID()))data.setDirty();
    }

    // Try the native cell first, then its immediate neighbors. Never load a chunk or move the player.
    private static BlockPos landing(ServerLevel level,PortalRecord p,Mob root,EntityType<?> type,BlockPos at) {
        for(var cell:BlockPos.withinManhattan(at,1,0,1)) {
            if(!inside(p,cell.below()) || !inside(p,cell.above()) || !ReinforcementEvents.awayFromDoors(p,cell)
                    || !level.hasChunksAt(cell.offset(-1,-1,-1),cell.offset(1,3,1)))continue;
            var floor=level.getBlockState(cell.below());
            if(!floor.isFaceSturdy(level,cell.below(),Direction.UP) || floor.getBlock() instanceof FallingBlock
                    || !floor.getFluidState().isEmpty() || SafeLanding.hazardous(floor))continue;
            AABB box=type.getAABB(cell.getX()+0.5,cell.getY(),cell.getZ()+0.5);
            if(!level.getWorldBorder().isWithinBounds(box) || !level.noCollision(root,box)
                    || level.containsAnyLiquid(box) || SafeLanding.hazardous(level.getBlockState(cell))
                    || SafeLanding.hazardous(level.getBlockState(cell.above())))continue;
            if(level.getEntitiesOfClass(LivingEntity.class,box,e->e!=root && e.isAlive()).isEmpty())
                return cell.immutable();
        }
        return null;
    }
}
