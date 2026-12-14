package dev.expedition.bridge.portal;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.SpecialFamilyLedger.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.dimdev.dimdoors.world.ModDimensions;
import java.util.List;

import static dev.expedition.bridge.domain.PocketMovement.Signal.*;
import static dev.expedition.bridge.domain.SpecialMobCompat.*;

/** Server-only. A missing or stale identity never grants permission to move a managed body. */
public final class EndermanMovement {
    private EndermanMovement() {}

    private static String id(Mob body){return BuiltInRegistries.ENTITY_TYPE.getKey(body.getType()).toString();}

    public static boolean managed(Mob body) {
        if(!(body.level() instanceof ServerLevel level) || !level.dimension().equals(ModDimensions.DUNGEON))return false;
        String type=id(body);
        return (MUTANT_ENDERMAN.equals(type) || ENDERSOUL_CLONE.equals(type))
                && (body.getTags().contains(SpecialMobFamily.ROOT_TAG) || body.getTags().contains(SpecialMobFamily.SUMMON_TAG)
                || SpecialMobFamily.state(body)!=null);
    }

    private static PortalRecord owner(Mob body) {
        if(!(body.level() instanceof ServerLevel level) || !level.getServer().isSameThread()
                || !SpecialMobEvents.present(level,body))return null;
        var state=SpecialMobFamily.state(body);
        var familyId=SpecialMobFamily.familyOfState(state);
        if(familyId==null || !MUTANT_ENDERMAN.equals(state.getString("Root"))
                || !(level.getEntity(familyId) instanceof Mob root) || !SpecialMobEvents.present(level,root))return null;
        var p=SpecialMobEvents.owner(level,root,SpecialMobFamily.state(root));
        if(p==null || !state.hasUUID("Portal") || !p.id().equals(state.getUUID("Portal"))
                || !state.contains("Pocket",Tag.TAG_INT) || p.destination().nativePocketId()!=state.getInt("Pocket")
                || !within(p,body.getBoundingBox()))return null;
        var family=p.specialFamilies().all().get(familyId);
        if(family==null || !family.transientClones())return null;
        if(body==root)return MUTANT_ENDERMAN.equals(id(body))?p:null;
        return SpecialMobFamily.isSummon(body) && ENDERSOUL_CLONE.equals(id(body))
                && family.ownsClone(body.getUUID())?p:null;
    }

    /** Before the native root scans for ground. Animation preview and completion recheck the final cell. */
    public static boolean request(Mob root,double x,double y,double z) {
        if(!managed(root))return true;
        var p=owner(root);
        if(p==null)return false;
        if(PocketMovement.request(p.destination().bounds(),x,y,z))return true;
        p.movement().record(ROOT_DENIED);
        return false;
    }

    public static boolean animation(Mob root,BlockPos pos,boolean preview) {
        if(!managed(root))return true;
        var p=owner(root);
        if(p==null)return false;
        boolean ok=safe((ServerLevel)root.level(),p,root,Vec3.atBottomCenterOf(pos),0);
        if(!ok || preview)p.movement().record(ok?ROOT_PREVIEW:ROOT_DENIED);
        return ok;
    }

    public static void finished(Mob root,BlockPos pos) {
        if(!managed(root))return;
        var p=owner(root);
        if(p!=null)p.movement().record(root.position().distanceToSqr(Vec3.atBottomCenterOf(pos))<1e-8
                ?ROOT_MOVED:ROOT_MISSED);
    }

    /** The native goal temporarily visits its target, then restores the old location. */
    public static boolean restore(Mob root,double x,double y,double z) {
        if(!managed(root))return true;
        var p=owner(root);
        if(p==null)return false;
        if(safe((ServerLevel)root.level(),p,root,new Vec3(x,y,z),0))return true;
        p.movement().record(ROOT_DENIED);
        return false;
    }

    /** EntityUtil path for an already admitted clone or a morphed root. */
    public static boolean teleport(Mob body,double x,double y,double z) {
        var p=owner(body);
        if(p==null)return false;
        var level=(ServerLevel)body.level();
        var target=ground(level,p,body,x,y,z);
        if(target!=null) {
            body.getNavigation().stop();
            body.setPos(target.x,target.y,target.z);
        }
        boolean moved=target!=null && body.position().distanceToSqr(target)<1e-8;
        boolean clone=SpecialMobFamily.isSummon(body);
        p.movement().record(clone?(moved?CLONE_MOVED:CLONE_DENIED):(moved?ROOT_MOVED:ROOT_DENIED));
        return moved;
    }

