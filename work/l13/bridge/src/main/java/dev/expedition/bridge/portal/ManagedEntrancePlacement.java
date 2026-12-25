package dev.expedition.bridge.portal;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.storage.*;
import dev.expedition.bridge.worldgen.NaturalEntranceSite;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import org.dimdev.dimdoors.block.entity.EntranceRiftBlockEntity;
import java.io.IOException;

/** Shared block placement for natural and gated diagnostic entrances. Never generates a pocket. */
public final class ManagedEntrancePlacement {
    private ManagedEntrancePlacement(){}
    public static PortalRecord place(ServerLevel level,BlockPos pos,NaturalEntryPlan.Type type,int facing,PortalRecord portal) throws IOException {
        return placeChecked(level,pos,type,facing,portal,false,null);
    }
    static PortalRecord placeChecked(ServerLevel level,BlockPos pos,NaturalEntryPlan.Type type,int facing,PortalRecord portal,boolean journalRoof,NaturalEntryPlan.Candidate settlement) throws IOException {
        var dimension=level.dimension().location().toString();
        if(!level.getServer().isSameThread() || !SourceDimensions.isManagedEntrance(dimension) || facing<0 || facing>3
                || portal.phase()!=PortalRecord.Phase.NEW || portal.destination()!=null
                || portal.door()!=type || !type.allowedIn(dimension)
                || !portal.entrance().equals(new PortalRecord.Site(dimension,pos.getX(),pos.getY(),pos.getZ())))
            throw new IllegalArgumentException("新入口记录、门型、来源维度或坐标不匹配");
        if(settlement!=null){
            if(journalRoof||!settlement.id().equals(portal.id())||settlement.type()!=type||settlement.facing()!=facing
                    ||!dev.expedition.bridge.worldgen.SettlementSite.recheck(level,pos,settlement))
                throw new IllegalArgumentException("聚落入口未通过最终复核");
        }else{
            var check=NaturalEntranceSite.check(level,pos,dimension);
            if(check!=NaturalEntranceSite.Check.OK)throw new IllegalArgumentException(check.message);
        }
        var block=BuiltInRegistries.BLOCK.get(ResourceLocation.parse(type.block));
        if(!(block instanceof org.dimdev.dimdoors.block.door.DimensionalDoorBlock))throw new IllegalStateException("Required native door unavailable: "+type.block);
        var data=ExpeditionSavedData.get(level.getServer());data.add(portal);
        if(journalRoof)data.recordNaturalAttempt(portal.id());
        Direction[] directions={Direction.NORTH,Direction.EAST,Direction.SOUTH,Direction.WEST};
        var lower=block.defaultBlockState().setValue(DoorBlock.FACING,directions[facing]).setValue(DoorBlock.HALF,DoubleBlockHalf.LOWER);
        try {
            // Selected diagnostic content is included in this first checkpoint, before either door half exists.
            PortalCheckpoint.write(level.getServer(),data);
            if(!ManagedBlockWrites.setEntranceBlock(level,portal,pos,lower,18) || !(level.getBlockEntity(pos) instanceof EntranceRiftBlockEntity rift))
                throw new IllegalStateException("Entrance placement failed");
            rift.setDestination(new ManagedEntranceTarget(portal.id()));rift.register();rift.setChanged();
            if(!ManagedBlockWrites.setEntranceBlock(level,portal,pos.above(),lower.setValue(DoorBlock.HALF,DoubleBlockHalf.UPPER),18))
                throw new IllegalStateException("Entrance upper half placement failed");
            level.blockUpdated(pos,block);level.blockUpdated(pos.above(),block);
            RiftFaceSync.placed(level,pos);return portal;
        } catch(IOException|RuntimeException failure) {
            portal.quarantine(failure.toString());data.setDirty();
            try{PortalCheckpoint.write(level.getServer(),data);}catch(IOException save){failure.addSuppressed(save);}
            throw failure;
        }
    }
}
