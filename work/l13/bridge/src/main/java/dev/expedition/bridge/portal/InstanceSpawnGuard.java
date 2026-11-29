package dev.expedition.bridge.portal;

import dev.expedition.bridge.content.DungeonCatalogLoader;
import dev.expedition.bridge.content.PocketIdentity;
import dev.expedition.bridge.domain.PortalKind;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraftforge.event.entity.living.MobSpawnEvent;
import net.minecraftforge.eventbus.api.Event;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.dimdev.dimdoors.world.ModDimensions;
import org.dimdev.dimdoors.world.level.registry.DimensionalRegistry;

/**
 * Natural respawn filtering for bridged expedition pockets and limbo (user-approved
 * direction 2026-11-29): Born in Chaos-style any-biome injections must not enter pocket
 * respawn tables, and respawns inside instances come only from the configured roster.
 *
 * <p>Only {@link MobSpawnType#NATURAL} spawns are consulted, so spawner data, structure
 * placement, commands and every non-natural path stay untouched. The overworld and
 * player living spaces (pockets without PocketIdentity) are never filtered.</p>
 */
public final class InstanceSpawnGuard {
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public void spawnPlacement(MobSpawnEvent.SpawnPlacementCheck event) {
        if(event.getSpawnType()!=MobSpawnType.NATURAL)return;
        var level=event.getLevel().getLevel();
        var type=typeId(event.getEntityType());
        var roster=DungeonCatalogLoader.current().respawnRoster();
        var pos=event.getPos();
        if(level.dimension().equals(ModDimensions.LIMBO)) {
            if(roster.filtersLimbo() && !roster.allowsLimboRespawn(type))event.setResult(Event.Result.DENY);
        } else if(level.dimension().equals(ModDimensions.DUNGEON) && !roster.pocketByTier().isEmpty()) {
            int tier=tierAt(level,pos);
            if(roster.filtersPocket(tier) && !roster.allowsPocketRespawn(tier,type))event.setResult(Event.Result.DENY);
        }
    }

    private static ResourceLocation typeId(net.minecraft.world.entity.EntityType<?> type) {
        return BuiltInRegistries.ENTITY_TYPE.getKey(type);
    }

    /** Tier of the instance owning this pocket; unresolved identities and gold rooms do not use exploration tier rules. */
    private static int tierAt(ServerLevel level,BlockPos pos) {
        var pocket=DimensionalRegistry.getPocketDirectory(ModDimensions.DUNGEON).getPocketAt(pos);
        if(pocket!=null && pocket.hasAddon(PocketIdentity.ID)) {
            PocketIdentity identity=pocket.getAddon(PocketIdentity.ID);
            var owner=ExpeditionSavedData.get(level.getServer()).get(identity.portalId());
            if(owner!=null && owner.kind()!=PortalKind.GOLD && owner.destination()!=null
                    && owner.destination().nativePocketId()==pocket.getId()
                    && owner.destination().bounds().contains(pos.getX(),pos.getY(),pos.getZ()))
                return owner.effectiveTier();
        }
        return 0;
    }
}
