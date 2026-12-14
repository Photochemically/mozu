package dev.expedition.bridge.portal;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.SpecialFamilyLedger.*;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import net.minecraft.core.*;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.EntityTravelToDimensionEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.dimdev.dimdoors.world.ModDimensions;

/** Synchronous adapters at the three native creation calls. Never guess parentage from a radius. */
public final class SpecialMobEvents {
    private static String id(EntityType<?> type){return BuiltInRegistries.ENTITY_TYPE.getKey(type).toString();}

    static PortalRecord owner(ServerLevel level,Mob root,CompoundTag tag) {
        if(!level.dimension().equals(ModDimensions.DUNGEON) || !level.getServer().isSameThread()
                || tag==null || !SpecialMobFamily.isRoot(root) || root.level()!=level || root.isRemoved() || !tag.hasUUID("Portal")
                || !tag.contains("Pocket",Tag.TAG_INT) || !root.getUUID().equals(SpecialMobFamily.familyOfState(tag))
                || !SpecialMobCompat.isRootBody(tag.getString("Root"),id(root.getType())))return null;
        var portal=ExpeditionSavedData.get(level.getServer()).get(tag.getUUID("Portal"));
        if(!PocketMovement.matches(portal,tag.getUUID("Portal"),tag.getInt("Pocket"),level.dimension().location().toString())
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

    /**
     * P2 daylight-vanish guard (SPECIAL_MOB_COMPAT.md): the nightmare stalker and the
     * restless spirit discard themselves (and the spirit burns) at day through per-tick
     * procedures gated by the disappearance-of-spirits game rule. A budget-drawn pocket
     * root must keep its slot: its vanish and burn are cancelled inside the expedition
     * context, while natural spawns in other dimensions keep the native behavior.
     */
    public static boolean keepWandering(LevelAccessor world,Entity entity,boolean burn) {
        if(!(world instanceof ServerLevel level) || !(entity instanceof Mob mob)
                || !SpecialMobFamily.isRoot(mob))return false;
        var state=SpecialMobFamily.state(mob);
        var type=state.getString("Root");
        if(!SpecialMobCompat.isDaylightVanishMob(type) || burn && !SpecialMobCompat.RESTLESS_SPIRIT.equals(type))return false;
        var portal=owner(level,mob,state);
        if(portal==null || !present(level,mob))return false;
        portal.movement().record(burn?PocketMovement.Signal.BURN_KEPT:PocketMovement.Signal.VANISH_KEPT);
        return true;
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

    /**
     * P3 mutant-creeper combat minions (SPECIAL_MOB_COMPAT.md): the native
     * {@code SpawnMinionsGoal} raises 1-4 untamed minions per activation with no ledger at
     * all. Managed roots route every minion through the family ledger under the per-root
     * concurrent cap; unmanaged creepers keep the native unchecked path. Minion seats are
     * durable: death or despawn releases them, chunk unload does not.
     */
    public static boolean admitMinion(Level level,Mob root,Entity child) {
        if(!SpecialMobFamily.isRoot(root))return level.addFreshEntity(child);
        if(!(level instanceof ServerLevel server) || !(child instanceof Mob minion)
                || !SpecialMobCompat.MUTANT_CREEPER.equals(id(root.getType())))return false;
        var state=SpecialMobFamily.state(root);
        var portal=owner(server,root,state);
        if(portal==null)return false;
        var family=portal.specialFamilies().forRoot(root.getUUID(),SpecialMobCompat.MUTANT_CREEPER);
        var result=family.attempt(()->{
            if(!SpecialMobCompat.CREEPER_MINION.equals(id(minion.getType()))
                    || !inside(portal,minion.blockPosition())
                    || !ReinforcementEvents.awayFromDoors(portal,minion.blockPosition()))
                return Addition.failed(Result.UNSAFE);
            if(!level.addFreshEntity(minion) || !present(server,minion))return Addition.failed(Result.REJECTED);
            if(!inside(portal,minion.blockPosition()) || !minion.addTag(SpecialMobFamily.SUMMON_TAG)) {
                minion.discard();
                return Addition.failed(Result.REJECTED);
            }
            minion.getPersistentData().put(SpecialMobFamily.KEY,SpecialMobFamily.summonState(state));
            return Addition.accepted(minion.getUUID());
        });
        portal.movement().record(result==Result.ADMITTED
                ?PocketMovement.Signal.MINION_ADMITTED:PocketMovement.Signal.MINION_DENIED);
        observeMinion(server,result);
        return result==Result.ADMITTED;
    }

    /**
     * P3 charged-creeper lightning (SPECIAL_MOB_COMPAT.md): a charged mutant creeper summons
     * a lightning bolt onto itself during its charge attack; the bolt ignites the ground and
     * bypasses every environment-protection layer. Managed pocket roots keep the charge
     * knockback and damage but skip the bolt. Charged state itself still requires an external
     * lightning strike, so this only narrows a rare native edge.
     */
    public static boolean keepLightning(Level level,Mob root) {
        if(!(level instanceof ServerLevel server) || !SpecialMobFamily.isRoot(root)
                || !SpecialMobCompat.MUTANT_CREEPER.equals(id(root.getType())))return false;
        var state=SpecialMobFamily.state(root);
        var portal=owner(server,root,state);
        if(portal==null)return false;
        portal.movement().record(PocketMovement.Signal.LIGHTNING_KEPT);
        SpawnGuardCounters.SPECIAL_LIGHTNING_KEPT.incrementAndGet();
        return true;
    }

    /**
     * P3 firelight death fire (SPECIAL_MOB_COMPAT.md): the death-time procedure writes a FIRE
     * block at the entity cell when the block below is air. That direct write bypasses the
     * three environment-protection layers, so the guard replays the native FLAME particles and
     * skips the fire for managed pocket roots. The entity is already removed (KILLED) here;
     * identity comes from the persistent family state, not aliveness. Natural firelights in
     * other dimensions keep the native death effect.
     */
    public static boolean firelightDeath(LevelAccessor world,Entity entity,double x,double y,double z) {
        if(!(world instanceof ServerLevel level) || !(entity instanceof Mob mob)
                || !SpecialMobFamily.isRoot(mob))return false;
        var state=SpecialMobFamily.state(mob);
        if(!SpecialMobCompat.FIRELIGHT.equals(state.getString("Root"))
                || !state.hasUUID("Portal") || !state.contains("Pocket",Tag.TAG_INT))return false;
        var data=ExpeditionSavedData.get(level.getServer());
        var portal=data.get(state.getUUID("Portal"));
        if(portal==null || !PocketMovement.matches(portal,state.getUUID("Portal"),state.getInt("Pocket"),
                level.dimension().location().toString())
                || !inside(portal,BlockPos.containing(x,y,z)))return false;
        portal.movement().record(PocketMovement.Signal.FIRE_KEPT);
        SpawnGuardCounters.SPECIAL_FIRE_KEPT.incrementAndGet();
        // Native visual replay: three flame particles with the same spread and speed.
        level.sendParticles(ParticleTypes.FLAME,x,y,z,3,0.3,0.3,0.3,1.0);
        return true;
    }

    private static void observeMinion(ServerLevel level,Result result) {
        ExpeditionSavedData.get(level.getServer()).setDirty();
        (result==Result.ADMITTED?SpawnGuardCounters.SPECIAL_MINION_ADOPTED
                :SpawnGuardCounters.SPECIAL_MINION_DENIED).incrementAndGet();
    }

    static boolean present(ServerLevel level,Mob child) {
        return level.getEntity(child.getUUID())==child && child.isAlive() && !child.isRemoved();
    }

    static void observe(ServerLevel level,Result result,boolean split) {
        ExpeditionSavedData.get(level.getServer()).setDirty();
        boolean ok=result==Result.ADMITTED;
        if(split)(ok?SpawnGuardCounters.SPECIAL_CHILD_ADOPTED:SpawnGuardCounters.SPECIAL_CHILD_DENIED).incrementAndGet();
        else (ok?SpawnGuardCounters.SPECIAL_SUMMON_ADOPTED:SpawnGuardCounters.SPECIAL_SUMMON_DENIED).incrementAndGet();
    }

    @SubscribeEvent public void travel(EntityTravelToDimensionEvent event) {
        if(event.getEntity() instanceof Mob mob && EndermanMovement.managed(mob)
                && !mob.level().dimension().equals(event.getDimension()))event.setCanceled(true);
    }

    /** Bound clones do not survive chunk unload. Durable zombie summons keep their seats. */
    @SubscribeEvent public void left(EntityLeaveLevelEvent event) {
        if(!(event.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread()
                || !(event.getEntity() instanceof Mob mob) || mob.getRemovalReason()==null
                || !level.dimension().equals(ModDimensions.DUNGEON) || !SpecialMobFamily.isSummon(mob))return;
        var state=SpecialMobFamily.state(mob);
        if(!state.hasUUID("Portal") || !state.hasUUID("Family") || !state.contains("Pocket",Tag.TAG_INT))return;
        var data=ExpeditionSavedData.get(level.getServer());
        var p=data.get(state.getUUID("Portal"));
        if(p==null || p.destination()==null || p.destination().nativePocketId()!=state.getInt("Pocket"))return;
        var family=p.specialFamilies().all().get(state.getUUID("Family"));
        if(family==null || !family.root().equals(state.getString("Root")))return;
        boolean expired=family.transientClones() && SpecialMobCompat.ENDERSOUL_CLONE.equals(id(mob.getType()))
                && mob.getRemovalReason()==Entity.RemovalReason.UNLOADED_TO_CHUNK;
        if((expired || mob.getRemovalReason().shouldDestroy()) && family.release(mob.getUUID()))data.setDirty();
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
