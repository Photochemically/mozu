package dev.expedition.bridge.portal;

import dev.expedition.bridge.ExpeditionBridge;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.PumpkinMinions.*;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.dimdev.dimdoors.world.ModDimensions;

/** Bind only native summons descending from a tracked bic_pumpkin_v encounter. */
public final class PumpkinFollowers {
    private static final String MARK="expedition_bridge:pumpkin_minion";

    static boolean marked(Entity e){return e.getPersistentData().contains(MARK);}

    static PortalRecord member(ServerLevel level,Mob mob) {
        var mark=mob.getPersistentData().getCompound(MARK);
        if(PumpkinPhases.marked(mob) || !mark.hasUUID("Root") || !mark.hasUUID("Parent"))return null;
        var portal=PumpkinPhases.checkedPortal(level,mob,mark);
        if(portal==null)return null;
        var trigger=portal.pumpkin();
        if(!trigger.claim().entity().equals(mark.getUUID("Root")) ||
                !trigger.claim().branch().name().equals(mark.getString("Branch")))return null;
        return trigger.chain().minions().matches(mob.getUUID(),mark.getUUID("Parent"),PumpkinPhases.id(mob.getType()))
                ?portal:null;
    }

    static boolean terminal(Entity.RemovalReason reason) {
        return reason==Entity.RemovalReason.KILLED || reason==Entity.RemovalReason.DISCARDED;
    }

