package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.portal.GoldPortalService;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import java.util.UUID;
import com.google.gson.JsonObject;
import com.google.gson.JsonArray;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.phys.AABB;
import org.dimdev.dimdoors.world.ModDimensions;

/** Only verified original positions issue bindings. No modification of SpawnData or the spawn pool. */
public final class TowerCages {
    private TowerCages(){}

    static void bind(ServerLevel level,PortalRecord portal,BicLayout layout) {
        if(level.dimension()!=ModDimensions.DUNGEON || portal.destination()==null)return;
        for(var site:TowerCageSite.values()) {
            if(!site.matches(portal.selection()))continue;
            boolean originalLayout=switch(site.pilot) {
                case HOUNDS -> layout instanceof HoundLayout;
                case LOOKOUT -> layout instanceof LookoutLayout;
                case DARK_TOWER -> layout instanceof DarkTowerLayout;
                case CARAVAN, PUMPKIN, FIREWELL -> false;
            };
            boolean required=site==TowerCageSite.HOUND&&HoundLayout.managed(portal.selection().content())
                    || FleetSite.selected(portal.selection().content())==FleetSite.LOOKOUT||DarkSite.selected(portal);
            var pos=layout.block(site.x,site.y,site.z);
            if(!originalLayout || !inside(portal.destination().bounds(),pos) || !level.hasChunkAt(pos)
                    || !(level.getBlockEntity(pos) instanceof SpawnerBlockEntity cage)
                    || !site.original(cage.saveWithId(),true)){
                if(required)throw new IllegalStateException("Cannot authenticate original spawner "+site);
                continue;
            }
            var ledger=TowerCageLedger.get(level);
            if(!ledger.valid()){
                if(required)throw new IllegalStateException("Cannot sign spawner "+site);
                continue;
            }
            UUID token=UUID.randomUUID();
            ledger.bind(pos.asLong(),new TowerCageLedger.Binding(portal.id(),token,site));
            cage.getPersistentData().putUUID(TowerCageLedger.TOKEN,token);
            cage.setChanged();
        }
    }

    public static void removed(ServerLevel level,BlockPos source) {
        if(level.dimension()==ModDimensions.DUNGEON && level.getServer().isSameThread())
            TowerCageLedger.get(level).revoke(source.asLong());
    }

    private static boolean inside(BlockBounds b,BlockPos p) {
        return b.contains(p.getX(),p.getY(),p.getZ());
    }

    public static CagePredicate resolve(Object logic,EntityType<?> type,ServerLevelAccessor world,MobSpawnType reason,BlockPos pos) {
        if(reason!=MobSpawnType.SPAWNER || !(world instanceof ServerLevel level)
                || level.dimension()!=ModDimensions.DUNGEON || !level.getServer().isSameThread()
                || level.getDifficulty()==net.minecraft.world.Difficulty.PEACEFUL
                || !(logic instanceof BaseSpawner spawner)
                || !(spawner.getSpawnerBlockEntity() instanceof SpawnerBlockEntity cage)
                || cage.isRemoved() || cage.getLevel()!=level || cage.getSpawner()!=spawner)return null;
        var key=BuiltInRegistries.ENTITY_TYPE.getKey(type);
        if(key==null)return null;
        var source=cage.getBlockPos();
        if(!level.hasChunkAt(source) || !level.hasChunkAt(pos) || level.getBlockEntity(source)!=cage
                || !cage.getBlockState().is(Blocks.SPAWNER))return null;
        var marker=cage.getPersistentData();
        if(marker.contains(FleetCages.KEY))return FleetCages.resolve(level,cage,type,key.toString(),pos);
        if(!"born_in_chaos_v1".equals(key.getNamespace()))return null;
        if(!marker.hasUUID(TowerCageLedger.TOKEN))return null;
        var binding=TowerCageLedger.get(level).match(source.asLong(),marker);
        if(binding==null)return null;
        var site=binding.site();
        if(!site.entity.equals(key.toString()))return null;
        var portal=ExpeditionSavedData.get(level.getServer()).get(binding.portal());
        if(portal==null || portal.phase()!=PortalRecord.Phase.READY || !site.matches(portal.selection())
                || !GoldPortalService.nativeIdentityMatches(level.getServer(),portal))return null;
        if(FleetSite.selected(portal.selection().content())==FleetSite.LOOKOUT||DarkSite.selected(portal))return null;
        var bounds=portal.destination().bounds();
        if(!inside(bounds,source) || !inside(bounds,pos) || !site.original(cage.saveWithId(),false))return null;
        if(site==TowerCageSite.HOUND && HoundLayout.managed(portal.selection().content())){
            int cap=HoundLayout.cageLimit(portal.effectiveTier());
            return new CagePredicate(level,site.entity,pos.getX(),pos.getY(),pos.getZ(),
                    ()->cap==0||full(level,bounds,type,cap,true),true);
        }
        return new CagePredicate(level,site.entity,pos.getX(),pos.getY(),pos.getZ(),()->full(level,bounds,type,6,false));
    }

