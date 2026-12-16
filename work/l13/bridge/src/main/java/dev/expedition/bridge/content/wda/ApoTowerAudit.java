package dev.expedition.bridge.content.wda;

import com.google.gson.JsonObject;
import dev.expedition.bridge.ExpeditionBridge;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.portal.GoldPortalService;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.*;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.phys.AABB;
import org.dimdev.dimdoors.world.ModDimensions;
import java.io.*;
import java.util.List;

/** Server-thread adapter for an explicit single-instance audit. No tickets or live references retained. */
public final class ApoTowerAudit {
    private ApoTowerAudit() {}

    public static void append(JsonObject report,MinecraftServer server,PortalRecord portal) {
        var pilot=ApoTowerObservation.pilot(portal);
        if(pilot==null)return;
        var out=new JsonObject();
        report.add("apoTower",out);
        out.addProperty("portal",portal.id().toString());
        out.addProperty("gate",pilot.gate);
        out.addProperty("loadedOnly",true);
        out.addProperty("coverage","UNAVAILABLE");
        if(portal.phase()!=PortalRecord.Phase.READY || portal.destination()==null) {
            out.addProperty("reason","NOT_READY");
            return;
        }
        var d=portal.destination();
        out.addProperty("pocket",d.nativePocketId());
        try {
            var level=server.getLevel(ModDimensions.DUNGEON);
            if(level==null || !pilot.target.equals(portal.structureId())
                    || !GoldPortalService.nativeIdentityMatches(server,portal)) {
                out.addProperty("reason","IDENTITY_UNCONFIRMED");
                return;
            }
            var piece=piece(level,pilot,d,out);
            if(piece==null)return;
            // Read the pinned local anchors only. Never run the processor or touch its cached template.
            var file="apotheosis:structures/"+ResourceLocation.parse(pilot.target).getPath()+".nbt";
            var bytes=BicResources.read(server,file,ApoTowerResources.pins(pilot).template());
            var layout=ApoTowerObservation.layout(pilot,NbtIo.readCompressed(new ByteArrayInputStream(bytes)),piece);
            var observation=ApoTowerObservation.inspect(pilot,layout,new Loaded(level));
            out.addProperty("rotation",piece.rotation().name());
            observation.entrySet().forEach(e->out.add(e.getKey(),e.getValue()));
        } catch(IOException|RuntimeException problem) {
            // A changed pack or a malformed start must not prevent exporting the rest of the audit.
            out.addProperty("reason","OBSERVATION_FAILED");
            ExpeditionBridge.LOGGER.warn("Cannot inspect Apotheosis tower {}",portal.id(),problem);
        }
    }

    private static WdaTemplatePiece piece(ServerLevel level,ApoTowerPilot pilot,PortalRecord.Destination d,JsonObject out) {
        var edge=new ChunkPos(ApoTowerObservation.indexProbe(d));
        var chunk=loaded(level,edge.x,edge.z);
        if(chunk==null)return unavailable(out,"INDEX_UNLOADED");
        var structure=level.registryAccess().registryOrThrow(Registries.STRUCTURE).get(ResourceLocation.parse(pilot.target));
        if(structure==null)return unavailable(out,"STRUCTURE_UNAVAILABLE");
        var references=chunk.getAllReferences().get(structure);
        if(references==null || references.size()!=1)return unavailable(out,"INDEX_NOT_UNIQUE");
        var at=new ChunkPos(references.iterator().nextLong());
        if(!validReference(d.bounds(),edge,at))return unavailable(out,"INDEX_OUTSIDE");
        var anchor=loaded(level,at.x,at.z);
        if(anchor==null)return unavailable(out,"START_UNLOADED");
        var start=anchor.getStartForStructure(structure);
        if(start==null || !start.isValid() || start.getStructure()!=structure || !at.equals(start.getChunkPos())
                || start.getPieces().size()!=1 || !(start.getPieces().get(0) instanceof PoolElementStructurePiece pool))
            return unavailable(out,"START_INVALID");
        var b=WdaStructurePlan.bounds(start.getBoundingBox());
        var piece=WdaStructurePlan.bounds(pool.getBoundingBox());
        if(!ApoTowerObservation.matches(d,b,piece))return unavailable(out,"LAYOUT_MISMATCH");
        ApoTowerResources.validateElement(pilot,level.registryAccess(),pool.getElement());
        return new WdaTemplatePiece(pilot.target,pool.getPosition(),pool.getRotation(),piece,false);
    }

    static boolean validReference(BlockBounds b,ChunkPos edge,ChunkPos at) {
        return Math.abs((long)at.x-edge.x)<=8 && Math.abs((long)at.z-edge.z)<=8
                && at.x>=(b.minX()>>4) && at.x<=(b.maxX()>>4)
                && at.z>=(b.minZ()>>4) && at.z<=(b.maxZ()>>4);
    }

    private static WdaTemplatePiece unavailable(JsonObject out,String reason) {
        out.addProperty("reason",reason);
        return null;
    }

    private static LevelChunk loaded(ServerLevel world,int x,int z) {
        var chunk=world.getChunkSource().getChunkNow(x,z);
        return chunk!=null && chunk.getFullStatus().isOrAfter(FullChunkStatus.FULL)?chunk:null;
    }

    private record Loaded(ServerLevel level) implements ApoTowerObservation.Reader {
        private LevelChunk chunk(BlockPos pos) {return loaded(level,pos.getX()>>4,pos.getZ()>>4);}
        @Override public String block(BlockPos pos) {
            var c=chunk(pos);
            return c==null?null:BuiltInRegistries.BLOCK.getKey(c.getBlockState(pos).getBlock()).toString();
        }
        @Override public CompoundTag chest(BlockPos pos) {
            var c=chunk(pos);
            if(c==null)return null;
            // Do not create a block entity or use container getters (which unpack pending loot).
            var box=c.getBlockEntities().get(pos);
            var expected=c.getBlockState(pos).is(net.minecraft.world.level.block.Blocks.TRAPPED_CHEST)
                    ?TrappedChestBlockEntity.class:ChestBlockEntity.class;
            if(box==null || box.isRemoved() || box.getClass()!=expected || box.getLevel()!=level
                    || !pos.equals(box.getBlockPos()))return null;
            return box.saveWithoutMetadata();
        }
        @Override public List<ApoTowerObservation.Seen> frames(BlockPos pos) {
            var c=chunk(pos);
            if(c==null || !level.areEntitiesLoaded(c.getPos().toLong()))return null;
            return level.getEntitiesOfClass(ItemFrame.class,new AABB(pos).inflate(0.1),
                    frame->!frame.isRemoved() && pos.equals(frame.getPos())).stream().map(frame->{
                var stack=frame.getItem();
                return ApoTowerObservation.seen(frame.getUUID(),frame.getDirection(),
                        BuiltInRegistries.ENTITY_TYPE.getKey(frame.getType()).toString(),
                        stack.isEmpty()?"":BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(),stack.getTag());
            }).toList();
        }
    }
}
