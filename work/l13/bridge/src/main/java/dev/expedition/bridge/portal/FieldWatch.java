package dev.expedition.bridge.portal;

import com.google.gson.*;
import java.util.*;
import net.minecraftforge.event.TickEvent;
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
    static boolean sleeping(Mob mob){return mob.isNoAi()&&mob.getTags().contains(WAITING);}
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
    static boolean active(Mob mob,PortalRecord portal){
        return !mob.getTags().contains(WAITING)&&mob.getPersistentData().contains(RECORD)
                &&matches(mob.getPersistentData().getCompound(RECORD),mob,portal);
    }
    static PortalRecord owner(ServerLevel world,Mob mob){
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
        row.addProperty("entityId",mob.getId());
        row.addProperty("x",mob.getX());
        row.addProperty("y",mob.getY());
        row.addProperty("z",mob.getZ());
        row.addProperty("onGround",mob.onGround());
        if(mob.level() instanceof ServerLevel level){
            if(mob.getTarget() instanceof net.minecraft.server.level.ServerPlayer player){
                row.addProperty("targetId",player.getId());
                row.addProperty("targetHere",player.level()==level&&InstanceSpawnGuard.ownerAt(level,player.blockPosition())==portal);
                row.addProperty("targetY",player.getY());
                row.addProperty("targetGround",player.onGround());
            }
            var pursuit=paths.get(level);
            if(pursuit!=null)pursuit.describeUnit(mob,row);
        }
        row.addProperty("signal",n.getString("Signal"));
        row.addProperty("waiting",mob.getTags().contains(WAITING));
        row.addProperty("noAI",mob.isNoAi());
        rows.add(row);
    }
    // One queue per active dungeon level. Values never hold a Level, Mob or Player.
    private static final Map<ServerLevel,GarrisonSight> queues=Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<ServerLevel,GarrisonPursuit> paths=Collections.synchronizedMap(new WeakHashMap<>());
    private static GarrisonSight.Eyes eyes(Mob m,net.minecraft.world.entity.player.Player p){
        return new GarrisonSight.Eyes(m.getX(),m.getEyeY(),m.getZ(),p.getX(),p.getEyeY(),p.getZ());
    }
    static void describeChecks(ServerLevel world,PortalRecord portal,JsonObject out){
        var pursuit=paths.get(world);
        if(pursuit!=null)pursuit.describe(portal.id(),out);
        var q=queues.get(world);
        var stats=q==null?null:q.stats(portal.id());
        if(stats!=null)out.add("fieldSight",new Gson().toJsonTree(stats));
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public void near(LivingEvent.LivingTickEvent event){
        if(!(event.getEntity() instanceof Mob mob) || !(mob.level() instanceof ServerLevel world)
                || (mob.tickCount+mob.getId())%5!=0 || !mob.isAlive()
                || world.dimension()!=ModDimensions.DUNGEON)return;
        if(!mob.getTags().contains(WAITING)){
            if((mob.tickCount+mob.getId())%10==0&&mob.getType()==net.minecraft.world.entity.EntityType.ZOMBIE
                    &&mob.getPersistentData().contains(RECORD)){
                var mark=mob.getPersistentData().getCompound(RECORD);
                if(mark.hasUUID("Unit")&&mob.getUUID().equals(mark.getUUID("Unit"))&&mark.hasUUID("Portal")
                        &&!GarrisonWake.WAIT.name().equals(mark.getString("Signal")))
                    paths.computeIfAbsent(world,k->new GarrisonPursuit()).observe(world,mob,mark.getUUID("Portal"));
            }
            return;
        }
        PortalRecord portal=null;
        for(var p:world.players()){
            if(!p.isAlive() || p.isSpectator())continue;
            var signal=GarrisonWake.probe(p.distanceToSqr(mob),p.getY()-mob.getY());
            if(signal==GarrisonWake.WAIT)continue;
            if(portal==null && (portal=owner(world,mob))==null)return;
            if(portal!=InstanceSpawnGuard.ownerAt(world,p.blockPosition()))continue;
            if(signal==GarrisonWake.NEAR){
                awaken(mob,signal);
                return;
            }
            queues.computeIfAbsent(world,k->new GarrisonSight()).request(portal.id(),
                    new GarrisonSight.Pair(mob.getUUID(),p.getUUID()),eyes(mob,p),world.getGameTime());
        }
    }
    private static final GarrisonSight.Evaluation INVALID=new GarrisonSight.Evaluation(GarrisonSight.Result.INVALID,null);
    private static final GarrisonSight.Evaluation UNLOADED=new GarrisonSight.Evaluation(GarrisonSight.Result.UNLOADED,null);
    private static final GarrisonSight.Evaluation VISIBLE=new GarrisonSight.Evaluation(GarrisonSight.Result.VISIBLE,null);

    private static GarrisonSight.Evaluation inspect(ServerLevel world,UUID portalId,GarrisonSight.Pair pair){
        if(!(world.getEntity(pair.unit()) instanceof Mob mob)||!mob.isAlive()||mob.isRemoved()
                ||!mob.getTags().contains(WAITING))return INVALID;
        var p=world.getPlayerByUUID(pair.player());
        if(p==null||!p.isAlive()||p.isRemoved()||p.isSpectator()||p.level()!=world
                ||GarrisonWake.probe(p.distanceToSqr(mob),p.getY()-mob.getY())!=GarrisonWake.VISIBLE)return INVALID;
        var a=mob.blockPosition();
        var b=p.blockPosition();
        if(!world.hasChunksAt(Math.min(a.getX(),b.getX()),Math.min(a.getY(),b.getY()),Math.min(a.getZ(),b.getZ()),
                Math.max(a.getX(),b.getX()),Math.max(a.getY(),b.getY()),Math.max(a.getZ(),b.getZ())))return UNLOADED;
        var portal=owner(world,mob);
        if(portal==null||!portalId.equals(portal.id())||portal!=InstanceSpawnGuard.ownerAt(world,p.blockPosition()))return INVALID;
        if(!mob.hasLineOfSight(p))return new GarrisonSight.Evaluation(GarrisonSight.Result.BLOCKED,eyes(mob,p));
        awaken(mob,GarrisonWake.VISIBLE);
        return VISIBLE;
    }
    @SubscribeEvent
    public void end(TickEvent.LevelTickEvent event){
        if(event.phase!=TickEvent.Phase.END || !(event.level instanceof ServerLevel world)
                ||world.dimension()!=ModDimensions.DUNGEON)return;
        var q=queues.get(world);
        if(q!=null)q.drain(world.getGameTime(),(id,pair)->inspect(world,id,pair));
        var pursuit=paths.get(world);
        if(pursuit!=null)pursuit.end(world);
    }
    @SubscribeEvent(priority=EventPriority.HIGHEST)
    public void hit(LivingHurtEvent event){
        if(event.getEntity() instanceof Mob mob && mob.level() instanceof ServerLevel world
                && world.dimension()==ModDimensions.DUNGEON && mob.getTags().contains(WAITING)
                && owner(world,mob)!=null)awaken(mob,GarrisonWake.HIT);
    }
}
