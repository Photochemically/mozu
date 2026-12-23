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
        else if(layout instanceof DarkTowerLayout t)sites=Map.of(
                t.block(14,2,12),TowerCageSite.BABY.entity,t.block(13,7,6),"minecraft:zombie",
                t.block(6,9,8),TowerCageSite.DECREPIT.entity,t.block(13,12,6),"minecraft:spider",
                t.block(9,13,14),"minecraft:cave_spider",t.block(12,17,6),"minecraft:stray",
                t.block(6,20,10),"minecraft:vex",t.block(10,35,11),"minecraft:spider");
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
        boolean dark=DarkSite.selected(portal);
        boolean mining=MiningSite.selected(portal.selection().content());
        boolean keep=KayraSite.selected(portal.selection().content())&&KayraSite.target(portal.structureId());
        var ship=SkySite.find(portal.structureId());
        boolean aviary=AviarySite.selected(portal.selection().content());
        boolean foundry=FoundrySite.selected(portal.selection().content());
        if((site==null&&!keep&&ship==null&&!dark&&!foundry&&!mining&&!aviary)||!inside(b,source))return null;
        boolean expected=key.equals(n.getString("Initial"))
                || site==FleetSite.LOOKOUT && n.getBoolean("Upper") && key.equals("minecraft:vex");
        int limit=expected && portal.phase()==PortalRecord.Phase.READY && inside(b,pos)
                && GoldPortalService.nativeIdentityMatches(level.getServer(),portal)
                ?(keep?KayraSite.cageLimit(portal.effectiveTier(),key):ship!=null?ship.cap(portal.effectiveTier(),key):aviary?AviarySite.cap(portal.effectiveTier(),key):mining?MiningSite.cap(portal.effectiveTier(),key):foundry?FoundrySite.cap(portal.effectiveTier(),key):dark?DarkSite.cap(portal.effectiveTier(),key):site.cap(portal.effectiveTier(),key)):0;
        boolean adapted=false;
        if(limit>0 && (key.equals(TowerCageSite.LOWER.entity)||dark&&key.startsWith("born_in_chaos_v1:"))){
            var link=TowerCageLedger.get(level).match(source.asLong(),marker);
            adapted=link!=null && link.portal().equals(portal.id()) && link.site().matches(portal.selection())
                    && link.site().entity.equals(key) && link.site().original(cage.saveWithId(),false);
        }
        // An empty adaptation key ensures neither a copied tag nor a nested placement receives a permit.
        return new CagePredicate(level,adapted?key:"",pos.getX(),pos.getY(),pos.getZ(),()->{
            if(limit<=0)return true;
            var area=new AABB(b.minX(),b.minY(),b.minZ(),b.maxX()+1d,b.maxY()+1d,b.maxZ()+1d);
            if(keep){
                if(!n.contains("KeepPassenger",8))return true;
                var rider=n.getString("KeepPassenger");
                if(!rider.isEmpty()&&!rider.equals("minecraft:potion")){
                    if(!rider.equals("minecraft:creeper")||!key.equals("minecraft:slime"))return true;
                    if(level.getEntitiesOfClass(Mob.class,area,m->m.isAlive()&&m.getType()==EntityType.CREEPER
                            &&inside(b,m.blockPosition())).size()>=KayraSite.cageLimit(portal.effectiveTier(),rider))return true;
                }
            }
            if(ship!=null){
                if(!ship.selected(portal.selection().content())||!n.contains("SkyRider",8))return true;
                var rider=n.getString("SkyRider");
                if(!rider.isEmpty()&&!rider.equals("minecraft:potion")){
                    int seats=ship.cap(portal.effectiveTier(),rider);
                    if(seats==0||level.getEntitiesOfClass(Mob.class,area,m->m.isAlive()&&inside(b,m.blockPosition())
                            &&(rider.equals("minecraft:slime")?m.getType()==EntityType.SLIME:
                            m.getType()==EntityType.WITHER_SKELETON)).size()>=seats)return true;
                }
            }
            if(aviary&&n.getBoolean("Guardian")){
                int riders=AviarySite.cap(portal.effectiveTier(),"minecraft:guardian");
                if(riders==0||level.getEntitiesOfClass(Mob.class,area,m->m.isAlive()&&m.getType()==EntityType.GUARDIAN
                        &&inside(b,m.blockPosition())).size()>=riders)return true;
            }
            return level.getEntitiesOfClass(Mob.class,area,m->m.isAlive() && m.getType()==type
                    && inside(b,m.blockPosition())).size()>=limit;
        },true);
    }
    private static boolean inside(BlockBounds box,BlockPos p){return box.contains(p.getX(),p.getY(),p.getZ());}
}
