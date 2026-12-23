package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.portal.GoldPortalService;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.phys.AABB;
import java.util.*;

/** This mark can restrict a cage, never grant a biome exemption. Spirits need the independent tower ledger too. */
final class FleetCages {
    static final String KEY="expedition_bridge:fleet_cage_v4";
    private FleetCages(){}
    static void bind(ServerLevel level,PortalRecord portal,PerimeterLayout layout){
        Map<BlockPos,String> sites;
        if(layout instanceof ShipLayout ship)sites=ship.cages();
        else {
            var tower=(LookoutLayout)layout;
            sites=Map.of(tower.block(4,10,4),TowerCageSite.LOWER.entity,
                    tower.block(10,25,3),"minecraft:spider",tower.block(3,31,6),TowerCageSite.UPPER.entity);
        }
        for(var site:sites.entrySet()){
            var p=site.getKey();
            if(!level.hasChunkAt(p)||!(level.getBlockEntity(p) instanceof SpawnerBlockEntity cage))
                throw new IllegalStateException("Missing original cage at "+p);
            var data=cage.saveWithId().getCompound("SpawnData");
            if(!site.getValue().equals(data.getCompound("entity").getString("id"))||data.contains("custom_spawn_rules"))
                throw new IllegalStateException("Changed original cage at "+p);
            var n=new CompoundTag();
            n.putUUID("Portal",portal.id());
            n.putLong("Source",p.asLong());
            n.putString("Initial",site.getValue());
            if(layout instanceof LookoutLayout tower && p.equals(tower.block(3,31,6)))n.putBoolean("Upper",true);
            cage.getPersistentData().put(KEY,n);
            cage.setChanged();
        }
    }
    static CagePredicate resolve(ServerLevel level,SpawnerBlockEntity cage,EntityType<?> type,String key,BlockPos pos){
        var marker=cage.getPersistentData();
        var n=marker.getCompound(KEY);
        var source=cage.getBlockPos();
        if(!n.hasUUID("Portal")||n.getLong("Source")!=source.asLong())return null;
        var portal=ExpeditionSavedData.get(level.getServer()).get(n.getUUID("Portal"));
        if(portal==null||portal.selection()==null||portal.destination()==null)return null;
        var site=FleetSite.selected(portal.selection().content());
        var b=portal.destination().bounds();
        if(site==null||!inside(b,source))return null;
        boolean expected=key.equals(n.getString("Initial"))
                || site==FleetSite.LOOKOUT && n.getBoolean("Upper") && key.equals("minecraft:vex");
        int limit=expected && portal.phase()==PortalRecord.Phase.READY && inside(b,pos)
                && GoldPortalService.nativeIdentityMatches(level.getServer(),portal)?site.cap(portal.effectiveTier(),key):0;
        boolean adapted=false;
        if(limit>0 && key.equals(TowerCageSite.LOWER.entity)){
            var link=TowerCageLedger.get(level).match(source.asLong(),marker);
            adapted=link!=null && link.portal().equals(portal.id()) && link.site().matches(portal.selection())
                    && link.site().entity.equals(key) && link.site().original(cage.saveWithId(),false);
        }
        // An empty adaptation key ensures neither a copied tag nor a nested placement receives a permit.
        return new CagePredicate(level,adapted?key:"",pos.getX(),pos.getY(),pos.getZ(),()->{
            if(limit<=0)return true;
            var area=new AABB(b.minX(),b.minY(),b.minZ(),b.maxX()+1d,b.maxY()+1d,b.maxZ()+1d);
            return level.getEntitiesOfClass(Mob.class,area,m->m.isAlive() && m.getType()==type
                    && inside(b,m.blockPosition())).size()>=limit;
        },true);
    }
    private static boolean inside(BlockBounds box,BlockPos p){return box.contains(p.getX(),p.getY(),p.getZ());}
}