    /** Explicit scoped snapshots only. Unloaded chunks are not evidence of a broken seal or a death. */
    public static void describeMound(ServerLevel level,PortalRecord portal,JsonObject population){
        var choice=portal.selection();
        if(choice==null || !HoundLayout.managed(choice.content()))return;
        var report=new JsonObject();
        population.add("houndMound",report);
        int tier=choice.tier();
        report.addProperty("originalResidents",HoundLayout.residents(choice.content(),tier));
        report.addProperty("cageLimit",HoundLayout.cageLimit(tier));
        var ledger=TowerCageLedger.get(level);
        var positions=ledger.positions(portal.id(),TowerCageSite.HOUND);
        var b=portal.destination().bounds();
        String state=ledger.valid()?"unbound":"invalid_ledger";
        if(positions.size()>1)state="ambiguous";
        else if(positions.size()==1){
            var p=BlockPos.of(positions.get(0));
            if(!inside(b,p))state="outside";
            else if(!level.hasChunkAt(p))state="unloaded";
            else if(level.getBlockEntity(p) instanceof SpawnerBlockEntity cage
                    && ledger.match(p.asLong(),cage.getPersistentData())!=null
                    && TowerCageSite.HOUND.original(cage.saveWithId(),false))state="verified";
            else state="changed";
        }
        report.addProperty("cage",state);
        var box=new AABB(b.minX(),b.minY(),b.minZ(),b.maxX()+1d,b.maxY()+1d,b.maxZ()+1d);
        var residents=new JsonArray();
        int ordinary=0;
        for(var mob:level.getEntitiesOfClass(Mob.class,box,m->m.isAlive()&&inside(b,m.blockPosition()))){
            var type=String.valueOf(BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()));
            if(TowerCageSite.HOUND.entity.equals(type))ordinary++;
            if(HoundLayout.RESIDENT.equals(type)){
                var row=new JsonObject();
                row.addProperty("unit",mob.getUUID().toString());
                row.addProperty("persistent",mob.isPersistenceRequired());
                residents.add(row);
            }
        }
        report.add("loadedResidents",residents);
        report.addProperty("loadedOrdinary",ordinary);
    }

    /** Supplement the native nearby check only for this adaptation. No forced chunks or permanent quota. */
    private static boolean full(ServerLevel level,BlockBounds b,EntityType<?> type,int cap,boolean residents) {
        var box=new AABB(b.minX(),b.minY(),b.minZ(),b.maxX()+1d,b.maxY()+1d,b.maxZ()+1d);
        return level.getEntitiesOfClass(Mob.class,box,m->m.isAlive() && inside(b,m.blockPosition())
                && (m.getType()==type || residents && HoundLayout.RESIDENT.equals(
                        String.valueOf(BuiltInRegistries.ENTITY_TYPE.getKey(m.getType()))))).size()>=cap;
    }
}
