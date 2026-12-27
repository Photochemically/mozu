package dev.expedition.bridge.content.wda;

import com.google.gson.JsonObject;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.levelgen.structure.templatesystem.*;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;

/** Per-build cache for the 27 rigid aviary templates. Only filter the input
 * to pure, position-local processors. Vanilla still places entities, clips
 * blocks, writes NBT, finalizes shapes and consumes placement randomness. */
final class AviarySlices {
    private static final int PARTS=27, MAX_VOLUME=48*32*48;
    private static final class Part {
        final Rotation turn;
        final List<StructureBlockInfo> palette;
        final Map<Long,List<StructureBlockInfo>> buckets=new HashMap<>();
        Part(BlockPos origin,Rotation turn,List<StructureBlockInfo> palette){
            this.turn=turn;this.palette=palette;
            for(var info:palette){
                var at=info.pos().rotate(turn);
                long key=ChunkPos.asLong((at.getX()+origin.getX())>>4,(at.getZ()+origin.getZ())>>4);
                buckets.computeIfAbsent(key,k->new ArrayList<>()).add(info);
            }
        }
    }
    private final Map<BlockPos,Part> parts=new HashMap<>();
    private int visits,fullPasses;
    private long before,after;

    List<StructureBlockInfo> pick(BlockPos origin,StructurePlaceSettings settings,List<StructureBlockInfo> blocks){
        if(blocks.size()<=2)return blocks; // cage sockets
        var clip=settings.getBoundingBox();
        if(clip==null||clip.getXSpan()!=16||clip.getZSpan()!=16||(clip.minX()&15)!=0||(clip.minZ()&15)!=0
                ||settings.getMirror()!=Mirror.NONE||!settings.getRotationPivot().equals(BlockPos.ZERO))
            return full(blocks);
        for(var processor:settings.getProcessors())
            if(processor.getClass()!=BlockIgnoreProcessor.class&&processor.getClass()!=JigsawReplacementProcessor.class)
                return full(blocks);
        return select(origin,settings.getRotation(),blocks,ChunkPos.asLong(clip.minX()>>4,clip.minZ()>>4));
    }
    private List<StructureBlockInfo> full(List<StructureBlockInfo> blocks){
        fullPasses++;
        return blocks;
    }
    List<StructureBlockInfo> select(BlockPos origin,Rotation turn,List<StructureBlockInfo> blocks,long chunk){
        var part=parts.get(origin);
        if(part==null){
            if(parts.size()>=PARTS||blocks.size()>MAX_VOLUME)return full(blocks);
            part=new Part(origin,turn,blocks);
            parts.put(origin.immutable(),part);
        }else if(part.turn!=turn||part.palette!=blocks)return full(blocks);
        var selected=part.buckets.getOrDefault(chunk,List.of());
        visits++;
        before+=blocks.size();
        after+=selected.size();
        return selected;
    }
    private int indexed;
    void finish(){indexed=parts.size();parts.clear();}
    void describe(JsonObject view){
        var row=new JsonObject();
        row.addProperty("templates",indexed);
        row.addProperty("visits",visits);
        row.addProperty("fullPasses",fullPasses);
        row.addProperty("before",before);
        row.addProperty("after",after);
        view.add("paletteWork",row);
    }
}
