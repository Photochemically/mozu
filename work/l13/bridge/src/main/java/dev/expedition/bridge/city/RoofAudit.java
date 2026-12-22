package dev.expedition.bridge.city;

import dev.expedition.bridge.domain.NaturalEntryPlan;
import dev.expedition.bridge.domain.PortalRecord;
import dev.expedition.bridge.portal.ManagedEntranceTarget;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import org.dimdev.dimdoors.block.door.DimensionalDoorBlock;
import org.dimdev.dimdoors.block.entity.EntranceRiftBlockEntity;

/** Read the already resident local section only. A ledger entry is not evidence
 * that both door halves and the link survived a save. Never repair on read. */
enum RoofAudit {
    OTHER_SECTION, UNLOADED, RECORD_MISMATCH, BROKEN_HALVES, NO_RIFT, WRONG_TARGET,
    INTACT, CLOSED_CLEAR, CLOSED_REMNANT;

    static RoofAudit classify(boolean closed,boolean doorPresent,boolean matchingHalves,
                              boolean riftPresent,boolean targetMatches) {
        if(closed)return doorPresent||riftPresent?CLOSED_REMNANT:CLOSED_CLEAR;
        if(!matchingHalves)return BROKEN_HALVES;
        if(!riftPresent)return NO_RIFT;
        return targetMatches?INTACT:WRONG_TARGET;
    }

    static RoofAudit inspect(ServerLevel level,RoofBook.Section s,PortalRecord portal,NaturalEntryPlan.Type type){
        var site=portal.entrance();
        if(portal.door()!=type||!site.dimension().equals(level.dimension().location().toString()))return RECORD_MISMATCH;
        if((site.x()>>4)!=s.x()||(site.z()>>4)!=s.z())return OTHER_SECTION;
        if(!s.atRoof(site.y()))return RECORD_MISMATCH;
        var chunk=level.getChunkSource().getChunkNow(s.x(),s.z());
        if(chunk==null)return UNLOADED;
        var pos=new BlockPos(site.x(),site.y(),site.z());
        var lower=chunk.getBlockState(pos);
        var upper=chunk.getBlockState(pos.above());
        boolean door=lower.getBlock() instanceof DimensionalDoorBlock;
        boolean pair=door&&upper.is(lower.getBlock())&&type.block.equals(BuiltInRegistries.BLOCK.getKey(lower.getBlock()).toString())
                &&lower.getValue(DoorBlock.HALF)==DoubleBlockHalf.LOWER&&upper.getValue(DoorBlock.HALF)==DoubleBlockHalf.UPPER
                &&lower.getValue(DoorBlock.FACING)==upper.getValue(DoorBlock.FACING);
        // A lazy block entity must not be created just for a report.
        var entity=chunk.getBlockEntities().get(pos);
        boolean rift=entity instanceof EntranceRiftBlockEntity&&!entity.isRemoved();
        boolean linked=rift&&((EntranceRiftBlockEntity)entity).getDestination() instanceof ManagedEntranceTarget target
                &&portal.id().equals(target.portalId());
        return classify(portal.phase()==PortalRecord.Phase.CLOSED,door||upper.getBlock() instanceof DimensionalDoorBlock,
                pair,rift,linked);
    }
}
