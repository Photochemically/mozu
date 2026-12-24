package dev.expedition.bridge.portal;

import com.google.gson.*;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import org.dimdev.dimdoors.world.ModDimensions;

/** Bounded evidence by registered UUID only. No chunk loads, nearest-mob matching or replacement spawns. */
public final class PumpkinRecovery {
    private PumpkinRecovery(){}
    private enum Evidence { NOT_OBSERVED, OTHER_DIMENSION, MISMATCH, NOT_LIVE, LIVE, RETIRED_PRESENT }
    private static Evidence lookup(ServerLevel level,PortalRecord p,UUID id){
        var found=level.getEntity(id);
        for(var other:level.getServer().getAllLevels())
            if(other!=level && other.getEntity(id)!=null)return Evidence.OTHER_DIMENSION;
        if(found==null)return Evidence.NOT_OBSERVED;
        if(!(found instanceof Mob mob) || mob.level()!=level || !id.equals(mob.getUUID())
                || InstanceSpawnGuard.ownerAt(level,mob.blockPosition())!=p)return Evidence.MISMATCH;
        if(!mob.isAlive() || mob.isRemoved() || !mob.isAddedToWorld())return Evidence.NOT_LIVE;
        var trigger=p.pumpkin();
        var chain=trigger.chain();
        var type=PumpkinPhases.id(mob.getType());
        boolean match,retired=false;
        if(id.equals(trigger.claim().entity())){
            match=PumpkinSummons.present(p,mob,found);
            retired=chain!=null && chain.retired(id,type);
        }else if(chain!=null && chain.minions().get(id)!=null){
            var ledger=chain.minions();
            match=PumpkinFollowers.member(level,mob)==p;
            retired=ledger.retired(id,ledger.get(id).parent(),type);
        }else{
            match=chain!=null && PumpkinPhases.owner(level,mob)==p;
            retired=chain!=null && (chain.retired(id,type)
                    || PumpkinFinale.onReturn(p,id,type)==PumpkinFinale.Return.RETIRE);
        }
        if(!match)return Evidence.MISMATCH;
        return retired?Evidence.RETIRED_PRESENT:Evidence.LIVE;
    }
    private static void sample(JsonArray rows,ServerLevel level,PortalRecord p,UUID id,String role){
        var row=new JsonObject();
        row.addProperty("role",role);
        row.addProperty("entityUuid",id.toString());
        row.addProperty("evidence",lookup(level,p,id).name());
        rows.add(row);
    }
    static void inspect(JsonObject out,ServerLevel level,PortalRecord p){
        var trigger=p.pumpkin();
        if(trigger.claim()==null || p.phase()!=PortalRecord.Phase.READY)return;
        var rows=new JsonArray();
        sample(rows,level,p,trigger.claim().entity(),"ROOT");
        if(trigger.chain()!=null){
            for(var e:trigger.chain().entries())sample(rows,level,p,e.entity(),e.role().name());
            for(var e:trigger.chain().minions().entries())sample(rows,level,p,e.entity(),"FOLLOWER");
        }
        out.add("trackedV1",rows);
    }

    private static boolean restoreCore(ServerLevel level,PortalRecord p){
        var site=p.pumpkin().site();
        var pos=new BlockPos(site.x(),site.y(),site.z());
        if(!level.hasChunksAt(pos.offset(-1,-1,-1),pos.offset(1,2,1))
                || !level.getWorldBorder().isWithinBounds(pos) || InstanceSpawnGuard.ownerAt(level,pos)!=p
                || !level.getBlockState(pos.below()).is(Blocks.GRASS_BLOCK)
                || !level.isEmptyBlock(pos.above()) || !level.isEmptyBlock(pos.above(2))
                || !level.getEntities((net.minecraft.world.entity.Entity)null,new AABB(pos),e->!e.isSpectator()).isEmpty()
                || lookup(level,p,p.pumpkin().claim().entity())!=Evidence.NOT_OBSERVED)return false;
        for(int y=-1;y<=2;y++)if(!ManagedDoorProtection.recordedAt(level,pos.above(y)))return false;
        var core=BuiltInRegistries.BLOCK.getOptional(ResourceLocation.parse(PumpkinTrigger.BLOCK)).orElseThrow();
        var before=level.getBlockState(pos);
        if(before.is(core))return true;
        if(!before.isAir() || !before.getFluidState().isEmpty())return false;
        var after=core.defaultBlockState();
        return ExactBlockWrite.run(level,pos,before,after,()->level.setBlock(pos,after,3))
                && level.getBlockState(pos).is(core) && InstanceSpawnGuard.ownerAt(level,pos)==p;
    }

    public static int run(MinecraftServer server,UUID portal,UUID ticket,boolean restore){
        if(!server.isSameThread())throw new IllegalStateException("祭坛核对必须在服务端主线程执行");
        var level=server.getLevel(ModDimensions.DUNGEON);
        var p=ExpeditionSavedData.get(server).get(portal);
        if(level==null || !PumpkinSite.active(p) || p.phase()!=PortalRecord.Phase.READY
                || p.pumpkin()==null || p.pumpkin().busy() || p.pumpkin().claim()==null
                || !ticket.equals(p.pumpkin().claim().entity()) || !GoldPortalService.nativeIdentityMatches(server,p))
            throw new IllegalArgumentException("需要就绪的五级祭坛及同一份首领预留编号");
        var trigger=p.pumpkin();
        if(restore){
            boolean ok=trigger.recoverPrepared(ticket,new PumpkinTrigger.Recovery(){
                public boolean verifyOrRestore(){return restoreCore(level,p);}
                public boolean checkpoint(){return PumpkinPhases.checkpoint(level,p);}
            });
            if(!ok)throw new IllegalStateException("恢复被拒绝。仅可在 PREPARED 阶段、现场已加载且安全时复原。请复查快照。");
            return 1;
        }
        if(trigger.beforeAdmission())throw new IllegalArgumentException("尚未调用召唤，请核对原祭坛后决定是否复原");
        int changed=0;
        if(trigger.state()==PumpkinTrigger.State.CLAIMED && lookup(level,p,ticket)==Evidence.LIVE
                && trigger.confirm(ticket,trigger.claim().branch().root))changed++;
        var chain=trigger.chain();
        if(chain!=null){
            for(var e:chain.entries()){
                if(e.status()!=PumpkinChain.Status.PENDING || lookup(level,p,e.entity())!=Evidence.LIVE)continue;
                if(chain.recover(e.role(),e.parent(),e.entity(),chain.type(e.role())))changed++;
            }
            for(var e:chain.minions().entries()){
                if(e.state()!=PumpkinMinions.State.PENDING || lookup(level,p,e.entity())!=Evidence.LIVE)continue;
                if(chain.minions().recover(e.entity(),e.parent(),e.kind().type))changed++;
            }
        }
        if(changed>0){
            if(!PumpkinPhases.checkpoint(level,p))throw new IllegalStateException("在场登记已补记，写盘失败。请保留现场并正常保存。");
            // A recovered successor can now retire its exact stale parent, never a nearby mob.
            for(var e:chain.entries())if(level.getEntity(e.parent()) instanceof Mob stale)
                PumpkinPhases.retireStale(level,p,stale);
        }
        return changed;
    }
}
