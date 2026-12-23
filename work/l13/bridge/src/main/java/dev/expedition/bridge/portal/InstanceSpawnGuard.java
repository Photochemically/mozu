package dev.expedition.bridge.portal;

import dev.expedition.bridge.domain.PumpkinSite;

import com.mojang.logging.LogUtils;
import com.google.gson.JsonObject;
import dev.expedition.bridge.content.DungeonCatalogLoader;
import dev.expedition.bridge.content.PocketIdentity;
import dev.expedition.bridge.diagnostics.PocketSpawnWatch;
import dev.expedition.bridge.domain.PortalKind;
import dev.expedition.bridge.domain.FleetSite;
import dev.expedition.bridge.domain.DarkSite;
import dev.expedition.bridge.domain.BossEncounter;
import dev.expedition.bridge.domain.PortalRecord;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.biome.Biome;
import dev.expedition.bridge.domain.InstanceRespawnRoster;
import dev.expedition.bridge.domain.PocketPopulation;
import dev.expedition.bridge.domain.PocketPopulation.Vote;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import java.util.*;
import net.minecraftforge.event.entity.living.MobSpawnEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.dimdev.dimdoors.world.ModDimensions;
import org.dimdev.dimdoors.world.level.registry.DimensionalRegistry;
import org.slf4j.Logger;

/** Natural candidates use the loaded roster. Only explicitly audited BiC child types
 * have an additional summon check. Template, spawner and player space admissions stay native. */
public final class InstanceSpawnGuard {
    private static final Logger LOGGER = LogUtils.getLogger();

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public void spawnPlacement(MobSpawnEvent.SpawnPlacementCheck event) {
        if(event.getSpawnType()!=MobSpawnType.NATURAL)return;
        var level=event.getLevel().getLevel();
        var type=typeId(event.getEntityType());
        var roster=DungeonCatalogLoader.current().respawnRoster();
        var pos=event.getPos();
        if(level.dimension().equals(ModDimensions.LIMBO)) {
            if(roster.filtersLimbo()) {
                if(roster.allowsLimboRespawn(type)) {
                    SpawnGuardCounters.LIMBO_ROSTER_ALLOWED.incrementAndGet();
                } else {
                    event.setResult(Event.Result.DENY);
                    SpawnGuardCounters.LIMBO_ROSTER_DENIED.incrementAndGet();
                    LOGGER.debug("Limbo natural respawn denied by roster: {} at {}",type,pos);
                }
            }
        } else if(level.dimension().equals(ModDimensions.DUNGEON)) {
            var owner=ownerAt(level,pos);
            int tier=owner==null ? 0 : owner.effectiveTier();
            String door=doorKey(owner);
            String content=contentKey(owner);
            boolean filters=roster.filtersPocket(tier,door,content);
            boolean listed=filters && roster.allowsPocketRespawn(tier,door,content,type);
            var caps=roster.capsFor(door,content);
            PocketPopulation.Count count=null;
            double rate=Double.NaN;
            Vote vote;
            // Preserve a prior veto and do not run a population query on invalid light/terrain.
            boolean reserved=PumpkinSite.reserveSpawn(owner,pos.getX(),pos.getZ());
            if(!filters && !reserved)vote=Vote.UNCONFIGURED;
            else if(event.getResult()==Event.Result.DENY)vote=Vote.PRIOR_DENIAL;
            else if(!event.getDefaultResult() && event.getResult()!=Event.Result.ALLOW)vote=Vote.NATIVE_PREDICATE;
            else if(filters && !listed)vote=Vote.ROSTER;
            else if(reserved)vote=Vote.ALTAR;
            else {
                rate=rate(roster,level.getBiome(pos).value(),tier,door,content,type);
                if(!InstanceRespawnRoster.passesRate(rate,type,pos.getX(),pos.getY(),pos.getZ()))vote=Vote.WEIGHT;
                else if(owner==null)vote=Vote.ALLOW;
                else {
                    count=PocketCensus.get(level,owner).count(type);
                    vote=PocketPopulation.limit(count,caps,tier,type,false);
                }
            }
            PocketSpawnWatch.placement(event,filters,listed,vote,rate,count,caps,tier,type);
            if(vote==Vote.ALTAR){
                SpawnGuardCounters.throttle(vote);
                event.setResult(Event.Result.DENY);
                return;
            }
            if(!filters || vote==Vote.PRIOR_DENIAL)return;
            if(vote==Vote.NATIVE_PREDICATE) {
                if(!listed)event.setResult(Event.Result.DENY);
                return;
            }
            if(listed)SpawnGuardCounters.POCKET_ROSTER_ALLOWED.incrementAndGet();
            else SpawnGuardCounters.POCKET_ROSTER_DENIED.incrementAndGet();
            if(vote!=Vote.ALLOW) {
                event.setResult(Event.Result.DENY);
                if(vote!=Vote.ROSTER)SpawnGuardCounters.throttle(vote);
            }
        }
    }

