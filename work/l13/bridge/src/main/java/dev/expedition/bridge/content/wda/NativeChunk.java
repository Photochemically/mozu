package dev.expedition.bridge.content.wda;

import java.util.*;
import java.util.function.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.structure.*;
import net.minecraft.world.level.levelgen.structure.pieces.PiecesContainer;

/** Resume only between complete piece calls or at an audited dry keep prefix.
 * Retain one region, original root pivot and random stream until afterPlace. */
final class NativeChunk {
    static final class Cursor {
        private final int count;
        private int next;
        private boolean closed;
        Cursor(int count){
            if(count<0)throw new IllegalArgumentException();
            this.count=count;
        }
        boolean run(IntPredicate complete,BooleanSupplier spare,Runnable finish){
            if(closed)throw new IllegalStateException("Closed native chunk");
            try {
                int steps=0;
                while(next<count){
                    if(complete.test(next))next++;
                    if(next<count && (++steps>=8 || !spare.getAsBoolean()))return false;
                }
                closed=true;
                finish.run();
                return true;
            } catch(RuntimeException|Error failure){
                closed=true;
                throw failure;
            }
        }
    }

    private final ChunkAccess loaded;
    private final ChunkPos chunk;
    private final IslandPlacementRegion region;
    private final BoundingBox clip;
    private final RandomSource random;
    private final BlockPos pivot;
    private final StructureStart start;
    private final List<StructurePiece> pieces;
    private final Cursor cursor;
    private final KayraRun keep;

    NativeChunk(ChunkAccess loaded,IslandPlacementRegion region,BoundingBox clip,
                StructureStart start,long seed,KayraRun keep){
        this.loaded=loaded;
        this.chunk=loaded.getPos();
        this.region=region;
        this.clip=clip;
        this.start=start;
        this.keep=keep;
        random=RandomSource.create(seed^chunk.toLong());
        var all=start.getPieces();
        var root=all.get(0).getBoundingBox();
        var center=root.getCenter();
        pivot=new BlockPos(center.getX(),root.minY(),center.getZ());
        pieces=all.stream().filter(piece->piece.getBoundingBox().intersects(clip)).toList();
        cursor=new Cursor(pieces.size());
    }
    boolean advance(ServerLevel world,ChunkAccess current,long deadline){
        if(current!=loaded)throw new IllegalStateException("Lost the pinned placement chunk");
        var structures=world.structureManager();
        var generator=world.getChunkSource().getGenerator();
        return cursor.run(i->{
            var piece=pieces.get(i);
            if(keep!=null && piece==start.getPieces().get(0)
                    && keep.prefix(region,clip,pivot,random,chunk))return false;
            piece.postProcess(region,structures,generator,random,clip,chunk,pivot);
            return true;
        },()->System.nanoTime()-deadline<0,()->start.getStructure().afterPlace(
                region,structures,generator,random,clip,chunk,new PiecesContainer(start.getPieces())));
    }
}
