package dev.expedition.bridge.portal;

import dev.expedition.bridge.content.PocketIdentity;
import dev.expedition.bridge.domain.BossEncounter;
import dev.expedition.bridge.domain.PortalKind;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.dimdev.dimdoors.world.ModDimensions;
import org.dimdev.dimdoors.world.level.registry.DimensionalRegistry;

/**
 * Final-death attribution for budget boss encounters (B3 ecosystem batch, 2026-12-12).
 * Boss-role mobs carry {@link BossEncounter} tags from placement; the first death of each
 * tagged mob records the encounter id in the owning portal's persisted completion set.
 * Recording is idempotent per encounter id, so phase-2 respawns or duplicate deaths never
 * re-roll the completion. Reward tables stay with B4; this listener only persists state.
 */
public final class BossDefeatEvents {
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public void death(LivingDeathEvent event) {
        if(!(event.getEntity() instanceof net.minecraft.world.entity.Mob mob)
                || !(mob.level() instanceof ServerLevel level)
                || !level.dimension().equals(ModDimensions.DUNGEON))return;
        String encounter=null;
        for(var tag:mob.getTags()) {
            var id=BossEncounter.encounterIdFromTag(tag);
            if(id!=null){encounter=id;break;}
        }
        if(encounter==null)return;
        var owner=ownerAt(level,mob.blockPosition());
        if(owner==null || owner.kind()==PortalKind.GOLD)return;
        owner.recordBossDefeat(encounter);
        var data=ExpeditionSavedData.get(level.getServer());
        data.setDirty();
    }

    private static dev.expedition.bridge.domain.PortalRecord ownerAt(ServerLevel level,net.minecraft.core.BlockPos pos) {
        var pocket=DimensionalRegistry.getPocketDirectory(ModDimensions.DUNGEON).getPocketAt(pos);
        if(pocket!=null && pocket.hasAddon(PocketIdentity.ID)) {
            PocketIdentity identity=pocket.getAddon(PocketIdentity.ID);
            return ExpeditionSavedData.get(level.getServer()).get(identity.portalId());
        }
        return null;
    }
}