    // Recompute when a catalog reload replaces the roster. No Level is retained.
    private record Scope(Biome biome,int tier,String door,String content) {}
    private final Map<Scope,Map<ResourceLocation,Double>> rates=new HashMap<>();
    private InstanceRespawnRoster cachedRoster;

    private double rate(InstanceRespawnRoster roster,Biome biome,int tier,String door,String content,ResourceLocation type) {
        if(cachedRoster!=roster) {rates.clear();cachedRoster=roster;}
        return rates.computeIfAbsent(new Scope(biome,tier,door,content),key->{
            var tickets=new HashMap<ResourceLocation,Integer>();
            for(var entry:biome.getMobSettings().getMobs(net.minecraft.world.entity.MobCategory.MONSTER).unwrap())
                tickets.merge(typeId(entry.type),entry.getWeight().asInt(),Integer::sum);
            return roster.admissionRates(tier,door,content,tickets);
        }).getOrDefault(type,1.0);
    }

    @SubscribeEvent
    public void end(TickEvent.LevelTickEvent event) {
        if(event.phase==TickEvent.Phase.END && event.level instanceof ServerLevel level
                && level.dimension().equals(ModDimensions.DUNGEON)) {
            PocketCensus.reset();
            summons.endTick();
        }
    }

    @SubscribeEvent
    public void stopped(ServerStoppedEvent event) {
        rates.clear();cachedRoster=null;PocketCensus.reset();summons.reset();
    }

    @SubscribeEvent
    public void leave(net.minecraftforge.event.entity.EntityLeaveLevelEvent event) {
        if(event.getLevel() instanceof ServerLevel level && level.dimension().equals(ModDimensions.DUNGEON)
                && event.getEntity() instanceof Mob mob && level.getServer().isSameThread())
            PocketCensus.removed(mob.getUUID());
    }

    // Conversion and infection can both fire in the same tick, without MOB_SUMMONED.
    // Count live mobs including non-Enemy variants. Never load chunks or modify an old pilot.
    @SubscribeEvent(priority=EventPriority.LOW)
    public void fleetFollowup(EntityJoinLevelEvent event){
        if(event.loadedFromDisk() || !(event.getLevel() instanceof ServerLevel level)
                || level.dimension()!=ModDimensions.DUNGEON || !(event.getEntity() instanceof Mob mob)
                || !level.getServer().isSameThread() || mob.getSpawnType()==MobSpawnType.COMMAND
                || mob.getSpawnType()==MobSpawnType.SPAWN_EGG)return;
        var type=typeId(mob.getType());
        if(type==null||!"born_in_chaos_v1".equals(type.getNamespace())||!FleetSite.secondary(type.toString()))return;
        var portal=ownerAt(level,mob.blockPosition());
        if(portal==null||portal.phase()!=PortalRecord.Phase.READY||portal.selection()==null
                || FleetSite.selected(portal.selection().content())!=FleetSite.LOOKOUT)return;
        var b=portal.destination().bounds();
        var box=new net.minecraft.world.phys.AABB(b.minX(),b.minY(),b.minZ(),b.maxX()+1d,b.maxY()+1d,b.maxZ()+1d);
        int same=0,total=0;
        for(var other:level.getEntitiesOfClass(Mob.class,box,m->m!=mob&&m.isAlive())){
            var p=other.blockPosition();
            if(!b.contains(p.getX(),p.getY(),p.getZ()))continue;
            if(FleetSite.secondary(String.valueOf(typeId(other.getType())))){
                total++;
                if(other.getType()==mob.getType())same++;
            }
        }
        if(!FleetSite.secondaryAllowed(portal.effectiveTier(),type.toString(),same,total))event.setCanceled(true);
    }

