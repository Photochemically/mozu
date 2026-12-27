package dev.expedition.bridge.portal;

import dev.expedition.bridge.domain.*;
import java.util.*;
import com.google.gson.JsonObject;
import com.google.gson.JsonArray;
import net.minecraft.server.MinecraftServer;
import dev.expedition.bridge.content.DungeonCatalogLoader;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.phys.AABB;
import org.dimdev.dimdoors.world.ModDimensions;

/** Server-thread only. No chunk tickets or entity references. Reset on tick/stop. */
public final class PocketCensus {
    private PocketCensus(){}
    private static final Map<UUID,Entry> cache=new HashMap<>();
    private record Entry(BlockBounds bounds,PocketPopulation population) {
        void add(Mob mob) {
            var pos=mob.blockPosition();
            if(mob.isAlive() && mob instanceof Enemy && bounds.contains(pos.getX(),pos.getY(),pos.getZ()))
                population.add(mob.getUUID(),BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()),
                        TowerSummons.summoned(mob));
        }
    }

    static void reset(){cache.clear();}
    static void removed(UUID uuid) {
        for(var entry:cache.values())entry.population().remove(uuid);
    }

    static PocketPopulation get(ServerLevel level,PortalRecord portal) {
        return cache.computeIfAbsent(portal.id(),id->{
            var bounds=portal.destination().bounds();
            var box=new AABB(bounds.minX(),bounds.minY(),bounds.minZ(),bounds.maxX()+1.0,bounds.maxY()+1.0,bounds.maxZ()+1.0);
            var entry=new Entry(bounds,new PocketPopulation(BossEncounter.callerTower(portal)));
            level.getEntitiesOfClass(Mob.class,box,m->m instanceof Enemy && m.isAlive()).forEach(entry::add);
            return entry;
        }).population();
    }

    /** Only for explicit single-instance snapshots. Never request chunks for unloaded occupants. */
    public static JsonObject snapshot(MinecraftServer server,PortalRecord portal) {
        var result=new JsonObject();
        result.addProperty("loadedOnly",true);
        var level=server.getLevel(ModDimensions.DUNGEON);
        if(level==null || portal.kind()==PortalKind.GOLD || portal.destination()==null
                || !GoldPortalService.nativeIdentityMatches(server,portal)) {
            result.addProperty("available",false);
            return result;
        }
        var door=InstanceSpawnGuard.doorKey(portal);
        var roster=DungeonCatalogLoader.current().respawnRoster();
        var content=InstanceSpawnGuard.contentKey(portal);
        var policy=roster.effective(portal.effectiveTier(),door,content);
        policy.describe(result,content);
        var caps=policy.caps();
        var pop=get(level,portal);
        var byType=new JsonObject();
        var individualCaps=new JsonObject();
        var rates=new JsonObject();
        var selected=roster.countedTypes(portal.effectiveTier(),door,content);
        for(var type:selected)rates.addProperty(type.toString(),roster.targetWeight(portal.effectiveTier(),door,content,type));
        pop.byType().forEach((key,n)->byType.addProperty(key.toString(),n));
        caps.perEntity().forEach((key,n)->individualCaps.addProperty(key.toString(),n));
        result.addProperty("available",true);
        result.addProperty("door",portal.door().name());
        result.addProperty("tier",portal.effectiveTier());
        result.addProperty("totalCap",caps.tierLimit(portal.effectiveTier()));
        result.addProperty("summonCap",caps.maxSummons());
        result.addProperty("liveTotal",pop.total());
        result.addProperty("liveSummons",pop.summons());
        result.add("byType",byType);
        result.add("typeCaps",individualCaps);
        result.add("targetWeights",rates);
        var bosses=new JsonArray();
        var surge=new JsonObject();
        if(portal.selection()!=null && ExternalSiteBatch.candidate(portal.selection().content())
                && ExternalLoot.caravan(portal.structureId())){
            var cfg=EncounterBudget.configFor(portal.selection().content(),portal.effectiveTier());
            int cost=cfg==null?0:cfg.retainedCost();
            surge.addProperty("retainedCost",cost);
            surge.addProperty("maxAllies",CaravanSurge.allies(portal.effectiveTier(),cost));
            surge.addProperty("leaderLoaded",false);
            result.add("caravanSurge",surge);
        }
        PocketImpact.describe(level,portal.id(),result);
        var watch=new JsonArray();
        boolean field=portal.selection()!=null&&portal.selection().watchesGarrison();
        for(var uuid:pop.ids()) {
            var entity=level.getEntity(uuid);
            if(entity instanceof Mob mob) {
                BossDefeatEvents.describe(mob,portal,bosses);
                if(field)FieldWatch.describe(mob,portal,watch);
                if(surge.has("leaderLoaded"))CaravanSurge.describe(mob,portal,surge);
            }
        }
        if(field){
            result.add("fieldWatch",watch);
            FieldWatch.describeChecks(level,portal,result);
        }
        dev.expedition.bridge.content.wda.TowerCages.describeMound(level,portal,result);
        result.add("activeBosses",bosses);
        return result;
    }

    /** Called at addEntity RETURN, never on a tentative join that might still be vetoed. */
    public static void admitted(ServerLevel level,Entity entity) {
        if(!level.dimension().equals(ModDimensions.DUNGEON) || !(entity instanceof Mob mob) || !(mob instanceof Enemy)
                || !level.getServer().isSameThread() || cache.isEmpty())return;
        for(var entry:cache.values())entry.add(mob);
    }
}