    @SubscribeEvent
    public void leave(EntityLeaveLevelEvent event) {
        if(!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof Mob mob)
                || !terminal(mob.getRemovalReason()) || !mob.getPersistentData().contains(MARK))return;
        var portal=member(level,mob);
        if(portal!=null)finish(level,portal,mob);
    }

    private static void finish(ServerLevel level,PortalRecord portal,Mob mob) {
        var tag=mob.getPersistentData().getCompound(MARK);
        if(portal.pumpkin().chain().minions().finish(mob.getUUID(),tag.getUUID("Parent"),
                PumpkinPhases.id(mob.getType()),mob.getRemovalReason()==Entity.RemovalReason.KILLED))
            ExpeditionSavedData.get(level.getServer()).setDirty();
    }

    @SubscribeEvent(priority=net.minecraftforge.eventbus.api.EventPriority.HIGHEST)
    public void reload(EntityJoinLevelEvent event) {
        if(!event.loadedFromDisk() || !(event.getLevel() instanceof ServerLevel level)
                || level.dimension()!=ModDimensions.DUNGEON || !(event.getEntity() instanceof Mob mob)
                || !mob.getPersistentData().contains(MARK))return;
        var server=level.getServer();
        // Block an exact terminal replay before it can tick or emit another death callback.
        // Positive admission still waits for the entity manager and all other join handlers.
        if(server.isSameThread()){
            var bound=member(level,mob);
            if(bound!=null && bound.pumpkin().chain().minions().retired(mob.getUUID(),
                    mob.getPersistentData().getCompound(MARK).getUUID("Parent"),PumpkinPhases.id(mob.getType()))){
                event.setCanceled(true);
                return;
            }
        }
        server.tell(new TickTask(server.getTickCount(),()->{
            if(mob.isRemoved() || !mob.isAddedToWorld() || level.getEntity(mob.getUUID())!=mob)return;
            var portal=member(level,mob);
            if(portal==null)return;
            var mark=mob.getPersistentData().getCompound(MARK);
            var ledger=portal.pumpkin().chain().minions();
            var parent=mark.getUUID("Parent");
            var type=PumpkinPhases.id(mob.getType());
            if(ledger.retired(mob.getUUID(),parent,type)) {
                // Exact, already retired lineage only. Discard bypasses loot and the Bruiser death callback.
                mob.discard();
            } else if(mob.isAlive() && ledger.recover(mob.getUUID(),parent,type)) {
                PumpkinPhases.checkpoint(level,portal);
            }
        }));
    }

    public static Entity spawn(EntityType<?> type,ServerLevel level,BlockPos pos,MobSpawnType reason,Entity entity) {
        boolean follower=entity.getPersistentData().contains(MARK);
        if(!follower && !PumpkinPhases.managedSplit(entity))return type.spawn(level,pos,reason);
        if(reason!=MobSpawnType.MOB_SUMMONED || !(entity instanceof Mob parent) || parent.level()!=level)return null;
        var portal=follower?member(level,parent):PumpkinPhases.owner(level,parent);
        if(portal==null || !portal.defeatedBosses().isEmpty())return null;
        var current=level.getEntity(parent.getUUID());
        if(follower) {
            // In BiC 1.7.5 the Bruiser calls remove(KILLED) BEFORE its 36% death procedure.
            if(parent.getRemovalReason()!=Entity.RemovalReason.KILLED || current!=null && current!=parent)return null;
            finish(level,portal,parent); // idempotent when the leave event has already run
        } else if(!parent.isAlive() || current!=parent || !parent.isAddedToWorld())return null;
        var attempt=new Attempt(level,portal,type,pos,parent,follower);
        try {
            var result=portal.pumpkin().chain().minions().admit(parent.getUUID(),PumpkinPhases.id(parent.getType()),
                    Kind.find(PumpkinPhases.id(type)),follower,attempt);
            if(result==Result.UNCERTAIN)ExpeditionBridge.LOGGER.warn("Unconfirmed pumpkin summon on {}",portal.id());
            return result==Result.JOINED?attempt.added:null;
        } catch(RuntimeException ex) {
            ExpeditionBridge.LOGGER.error("Interrupted pumpkin summon on {}",portal.id(),ex);
            return null;
        } finally {ExpeditionSavedData.get(level.getServer()).setDirty();}
    }

    private static final class Attempt implements Admission {
        final ServerLevel level;
        final PortalRecord portal;
        final EntityType<?> type;
        final BlockPos pos;
        final Mob parent;
        final boolean death;
        Mob added;

        Attempt(ServerLevel level,PortalRecord portal,EntityType<?> type,BlockPos pos,Mob parent,boolean death) {
            this.level=level;this.portal=portal;this.type=type;this.pos=pos;this.parent=parent;this.death=death;
        }
        private boolean clear(BlockPos at,AABB box) {
            // Native double Dunce summons share a position. Check blocks, not other entities.
            return PumpkinPhases.inside(level,portal,box) && InstanceSpawnGuard.ownerAt(level,at)==portal
                    && !level.getBlockCollisions(null,box).iterator().hasNext() && !level.containsAnyLiquid(box);
        }
        public boolean allowed(){
            return PumpkinSite.affordable(portal,Kind.find(PumpkinPhases.id(type)))
                    && clear(pos,type.getDimensions().makeBoundingBox(pos.getX()+0.5,pos.getY(),pos.getZ()+0.5));
        }
        public boolean checkpoint(){return PumpkinPhases.checkpoint(level,portal);}
        public Result insert(Entry ticket) {
            if(level.getEntity(ticket.entity())!=null)return Result.UNCERTAIN;
            var candidate=type.create(level,null,null,pos,MobSpawnType.MOB_SUMMONED,false,false);
            if(!(candidate instanceof Mob mob))return Result.REFUSED;
            if(mob.isAddedToWorld() || mob.isRemoved() || mob.level()!=level)return Result.UNCERTAIN;
            if(!mob.isAlive() || mob.isPassenger() || mob.isVehicle() || mob.getType()!=type
                    || !clear(mob.blockPosition(),mob.getBoundingBox()))return Result.REFUSED;
            if(!parent.getUUID().equals(ticket.parent()) || !portal.defeatedBosses().isEmpty())return Result.REFUSED;
            if(death) {
                if(member(level,parent)!=portal || parent.getRemovalReason()!=Entity.RemovalReason.KILLED)
                    return Result.REFUSED;
            } else if(PumpkinPhases.owner(level,parent)!=portal || !parent.isAlive()
                    || level.getEntity(ticket.parent())!=parent
                    || portal.pumpkin().chain().retired(ticket.parent(),PumpkinPhases.id(parent.getType())))
                return Result.REFUSED;
            var trigger=portal.pumpkin();
            var tag=new CompoundTag();
            tag.putUUID("Portal",portal.id());
            tag.putInt("Pocket",trigger.pocket());
            tag.putUUID("Root",trigger.claim().entity());
            tag.putString("Branch",trigger.claim().branch().name());
            tag.putUUID("Parent",ticket.parent());
            mob.setUUID(ticket.entity());
            mob.getPersistentData().put(MARK,tag);
            boolean accepted=level.addFreshEntity(mob);
            var actual=level.getEntity(ticket.entity());
            boolean same=mob.getUUID().equals(ticket.entity()) && member(level,mob)==portal;
            // An admission listener may move the new object. Never touch a colliding UUID's other entity.
            if(accepted && actual==mob && mob.level()==level && !mob.isRemoved()
                    && (!same || !clear(mob.blockPosition(),mob.getBoundingBox()))) {
                mob.discard();
                return Result.UNCERTAIN;
            }
            var status=PumpkinPhases.classify(accepted,mob,actual,mob.isAddedToWorld(),
                    mob.isRemoved(),mob.isAlive(),same);
            if(status==PumpkinChain.Status.REFUSED)return Result.REFUSED;
            if(status!=PumpkinChain.Status.JOINED)return Result.UNCERTAIN;
            added=mob;
            return Result.JOINED;
        }
    }
}
