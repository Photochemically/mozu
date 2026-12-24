package dev.expedition.bridge.portal;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.storage.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import java.io.IOException;

/** Records identity before touching blocks. Makes only a source entrance, never a destination pocket. */
public final class NaturalEntranceFactory {
    private NaturalEntranceFactory(){}
    public static void validateBlocks() {
        for(var type:NaturalEntryPlan.Type.values())if(!(BuiltInRegistries.BLOCK.get(ResourceLocation.parse(type.block))
                instanceof org.dimdev.dimdoors.block.door.DimensionalDoorBlock))throw new IllegalStateException("Required native entrance block missing: "+type.block);
    }
    public static PortalRecord place(ServerLevel level,BlockPos pos,NaturalEntryPlan.Candidate candidate) throws IOException {
        return placeCandidate(level,pos,candidate,false);
    }
    public static PortalRecord placeRoof(ServerLevel level,BlockPos pos,NaturalEntryPlan.Candidate candidate) throws IOException {
        if(!dev.expedition.bridge.worldgen.TowerRouting.entries(level)||
                !dev.expedition.bridge.city.SkylineHooks.active(level)||
                !candidate.equals(dev.expedition.bridge.city.Skyline.candidate(level.getSeed(),candidate.regionX(),candidate.regionZ(),
                        candidate.x(),candidate.z(),candidate.facing())))
            throw new IllegalArgumentException("Unverified city roof proposal");
        return placeCandidate(level,pos,candidate,true);
    }
    private static PortalRecord placeCandidate(ServerLevel level,BlockPos pos,NaturalEntryPlan.Candidate candidate,boolean roof) throws IOException {
        if(pos.getX()!=candidate.x() || pos.getZ()!=candidate.z())throw new IllegalArgumentException("Position does not match natural proposal");
        if(!level.dimension().location().toString().equals(candidate.dimension()))throw new IllegalArgumentException("Dimension does not match natural proposal");
        var data=ExpeditionSavedData.get(level.getServer());
        if(roof) {
            var entry=data.roofs().get(net.minecraft.world.level.ChunkPos.asLong(candidate.chunkX(),candidate.chunkZ()));
            if(entry==null||!entry.section().atRoof(pos.getY())||
                    !entry.section().id(level.getSeed()).equals(candidate.id())||data.naturalAttempted(candidate.id()))
                throw new IllegalStateException("No pending roof for this proposal");
        } else if(!data.naturalAttempted(candidate.id()))throw new IllegalStateException("Natural attempt not journaled");
        var type=candidate.type();
        var portal=new PortalRecord(candidate.id(),type,type.naturalTier(candidate.contentSeed()),
                new PortalRecord.Site(level.dimension().location().toString(),pos.getX(),pos.getY(),pos.getZ()),candidate.contentSeed());
        boolean settlements=!roof&&SourceDimensions.OVERWORLD.equals(candidate.dimension())
                &&data.naturalPolicy()!=null&&data.naturalPolicy().settlements();
        return ManagedEntrancePlacement.placeChecked(level,pos,type,candidate.facing(),portal,roof,settlements?candidate:null);
    }
}
