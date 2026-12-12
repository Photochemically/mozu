package dev.expedition.bridge.portal;

import dev.expedition.bridge.ExpeditionBridge;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.*;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraftforge.event.VanillaGameEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.registries.ForgeRegistries;
import org.dimdev.dimdoors.block.entity.EntranceRiftBlockEntity;

/** DD 5.4.4 emits the vanilla event after changing OPEN. Never grant the BiC status effect. */
public final class CrimsonDoorEvents {
    private static final ResourceLocation CRIMSON=ResourceLocation.parse(NaturalEntryPlan.Type.CRIMSON.block);
    private static final ResourceLocation OMEN=ResourceLocation.parse("born_in_chaos_v1:stalker_roar_distant");
    private final CrimsonOpening openings=new CrimsonOpening();
    private boolean missingSoundReported;

    @SubscribeEvent public void onDoorSound(VanillaGameEvent event) {
        boolean opening=event.getVanillaEvent()==GameEvent.BLOCK_OPEN;
        if(!opening && event.getVanillaEvent()!=GameEvent.BLOCK_CLOSE)return;
        if(!(event.getLevel() instanceof ServerLevel level) || !Level.OVERWORLD.equals(level.dimension())
                || !level.getServer().isSameThread())return;
        boolean player=event.getContext().sourceEntity() instanceof ServerPlayer actor && actor.serverLevel()==level;
        if(opening && !player)return;
        var pos=BlockPos.containing(event.getEventPosition());
        if(!level.hasChunkAt(pos))return;
        var clicked=level.getBlockState(pos);
        if(!(clicked.getBlock() instanceof DoorBlock) || !CRIMSON.equals(BuiltInRegistries.BLOCK.getKey(clicked.getBlock())))return;
        var lower=clicked.getValue(DoorBlock.HALF)==DoubleBlockHalf.UPPER?pos.below():pos;
        var state=level.getBlockState(lower);
        if(!state.is(clicked.getBlock()) || state.getValue(DoorBlock.HALF)!=DoubleBlockHalf.LOWER
                || !(level.getBlockEntity(lower) instanceof EntranceRiftBlockEntity rift)
                || !(rift.getDestination() instanceof ManagedEntranceTarget target))return;
        var site=new PortalRecord.Site(SourceDimensions.OVERWORLD,lower.getX(),lower.getY(),lower.getZ());
        var record=ExpeditionSavedData.get(level.getServer()).at(site);
        if(!openings.notify(level.getServer().getTickCount(),record,site,target.portalId(),opening,state.getValue(DoorBlock.OPEN),player))return;
        var sound=ForgeRegistries.SOUND_EVENTS.getValue(OMEN);
        if(sound==null) {
            if(!missingSoundReported)ExpeditionBridge.LOGGER.warn("Crimson door sound unavailable: {}",OMEN);
            missingSoundReported=true;
            return;
        }
        // Origin at each listener avoids the normal distance cutoff. Never iterate other dimensions.
        for(var listener:level.players())listener.playNotifySound(sound,SoundSource.BLOCKS,1.2F,1.0F);
    }
}
