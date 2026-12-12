package dev.expedition.bridge.portal;

import com.mojang.logging.LogUtils;
import dev.expedition.bridge.content.DungeonCatalogLoader;
import dev.expedition.bridge.content.PocketIdentity;
import dev.expedition.bridge.diagnostics.PocketSpawnWatch;
import dev.expedition.bridge.domain.PortalKind;
import dev.expedition.bridge.domain.PortalRecord;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.phys.AABB;
import net.minecraftforge.event.entity.living.MobSpawnEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.dimdev.dimdoors.world.ModDimensions;
import org.dimdev.dimdoors.world.level.registry.DimensionalRegistry;
import org.slf4j.Logger;

/**
 * Natural respawn filtering for bridged expedition pockets and limbo (user-approved
 * direction 2026-11-29): Born in Chaos-style any-biome injections must not enter pocket
 * respawn tables, and respawns inside instances come only from the configured roster.
 *
 * <p>Only {@link MobSpawnType#NATURAL} spawns are consulted, so spawner data, structure
 * placement, commands and every non-natural path stay untouched. The overworld and
 * player living spaces (pockets without PocketIdentity) are never filtered.</p>
 *
 * <p>In addition to the allow-list, the guard applies the configured relative weights
 * (admission probability {@code weight/maxWeight}, deterministic per position and type)
 * and the per-instance concurrency cap. The cap counts live roster-typed enemies inside
 * the owning pocket, so two players never double the population, first-generation squads
 * and spawner products of the same types share the budget, and lighting/cleanup keeps
 * working: the vanilla light predicate still gates every admission, and cleared rooms
 * drop below the cap again. Vanilla light rules are NOT bypassed.</p>
 *
 * <p>Every roster decision is recorded in {@link SpawnGuardCounters} and denied attempts
 * are logged, so runtime batches can tell "no attempt reached the roster" apart from
 * "attempt denied" and "attempt allowed" (see OVERWORLD_SPAWN_GUARD.md).</p>
 */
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
            String door=owner==null || !owner.door().exclusive() ? null : owner.door().name().toLowerCase(java.util.Locale.ROOT);
            boolean filters=roster.filtersPocket(tier,door);
            boolean allowed=filters && roster.allowsPocketRespawn(tier,door,type);
            boolean weighted=allowed && roster.passesWeight(tier,door,type,pos.getX(),pos.getY(),pos.getZ());
            boolean capped=weighted && underCap(level,owner,roster,tier,door,type);
            PocketSpawnWatch.placement(event,filters,allowed && weighted && capped);
            if(!filters)return; // Missing scope keeps native behavior; nothing is counted or denied.
            if(allowed && weighted && capped) {
                SpawnGuardCounters.POCKET_ROSTER_ALLOWED.incrementAndGet();
            } else {
                event.setResult(Event.Result.DENY);
                SpawnGuardCounters.POCKET_ROSTER_DENIED.incrementAndGet();
                LOGGER.debug("Pocket tier {} natural respawn denied by roster (weight={}, cap={}): {} at {}",tier,weighted,capped,type,pos);
            }
        }
    }

    private static boolean underCap(ServerLevel level,PortalRecord owner,
                                    dev.expedition.bridge.domain.InstanceRespawnRoster roster,int tier,String door,ResourceLocation type) {
        if(owner==null)return true;
        var caps=roster.capsFor(door);
        int limit=caps.tierLimit(tier);
        var counted=roster.countedTypes(tier,door);
        int entityLimit=caps.entityLimit(type);
        if(counted.isEmpty())return true;
        var bounds=owner.destination().bounds();
        var box=new AABB(bounds.minX(),bounds.minY(),bounds.minZ(),bounds.maxX()+1,bounds.maxY()+1,bounds.maxZ()+1);
        int total=0;int ofType=0;
        for(var entity:level.getEntitiesOfClass(net.minecraft.world.entity.Mob.class,box,e->e instanceof Enemy)) {
            var id=typeId(entity.getType());
            if(counted.contains(id)) {
                total++;
                if(id.equals(type))ofType++;
            }
        }
        return total<limit && (entityLimit<=0 || ofType<entityLimit);
    }

    private static ResourceLocation typeId(EntityType<?> type) {
        return BuiltInRegistries.ENTITY_TYPE.getKey(type);
    }

    /** Owning exploration portal for this pocket; gold rooms and unresolved identities return null. */
    private static PortalRecord ownerAt(ServerLevel level,BlockPos pos) {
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
