package dev.expedition.bridge.portal;

import dev.expedition.bridge.ExpeditionBridge;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.PumpkinChain.*;
import dev.expedition.bridge.storage.*;
import java.io.IOException;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.dimdev.dimdoors.world.ModDimensions;

/** Only descendants of a registered acceptance altar participate. A joined entity is not a defeat. */
public final class PumpkinPhases {
    private static final String MARK="expedition_bridge:pumpkin_phase";
    static boolean phaseMarked(Entity e){return e.getPersistentData().contains(MARK);}

    static String id(EntityType<?> type){return BuiltInRegistries.ENTITY_TYPE.getKey(type).toString();}
    static boolean marked(Entity entity) {
        var data=entity.getPersistentData();
        return data.contains(PumpkinSummons.MARK) || data.contains(MARK);
    }

    /** A callback may strip persistent data. Never fall back to native spawning for a reserved UUID. */
    static boolean managedSplit(Entity entity) {
        if(marked(entity))return true;
        if(!(entity.level() instanceof ServerLevel level) || level.dimension()!=ModDimensions.DUNGEON
                || !level.getServer().isSameThread())return false;
        // Only on native stage and summon instructions, never on every ordinary mob tick.
        for(var p:ExpeditionSavedData.get(level.getServer()).records())
            if(p.pumpkin()!=null && p.pumpkin().reserved(entity.getUUID()))return true;
        return false;
    }

    /** Resolve the recorded portal, never the closest entity or the most recent summon. */
    static PortalRecord checkedPortal(ServerLevel level,Mob mob,CompoundTag mark) {
        if(mob.level()!=level || level.dimension()!=ModDimensions.DUNGEON || !level.getServer().isSameThread())return null;
        if(!mark.hasUUID("Portal") || !mark.contains("Pocket",Tag.TAG_INT))return null;
        var p=ExpeditionSavedData.get(level.getServer()).get(mark.getUUID("Portal"));
        if(!PumpkinTrigger.pilot(p) || p.phase()!=PortalRecord.Phase.READY || p.pumpkin()==null
                || p.pumpkin().chain()==null || p.pumpkin().pocket()!=mark.getInt("Pocket")
                || !TowerSummons.fits(p.destination().bounds(),mob.getBoundingBox())
                || InstanceSpawnGuard.ownerAt(level,mob.blockPosition())!=p
                || !GoldPortalService.nativeIdentityMatches(level.getServer(),p))return null;
        return p;
    }

    static PortalRecord owner(ServerLevel level,Mob mob) {
        if(mob.level()!=level || level.dimension()!=ModDimensions.DUNGEON || !level.getServer().isSameThread())return null;
        var data=mob.getPersistentData();
        boolean root=data.contains(PumpkinSummons.MARK);
        if(root==data.contains(MARK) || PumpkinFollowers.marked(mob))return null;
        var mark=data.getCompound(root?PumpkinSummons.MARK:MARK);
        var p=checkedPortal(level,mob,mark);
        if(p==null)return null;
        if(root)return PumpkinSummons.operatorMatches(p,mark) && p.pumpkin().matches(mob.getUUID(),id(mob.getType()))?p:null;
        var claim=p.pumpkin().claim();
        if(!mark.hasUUID("Parent") || !mark.hasUUID("Root") || !mark.getUUID("Root").equals(claim.entity())
                || !mark.getString("Branch").equals(claim.branch().name()))return null;
        for(var role:Role.values())if(role.name().equals(mark.getString("Role"))
                && p.pumpkin().chain().matches(role,mark.getUUID("Parent"),mob.getUUID(),id(mob.getType())))return p;
        return null;
    }

    /** Called immediately before the original discard. Only a verified pair releases that call. */
    public static boolean allowDiscard(Entity entity) {
        if(!managedSplit(entity))return true;
        if(!(entity instanceof Mob parent) || !(parent.level() instanceof ServerLevel level))return false;
        var p=owner(level,parent);
        if(p==null || !p.defeatedBosses().isEmpty())return false;
        try {
            return p.pumpkin().chain().advance(parent.getUUID(),id(parent.getType()),level.getGameTime(),
                    new Split(level,p,parent));
        } catch(RuntimeException ex) {
            ExpeditionBridge.LOGGER.error("Interrupted pumpkin phase for {} on {}",parent.getUUID(),p.id(),ex);
            return false;
        }
    }

