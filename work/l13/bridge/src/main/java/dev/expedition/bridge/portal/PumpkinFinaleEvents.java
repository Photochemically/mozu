package dev.expedition.bridge.portal;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.PumpkinChain.Role;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.dimdev.dimdoors.world.ModDimensions;

/** Narrow hooks for the two terminal heads. No scans, chunk tickets, synthetic kills or loot calls. */
public final class PumpkinFinaleEvents {
    private static PortalRecord owner(ServerLevel level,Mob mob) {
        if(PumpkinFollowers.marked(mob))return null;
        return PumpkinPhases.owner(level,mob);
    }

    private static String type(Mob mob){return PumpkinPhases.id(mob.getType());}

    /** Protect against an old entity chunk replaying native loot before the next tick. */
    public static boolean beforeDeath(Mob mob,boolean alreadyDead) {
        if(!(mob.level() instanceof ServerLevel level) || !PumpkinPhases.managedSplit(mob))return true;
        if(alreadyDead || mob.isRemoved() || level.getEntity(mob.getUUID())!=mob)return false;
        var p=owner(level,mob);
        if(PumpkinFinale.canDie(p,mob.getUUID(),type(mob)))return true;
        // A reserved, unconfirmed head must not award loot while admission is unresolved.
        if(p!=null && p.pumpkin().chain().acceptedDeath()==null && mob.isDeadOrDying())mob.setHealth(1);
        return false;
    }

    // Forge posts this inside super.die, before afterDeath. Do not roll a table or grant a replacement.
    @SubscribeEvent(priority=EventPriority.LOWEST,receiveCanceled=true)
    public void drops(net.minecraftforge.event.entity.living.LivingDropsEvent event) {
        if(!(event.getEntity() instanceof Mob mob)||!(mob.level() instanceof ServerLevel level)
                ||level.dimension()!=ModDimensions.DUNGEON)return;
        var id=type(mob);
        if(!Role.HEAD.type(PumpkinTrigger.Branch.SIR).equals(id)
                &&!Role.HEAD.type(PumpkinTrigger.Branch.LORD).equals(id))return;
        if(!PumpkinPhases.managedSplit(mob))return;
        var p=owner(level,mob);
        if(!PumpkinFinale.canDie(p,mob.getUUID(),id)||!mob.isDeadOrDying()||level.getEntity(mob.getUUID())!=mob
                ||p.pumpkin().chain().reward()!=null){
            event.setCanceled(true);
            return;
        }
        var items=new java.util.TreeMap<String,Integer>();
        for(var entity:event.getDrops()){
            var stack=entity.getItem();
            if(stack.isEmpty())continue;
            var key=net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(stack.getItem());
            if(key==null||key.toString().length()>512||items.size()>=512&&!items.containsKey(key.toString())
                    ||Integer.MAX_VALUE-items.getOrDefault(key.toString(),0)<stack.getCount()){
                event.setCanceled(true);
                return;
            }
            items.merge(key.toString(),stack.getCount(),Integer::sum);
        }
        if(!p.pumpkin().chain().recordDrops(new PumpkinChain.Reward(mob.getUUID(),id,event.isCanceled(),items),
                ()->PumpkinPhases.checkpoint(level,p)))event.setCanceled(true);
    }

    /** Monster.die returns early when Forge vetoes a death. BiC otherwise still invokes its advancement. */
    public static boolean afterDeath(Mob mob,boolean accepted) {
        if(!(mob.level() instanceof ServerLevel level) || !PumpkinPhases.managedSplit(mob))return true;
        var p=owner(level,mob);
        if(p==null || mob.isRemoved() || level.getEntity(mob.getUUID())!=mob)return false;
        if(!accepted) {
            // Some cancellers restore health themselves. Do not override their chosen value.
            if(mob.isDeadOrDying())mob.setHealth(1);
            return false;
        }
        if(!PumpkinFinale.accept(p,mob.getUUID(),type(mob),true,mob.isDeadOrDying()))return false;
        PumpkinPhases.checkpoint(level,p);
        return true;
    }

    @SubscribeEvent
    public void removed(EntityLeaveLevelEvent event) {
        if(!(event.getLevel() instanceof ServerLevel level) || level.dimension()!=ModDimensions.DUNGEON
                || !(event.getEntity() instanceof Mob mob) || mob.getRemovalReason()!=Entity.RemovalReason.KILLED
                || !PumpkinPhases.marked(mob))return;
        var p=owner(level,mob);
        if(!PumpkinFinale.finish(p,mob.getUUID(),type(mob),true,mob.isDeadOrDying(),mob.deathTime))return;
        PumpkinPhases.checkpoint(level,p);
        // Deliberately leave normal followers, players and other encounters alone.
        retire(level,p,Role.MOUNT);
        retire(level,p,Role.BODY);
    }

    private static void retire(ServerLevel level,PortalRecord p,Role role) {
        var entry=p.pumpkin().chain().get(role);
        if(entry!=null && level.getEntity(entry.entity()) instanceof Mob companion
                && companion.isAlive() && owner(level,companion)==p
                && PumpkinFinale.onReturn(p,companion.getUUID(),type(companion))==PumpkinFinale.Return.RETIRE)
            companion.discard();
    }

    /** The saved receipt beats an older entity chunk. Resume tickDeath without re-entering die(). */
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public void reload(EntityJoinLevelEvent event) {
        if(!event.loadedFromDisk() || !(event.getLevel() instanceof ServerLevel level)
                || level.dimension()!=ModDimensions.DUNGEON || !(event.getEntity() instanceof Mob mob)
                || !PumpkinPhases.marked(mob))return;
        switch(PumpkinFinale.onReturn(owner(level,mob),mob.getUUID(),type(mob))) {
            case RETIRE -> event.setCanceled(true);
            case RESUME_DEATH -> {
                mob.setHealth(0);
                mob.deathTime=Math.max(0,Math.min(19,mob.deathTime));
            }
            case KEEP -> {}
        }
    }
}
