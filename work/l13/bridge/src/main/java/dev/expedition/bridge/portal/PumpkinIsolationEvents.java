package dev.expedition.bridge.portal;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.PumpkinIsolation.Cell;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.dimdev.dimdoors.world.ModDimensions;

import static dev.expedition.bridge.domain.PocketMovement.Signal.*;

/** Local to the BiC callbacks. Never guess a member's owner from a nearby mob or accept a stale UUID. */
public final class PumpkinIsolationEvents {
    private PumpkinIsolationEvents() {}

    private static boolean arena(ServerLevel level,BlockPos pos) {
        return level.dimension()==ModDimensions.DUNGEON && PumpkinTrigger.pilot(InstanceSpawnGuard.ownerAt(level,pos));
    }

    private static boolean scoped(ServerLevel level,Entity e) {
        // UUID fallback only in the dungeon dimension, including a reserved mob with stripped NBT.
        return PumpkinFollowers.marked(e) || PumpkinPhases.managedSplit(e) || arena(level,e.blockPosition());
    }

    private static boolean present(ServerLevel level,Entity e) {
        return e.level()==level && e.isAlive() && e.isAddedToWorld() && !e.isRemoved()
                && level.getEntity(e.getUUID())==e;
    }

    private static PortalRecord owner(ServerLevel level,Entity e) {
        if(!(e instanceof Mob mob) || !present(level,e))return null;
        return PumpkinFollowers.marked(e)?PumpkinFollowers.member(level,mob):PumpkinPhases.owner(level,mob);
    }

    /** BiC reads several columns BEFORE choosing one of four hit teleports. Do not load them to decide. */
    public static BlockState probe(LevelAccessor world,BlockPos pos,Entity source) {
        if(!(world instanceof ServerLevel level))return world.getBlockState(pos);
        if(!level.getServer().isSameThread())return Blocks.BEDROCK.defaultBlockState();
        if(!scoped(level,source))return world.getBlockState(pos);
        var p=owner(level,source);
        if(p!=null && PumpkinIsolation.activeBoss(p,source.getUUID(),PumpkinPhases.id(source.getType()))
                && !level.isOutsideBuildHeight(pos) && level.getWorldBorder().isWithinBounds(pos)
                && InstanceSpawnGuard.ownerAt(level,pos)==p
                && level.getChunkSource().getChunkNow(pos.getX()>>4,pos.getZ()>>4)!=null)return world.getBlockState(pos);
        if(p!=null)p.movement().record(PUMPKIN_PROBE_DENIED);
        return Blocks.BEDROCK.defaultBlockState();
    }

    public static void move(Entity entity,double x,double y,double z) {
        if(!(entity.level() instanceof ServerLevel level))return; // vanilla teleportTo is server-only
        if(!level.getServer().isSameThread())return;
        if(!scoped(level,entity) && !arena(level,BlockPos.containing(x,y,z))) {
            entity.teleportTo(x,y,z);
            return;
        }
        var p=owner(level,entity);
        if(p==null)return;
        var destination=landing(level,p,entity,x,y,z);
        if(destination==null || owner(level,entity)!=p
                || !PumpkinIsolation.activeBoss(p,entity.getUUID(),PumpkinPhases.id(entity.getType()))) {
            p.movement().record(PUMPKIN_MOVE_DENIED);
            return;
        }
        entity.teleportTo(destination.x,destination.y,destination.z);
        p.movement().record(present(level,entity) && entity.position().distanceToSqr(destination)<1e-8
                ?PUMPKIN_MOVED:PUMPKIN_MOVE_MISSED);
    }