    /** Preserve BiC's server-side rotation and effects without a second add. */
    public static Entity nativeResult(EntityType<?> type,ServerLevel level,BlockPos pos,MobSpawnType reason,Entity entity) {
        if(!managedSplit(entity))return type.spawn(level,pos,reason);
        if(!(entity instanceof Mob parent) || reason!=MobSpawnType.MOB_SUMMONED)return null;
        var p=owner(level,parent);
        if(p==null)return null;
        var chain=p.pumpkin().chain();
        for(var e:chain.entries()) {
            if(!e.parent().equals(parent.getUUID()) || e.status()!=Status.JOINED || !chain.type(e.role()).equals(id(type)))continue;
            var child=level.getEntity(e.entity());
            if(child instanceof Mob mob && child.getType()==type && mob.isAlive() && owner(level,mob)==p)return mob;
        }
        return null;
    }

    static boolean checkpoint(ServerLevel level,PortalRecord portal) {
        var data=ExpeditionSavedData.get(level.getServer());
        data.setDirty();
        try {
            PortalCheckpoint.write(level.getServer(),data);
            return true;
        } catch(IOException ex) {
            ExpeditionBridge.LOGGER.error("Cannot checkpoint pumpkin phase on {}",portal.id(),ex);
            return false;
        }
    }

    static boolean inside(ServerLevel level,PortalRecord portal,AABB box) {
        return TowerSummons.fits(portal.destination().bounds(),box) && level.getWorldBorder().isWithinBounds(box)
                && level.hasChunksAt(BlockPos.containing(box.minX,box.minY,box.minZ),
                        BlockPos.containing(Math.nextDown(box.maxX),Math.nextDown(box.maxY),Math.nextDown(box.maxZ)));
    }

    private record Split(ServerLevel level,PortalRecord portal,Mob parent) implements Admission {
        public boolean checkpoint(){return PumpkinPhases.checkpoint(level,portal);}
        public boolean parentPresent() {
            return parent.isAlive() && level.getEntity(parent.getUUID())==parent && owner(level,parent)==portal;
        }
        private boolean inside(AABB box){return PumpkinPhases.inside(level,portal,box);}
        private BlockPos location(Role role) {
            return BlockPos.containing(parent.getX(),parent.getY()+(role==Role.RIDER?1.3:0),parent.getZ());
        }
        public boolean canPlace(Role role) {
            var type=BuiltInRegistries.ENTITY_TYPE.getOptional(ResourceLocation.parse(portal.pumpkin().chain().type(role)));
            if(type.isEmpty())return false;
            var pos=location(role);
            var box=type.get().getDimensions().makeBoundingBox(pos.getX()+0.5,pos.getY(),pos.getZ()+0.5);
            return inside(box) && InstanceSpawnGuard.ownerAt(level,pos)==portal
                    && !level.getBlockCollisions(parent,box).iterator().hasNext() && !level.containsAnyLiquid(box);
        }
        public Status add(Entry ticket) {
            var trigger=portal.pumpkin();
            var type=BuiltInRegistries.ENTITY_TYPE.getOptional(ResourceLocation.parse(trigger.chain().type(ticket.role())));
            if(type.isEmpty() || level.getEntity(ticket.entity())!=null)return Status.PENDING;
            var pos=location(ticket.role());
            if(!inside(type.get().getDimensions().makeBoundingBox(pos.getX()+0.5,pos.getY(),pos.getZ()+0.5))
                    || InstanceSpawnGuard.ownerAt(level,pos)!=portal)return Status.REFUSED;
            var candidate=type.get().create(level,null,null,pos,MobSpawnType.MOB_SUMMONED,false,false);
            if(!(candidate instanceof Mob mob))return Status.REFUSED;
            if(mob.isAddedToWorld() || mob.isRemoved() || mob.level()!=level || !parentPresent())return Status.PENDING;
            var box=mob.getBoundingBox();
            // The native body and head can overlap each other and the outgoing parent.
            if(!mob.isAlive() || mob.isVehicle() || mob.isPassenger() || !inside(box)
                    || level.getBlockCollisions(mob,box).iterator().hasNext() || level.containsAnyLiquid(box)
                    || InstanceSpawnGuard.ownerAt(level,mob.blockPosition())!=portal)return Status.REFUSED;
            mob.setUUID(ticket.entity());
            mob.setPersistenceRequired();
            var mark=new CompoundTag();
            mark.putUUID("Portal",portal.id());
            mark.putInt("Pocket",trigger.pocket());
            mark.putUUID("Root",trigger.claim().entity());
            mark.putString("Branch",trigger.claim().branch().name());
            mark.putUUID("Parent",ticket.parent());
            mark.putString("Role",ticket.role().name());
            mob.getPersistentData().put(MARK,mark);
            boolean added=level.addFreshEntity(mob);
            var actual=level.getEntity(ticket.entity());
            var result=classify(added,mob,actual,mob.isAddedToWorld(),mob.isRemoved(),mob.isAlive(),
                    mob.getUUID().equals(ticket.entity()) && mob.level()==level && owner(level,mob)==portal);
            if(result==Status.PENDING || result==Status.REFUSED && ticket.attempts()==PumpkinChain.MAX_ATTEMPTS)
                ExpeditionBridge.LOGGER.warn("Pumpkin phase held for {} on {}: {} {}",ticket.role(),portal.id(),ticket.entity(),result);
            return result;
        }
    }