    /** Called after native setCloner, before List.add, teleport and addFreshEntity. */
    public static void createClone(Mob root,Mob child,List<Mob> nativeList,double x,double y,double z) {
        var p=owner(root);
        if(p==null || !(root.level() instanceof ServerLevel level) || child.level()!=level
                || !ENDERSOUL_CLONE.equals(id(child)) || child.isAddedToWorld() || child.isRemoved())return;
        var family=p.specialFamilies().all().get(root.getUUID());
        if(family==null || !family.transientClones())return;
        var result=family.attempt(()->{
            var target=ground(level,p,child,x,y,z);
            if(target==null)return Addition.failed(Result.UNSAFE);
            if(!child.addTag(SpecialMobFamily.SUMMON_TAG))return Addition.failed(Result.REJECTED);
            child.getPersistentData().put(SpecialMobFamily.KEY,SpecialMobFamily.summonState(SpecialMobFamily.state(root)));
            child.setPos(target.x,target.y,target.z);
            boolean added=level.addFreshEntity(child);
            if(!added || !SpecialMobEvents.present(level,child) || owner(root)!=p
                    || !SpecialMobFamily.isSummon(child) || !root.getUUID().equals(SpecialMobFamily.familyOf(child))
                    || !SpecialMobFamily.summonState(SpecialMobFamily.state(root)).equals(SpecialMobFamily.state(child))
                    || child.position().distanceToSqr(target)>1e-8 || !safe(level,p,child,child.position(),0)) {
                if(level.getEntity(child.getUUID())==child)child.discard();
                return Addition.failed(Result.REJECTED);
            }
            return Addition.accepted(child.getUUID());
        });
        // getRandomClone() can only select confirmed world members. Do not synthesize death on a veto.
        if(result==Result.ADMITTED)nativeList.add(child);
        SpecialMobEvents.observe(level,result,false);
    }

    /** Keep attack effects and damage, veto only an unsafe displacement. */
    public static void smash(Mob root,LivingEntity victim,double x,double y,double z) {
        if(!managed(root)) {
            victim.teleportTo(x,y,z);
            return;
        }
        var p=owner(root);
        if(p==null)return;
        var level=(ServerLevel)root.level();
        boolean ok=victim.level()==level && victim.isAlive() && !victim.isRemoved()
                && within(p,victim.getBoundingBox())
                && (!(victim instanceof ServerPlayer player) || (!player.isSpectator() && PocketMovement.active(p,player.getUUID())))
                && PocketMovement.smash(x-victim.getX(),y-victim.getY(),z-victim.getZ())
                && safe(level,p,victim,new Vec3(x,Math.floor(victim.getY()),z),y-Math.floor(victim.getY()));
        if(!ok) {
            p.movement().record(SMASH_DENIED);
            return;
        }
        victim.teleportTo(x,y,z);
        p.movement().record(victim.level()==level && victim.position().distanceToSqr(new Vec3(x,y,z))<1e-8
                ?SMASH_MOVED:SMASH_MISSED);
    }

    /** Search down only in the requested loaded column, stopping at the first obstruction. */
    private static Vec3 ground(ServerLevel level,PortalRecord p,Mob body,double x,double y,double z) {
        var b=p.destination().bounds();
        if(!PocketMovement.request(b,x,y,z))return null;
        var start=BlockPos.containing(x,y,z);
        if(!level.hasChunkAt(start))return null;
        int bottom=Math.max(b.minY(),level.getMinBuildHeight());
        for(var floor=start.below();floor.getY()>=bottom;floor=floor.below()) {
            var state=level.getBlockState(floor);
            if(!state.getFluidState().isEmpty() || SafeLanding.hazardous(state))return null;
            if(!state.blocksMotion())continue;
            var dest=Vec3.atBottomCenterOf(floor.above());
            return safe(level,p,body,dest,0)?dest:null;
        }
        return null;
    }

    private static boolean within(PortalRecord p,AABB box) {
        return PocketMovement.contains(p.destination().bounds(),box.minX,box.minY,box.minZ,box.maxX,box.maxY,box.maxZ);
    }

    /** Test the whole standing footprint and, for smash, all the air down to the landing. */
    private static boolean safe(ServerLevel level,PortalRecord p,LivingEntity body,Vec3 feet,double lift) {
        // A morphed root must still fit when its full registered height returns.
        var box=body.getDimensions(Pose.STANDING).makeBoundingBox(feet)
                .minmax(body.getType().getDimensions().makeBoundingBox(feet))
                .minmax(body.getBoundingBox().move(feet.subtract(body.position()))).expandTowards(0,lift,0);
        var cells=PocketMovement.corridor(p.destination().bounds(),box.minX,box.minY,box.minZ,box.maxX,box.maxY,box.maxZ);
        if(cells==null || !level.getWorldBorder().isWithinBounds(box))return false;
        var min=new BlockPos(cells.minX(),cells.minY(),cells.minZ());
        var max=new BlockPos(cells.maxX(),cells.maxY(),cells.maxZ());
        if(min.getY()<level.getMinBuildHeight() || max.getY()>=level.getMaxBuildHeight()
                || !level.hasChunksAt(min.offset(-1,0,-1),max.offset(1,1,1)))return false;
        if(!PocketMovement.clear(cells,(x,y,z,support)->{
            var pos=new BlockPos(x,y,z);
            if(!ReinforcementEvents.awayFromDoors(p,pos))return false;
            var site=SafeLanding.site(level,pos);
            if(p.isProtectedBlock(site) || p.isInternalDevice(site))return false;
            var state=level.getBlockState(pos);
            if(!state.getFluidState().isEmpty() || SafeLanding.hazardous(state))return false;
            return !support || state.isFaceSturdy(level,pos,Direction.UP) && !(state.getBlock() instanceof FallingBlock);
        }))return false;
        return level.noCollision(body,box)
                && level.getEntitiesOfClass(LivingEntity.class,box,e->e!=body && e.isAlive() && !e.isSpectator()).isEmpty();
    }
}