    private static Vec3 landing(ServerLevel level,PortalRecord p,Entity body,double x,double y,double z) {
        var bounds=p.destination().bounds();
        if(!PumpkinIsolation.activeBoss(p,body.getUUID(),PumpkinPhases.id(body.getType()))
                || body.isPassenger() || body.isVehicle() || !PocketMovement.request(bounds,x,y,z))return null;
        var feet=new Vec3(x,y,z);
        var box=body.getDimensions(Pose.STANDING).makeBoundingBox(feet)
                .minmax(body.getType().getDimensions().makeBoundingBox(feet))
                .minmax(body.getBoundingBox().move(feet.subtract(body.position())));
        // Native hit and escape paths request +1 to +3 Y. Test the full drop, never a lateral fallback.
        var cells=PocketMovement.corridor(bounds,box.minX,box.minY,box.minZ,box.maxX,box.maxY,box.maxZ);
        var border=level.getWorldBorder();
        if(cells==null || box.minX<border.getMinX() || box.maxX>border.getMaxX()
                || box.minZ<border.getMinZ() || box.maxZ>border.getMaxZ()
                || cells.minY()<level.getMinBuildHeight() || cells.maxY()>=level.getMaxBuildHeight()
                || !PumpkinIsolation.loaded(cells,(cx,cz)->level.getChunkSource().getChunkNow(cx,cz)!=null))return null;
        var landing=PumpkinIsolation.landing(bounds,cells,(cx,cy,cz)->cell(level,p,new BlockPos(cx,cy,cz)));
        if(landing.isEmpty() || y-landing.getAsInt()>3.0)return null;
        var dest=new Vec3(x,landing.getAsInt(),z);
        AABB sweep=box.expandTowards(0,dest.y-y,0);
        if(!level.noCollision(body,sweep)
                || !level.getEntitiesOfClass(LivingEntity.class,sweep,e->e!=body && e.isAlive() && !e.isSpectator()).isEmpty())
            return null;
        return dest;
    }

    private static Cell cell(ServerLevel level,PortalRecord p,BlockPos pos) {
        if(level.isOutsideBuildHeight(pos) || InstanceSpawnGuard.ownerAt(level,pos)!=p
                || !ReinforcementEvents.awayFromDoors(p,pos))return Cell.BLOCKED;
        var site=SafeLanding.site(level,pos);
        if(p.isProtectedBlock(site) || p.isInternalDevice(site))return Cell.BLOCKED;
        var state=level.getBlockState(pos);
        if(state.isAir())return Cell.OPEN;
        var key=BuiltInRegistries.BLOCK.getKey(state.getBlock());
        if(!state.getFluidState().isEmpty() || SafeLanding.hazardous(state)
                || key.getNamespace().equals("born_in_chaos_v1") && key.getPath().startsWith("fel_soil"))
            return Cell.BLOCKED;
        var shape=state.getCollisionShape(level,pos);
        if(shape.isEmpty())return Cell.OPEN;
        return !(state.getBlock() instanceof FallingBlock) && Block.isShapeFullBlock(shape)?Cell.SUPPORT:Cell.BLOCKED;
    }

    /** At the actual addEffect call, after BiC's type check. Check both ends, including an outside caster. */
    public static boolean regenerate(LivingEntity target,MobEffectInstance effect,Entity source) {
        if(!(source.level() instanceof ServerLevel level) || !level.getServer().isSameThread()
                || target.level()!=level)return false;
        if(!scoped(level,source) && !scoped(level,target))return target.addEffect(effect);
        var from=owner(level,source);
        var to=owner(level,target);
        if(effect.getEffect()!=MobEffects.REGENERATION
                || !new AABB(source.position(),source.position()).inflate(10).intersects(target.getBoundingBox())
                || !PumpkinIsolation.canRegen(from,source.getUUID(),PumpkinPhases.id(source.getType()),
                                               to,target.getUUID(),PumpkinPhases.id(target.getType()))) {
            var observed=from!=null?from:to;
            if(observed!=null)observed.movement().record(PUMPKIN_REGEN_DENIED);
            return false;
        }
        boolean applied=target.addEffect(effect);
        from.movement().record(applied?PUMPKIN_REGEN_APPLIED:PUMPKIN_REGEN_REJECTED);
        return applied;
    }
}