    static Status classify(boolean added,Object candidate,Object actual,boolean inWorld,boolean removed,
                           boolean alive,boolean matches) {
        if(!matches || removed || candidate==null)return Status.PENDING;
        if(!added && actual==null && !inWorld && alive)return Status.REFUSED;
        return added && actual==candidate && inWorld && alive?Status.JOINED:Status.PENDING;
    }

    /** Only an actual first/second phase gets back one HP. Never intercept a head or a companion. */
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public void lethal(LivingDeathEvent event) {
        if(!(event.getEntity() instanceof Mob mob) || !(mob.level() instanceof ServerLevel level)
                || level.dimension()!=ModDimensions.DUNGEON || !marked(mob))return;
        var p=owner(level,mob);
        if(p==null || !p.defeatedBosses().isEmpty() || level.getEntity(mob.getUUID())!=mob)return;
        var chain=p.pumpkin().chain();
        if(chain.successor(mob.getUUID(),id(mob.getType()))!=null && !chain.retired(mob.getUUID(),id(mob.getType())))
            BossDefeatEvents.interceptDeath(event,true,mob::setHealth);
    }

    static void retireStale(ServerLevel level,PortalRecord p,Mob mob) {
        var chain=p.pumpkin().chain();
        if(chain!=null && chain.retired(mob.getUUID(),id(mob.getType())) && owner(level,mob)==p
                && level.getEntity(mob.getUUID())==mob)mob.discard();
    }

    @SubscribeEvent
    public void reload(EntityJoinLevelEvent event) {
        if(!event.loadedFromDisk() || !(event.getLevel() instanceof ServerLevel level)
                || level.dimension()!=ModDimensions.DUNGEON || !(event.getEntity() instanceof Mob mob)
                || !mob.getPersistentData().contains(MARK))return;
        var server=level.getServer();
        server.tell(new TickTask(server.getTickCount(),()->{
            if(!mob.isAlive() || level.getEntity(mob.getUUID())!=mob || !mob.isAddedToWorld())return;
            var p=owner(level,mob);
            if(p==null)return;
            var tag=mob.getPersistentData().getCompound(MARK);
            var role=Role.valueOf(tag.getString("Role"));
            UUID parent=tag.getUUID("Parent");
            if(p.pumpkin().chain().recover(role,parent,mob.getUUID(),id(mob.getType()))) {
                checkpoint(level,p);
                if(level.getEntity(parent) instanceof Mob stale)retireStale(level,p,stale);
            }
            retireStale(level,p,mob);
        }));
    }
}
