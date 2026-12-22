package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.portal.GoldPortalService;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.phys.AABB;
import org.dimdev.dimdoors.world.ModDimensions;

/** The pinned BiC fixtures are the sole issuers. No modification of SpawnData or the spawn pool. */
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
            if(!originalLayout)continue;
            var pos=layout.block(site.x,site.y,site.z);
            if(!inside(portal.destination().bounds(),pos) || !level.hasChunkAt(pos)
                    || !(level.getBlockEntity(pos) instanceof SpawnerBlockEntity cage)
                    || !site.original(cage.saveWithId(),true))continue;
            var ledger=TowerCageLedger.get(level);
            if(!ledger.valid())continue;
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
        if(key==null || !"born_in_chaos_v1".equals(key.getNamespace()))return null;
        var source=cage.getBlockPos();
        if(!level.hasChunkAt(source) || !level.hasChunkAt(pos) || level.getBlockEntity(source)!=cage
                || !cage.getBlockState().is(Blocks.SPAWNER))return null;
        var marker=cage.getPersistentData();
        if(!marker.hasUUID(TowerCageLedger.TOKEN))return null;
        var binding=TowerCageLedger.get(level).match(source.asLong(),marker);
        if(binding==null)return null;
        var site=binding.site();
        if(!site.entity.equals(key.toString()))return null;
        var portal=ExpeditionSavedData.get(level.getServer()).get(binding.portal());
        if(portal==null || portal.phase()!=PortalRecord.Phase.READY || !site.matches(portal.selection())
                || !GoldPortalService.nativeIdentityMatches(level.getServer(),portal))return null;
        var bounds=portal.destination().bounds();
        if(!inside(bounds,source) || !inside(bounds,pos) || !site.original(cage.saveWithId(),false))return null;
        return new CagePredicate(level,site.entity,pos.getX(),pos.getY(),pos.getZ(),()->full(level,bounds,type));
    }

    /** Supplement the native nearby check only for this adaptation. No forced chunks or permanent quota. */
    private static boolean full(ServerLevel level,BlockBounds b,EntityType<?> type) {
        var box=new AABB(b.minX(),b.minY(),b.minZ(),b.maxX()+1d,b.maxY()+1d,b.maxZ()+1d);
        return level.getEntitiesOfClass(Mob.class,box,m->m.getType()==type && m.isAlive() && inside(b,m.blockPosition())).size()>=6;
    }
}