    @SubscribeEvent(priority=EventPriority.HIGH,receiveCanceled=true)
    public void summon(EntityJoinLevelEvent event) {
        if(event.loadedFromDisk() || !(event.getLevel() instanceof ServerLevel level)
                || !level.dimension().equals(ModDimensions.DUNGEON) || !(event.getEntity() instanceof Mob mob)
                || !TowerSummons.summoned(mob) || !level.getServer().isSameThread())return;
        var id=typeId(mob.getType());
        if(!PocketPopulation.managedChild(id,true))return;
        var portal=ownerAt(level,mob.blockPosition());
        if(portal==null || !PocketPopulation.managedChild(id,BossEncounter.callerTower(portal)))return;
        var roster=DungeonCatalogLoader.current().respawnRoster();
        int tier=portal.effectiveTier();
        String door=doorKey(portal);
        String content=contentKey(portal);
        boolean configured=roster.filtersPocket(tier,door,content);
        if(!configured&&!DarkSite.selected(portal))return;
        var count=PocketCensus.get(level,portal).count(id);
        var decision=event.isCanceled()?Vote.PRIOR_DENIAL
                :DarkSite.selected(portal)&&count.summons()>=DarkSite.summons(tier)?Vote.SUMMON_CAP
                :configured?PocketPopulation.limit(count,roster.capsFor(door,content),tier,id,true):Vote.ALLOW;
        SpawnGuardCounters.summon(decision);
        summons.begin(portal.id(),mob,decision,event::isCanceled);
        if(decision!=Vote.ALLOW && decision!=Vote.PRIOR_DENIAL)event.setCanceled(true);
    }

    /** Per-instance shared-summon admission ledger for audit snapshots; empty when untouched. */
    private static final SummonQuotaLedger.Tracker<Entity> summons=new SummonQuotaLedger.Tracker<>();
    public static JsonObject summonLedger(UUID portalId) {
        return summons.snapshot(portalId);
    }

    public static void summonAdded(ServerLevel level,Entity entity,boolean added) {
        if(entity instanceof Mob && level.dimension().equals(ModDimensions.DUNGEON) && level.getServer().isSameThread())
            summons.finish(entity,added);
    }

    public static String doorKey(PortalRecord owner) {
        return owner!=null && owner.door().exclusive()?owner.door().name().toLowerCase(Locale.ROOT):null;
    }

    /** Selected dungeon entry id for content-scoped roster overrides; gold rooms and unresolved selections return null. */
    public static String contentKey(PortalRecord owner) {
        if(owner==null || owner.selection()==null || owner.selection().content()==null)return null;
        return owner.selection().content().id();
    }

    private static ResourceLocation typeId(EntityType<?> type) {
        return BuiltInRegistries.ENTITY_TYPE.getKey(type);
    }

    /** Owning exploration portal for this pocket; gold rooms and unresolved identities return null. */
    static PortalRecord ownerAt(ServerLevel level,BlockPos pos) {
        var pocket=DimensionalRegistry.getPocketDirectory(ModDimensions.DUNGEON).getPocketAt(pos);
        if(pocket!=null && pocket.hasAddon(PocketIdentity.ID)) {
            PocketIdentity identity=pocket.getAddon(PocketIdentity.ID);
            var owner=ExpeditionSavedData.get(level.getServer()).get(identity.portalId());
            if(owner!=null && owner.kind()!=PortalKind.GOLD && owner.destination()!=null
                    && owner.destination().nativePocketId()==pocket.getId()
                    && owner.destination().bounds().contains(pos.getX(),pos.getY(),pos.getZ()))
                return owner;
        }
        return null;
    }
}
