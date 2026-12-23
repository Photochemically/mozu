package dev.expedition.bridge.portal;

import com.google.gson.*;
import dev.expedition.bridge.domain.*;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import org.dimdev.dimdoors.world.ModDimensions;
import net.minecraft.world.entity.Mob;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.eventbus.api.EventPriority;

/** Persist the actual guards, sleeping only their AI until approached. No new entities on chunk load. */
public final class FieldWatch {
    private static final String WAITING="expedition_field_waiting_v1";
    private static final String RECORD="expedition_bridge:field_watch";
    public static void stage(Mob mob,PortalRecord portal){
        if(mob.isNoAi() || !mob.addTag(WAITING))return;
        bind(mob,portal);
        mob.setNoAi(true);
    }
    private static void bind(Mob mob,PortalRecord portal){
        var n=new CompoundTag();
        n.putUUID("Unit",mob.getUUID());
        n.putUUID("Portal",portal.id());
        n.putInt("FloorY",mob.getBlockY());
        n.putString("Signal",GarrisonWake.WAIT.name());
        mob.getPersistentData().put(RECORD,n);
    }
    private static boolean matches(CompoundTag n,Mob mob,PortalRecord portal){
        return n.hasUUID("Unit") && mob.getUUID().equals(n.getUUID("Unit"))
                && n.hasUUID("Portal") && portal.id().equals(n.getUUID("Portal"));
    }
    private static PortalRecord owner(ServerLevel world,Mob mob){
        var portal=InstanceSpawnGuard.ownerAt(world,mob.blockPosition());
        if(portal==null || portal.phase()!=PortalRecord.Phase.READY || portal.selection()==null
                || !portal.selection().watchesGarrison())return null;
        // Old staged residents had a waiting tag only. Never issue a new identity to a copied record.
        if(!mob.getPersistentData().contains(RECORD))bind(mob,portal);
        return matches(mob.getPersistentData().getCompound(RECORD),mob,portal)?portal:null;
    }
    private static void awaken(Mob mob,GarrisonWake why){
        if(!mob.removeTag(WAITING))return;
        mob.getPersistentData().getCompound(RECORD).putString("Signal",why.name());
        mob.setNoAi(false);
    }
    static void describe(Mob mob,PortalRecord portal,JsonArray rows){
        var n=mob.getPersistentData().getCompound(RECORD);
        if(!matches(n,mob,portal))return;
        var row=new JsonObject();
        row.addProperty("unit",mob.getUUID().toString());
        row.addProperty("startY",n.getInt("FloorY"));
        row.addProperty("currentY",mob.getBlockY());
        row.addProperty("signal",n.getString("Signal"));
        row.addProperty("waiting",mob.getTags().contains(WAITING));
        row.addProperty("noAI",mob.isNoAi());
        rows.add(row);
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public void near(LivingEvent.LivingTickEvent event){
        if(!(event.getEntity() instanceof Mob mob) || !(mob.level() instanceof ServerLevel world)
                || !mob.getTags().contains(WAITING) || (mob.tickCount+mob.getId())%5!=0
                || world.dimension()!=ModDimensions.DUNGEON)return;
        PortalRecord portal=null;
        for(var p:world.players()){
            if(!p.isAlive() || p.isSpectator())continue;
            var signal=GarrisonWake.probe(p.distanceToSqr(mob),p.getY()-mob.getY());
            if(signal==GarrisonWake.WAIT)continue;
            if(portal==null && (portal=owner(world,mob))==null)return;
            boolean same=portal==InstanceSpawnGuard.ownerAt(world,p.blockPosition());
            if(!same)continue;
            boolean visible=signal==GarrisonWake.VISIBLE && world.hasChunksAt(mob.blockPosition(),p.blockPosition())
                    && mob.hasLineOfSight(p);
            if(signal.allows(same,visible)){
                awaken(mob,signal);
                return;
            }
        }
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public void hit(LivingHurtEvent event){
        if(event.getEntity() instanceof Mob mob && mob.level() instanceof ServerLevel world
                && world.dimension()==ModDimensions.DUNGEON && mob.getTags().contains(WAITING)
                && owner(world,mob)!=null)awaken(mob,GarrisonWake.HIT);
    }
}
