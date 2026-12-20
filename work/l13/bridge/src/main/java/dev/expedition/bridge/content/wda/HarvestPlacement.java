package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.HarvestBudget;
import dev.expedition.bridge.domain.HarvestBudget.Kind;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import java.util.*;
import java.util.function.*;

/** Transient placement work only. The persisted receipt is never replayed against a live world. */
final class HarvestPlacement {
    private static final class Palette {
        static final Map<Block,Kind> SOURCES=new IdentityHashMap<>();
        static final EnumMap<Kind,Block> FILL=new EnumMap<>(Kind.class);
        static {
            for(var k:Kind.values()) {
                Block source=MaterialCapture.Palette.block(k.id);
                if(SOURCES.put(source,k)!=null || MaterialCapture.Palette.SOURCES.containsKey(source))
                    throw new IllegalStateException("Duplicate harvest source "+k.id);
                if(!k.watch())FILL.put(k,MaterialCapture.Palette.block(k.replacement));
            }
            for(Block b:FILL.values())if(SOURCES.containsKey(b) || MaterialCapture.Palette.SOURCES.containsKey(b))
                throw new IllegalStateException("Recursive harvest replacement");
        }
    }
    static Kind kind(Block block){return Palette.SOURCES.get(block);}
    record Check(long pos,Kind kind,boolean keep) {}
    private final Map<Kind,LongArrayList> observed=new EnumMap<>(Kind.class);
    private final TreeMap<Long,Deque<Check>> pending=new TreeMap<>();
    private int count,remaining;
    private boolean planned;

    void accept(BlockPos pos,Kind k) {
        if(planned || ++count>HarvestBudget.MAX_SOURCES || !BlockPos.of(pos.asLong()).equals(pos))
            throw new IllegalArgumentException("Invalid harvest source "+pos);
        observed.computeIfAbsent(k,ignored->new LongArrayList()).add(pos.asLong());
    }
    Map<Kind,long[]> positions() {
        var out=new EnumMap<Kind,long[]>(Kind.class);
        observed.forEach((k,ids)->out.put(k,ids.toLongArray()));
        return out;
    }
    void plan(HarvestReceipt receipt,boolean settle) {
        if(planned || receipt==null || receipt.allocation().count()!=count)
            throw new IllegalStateException("Harvest index does not match receipt");
        for(var group:receipt.allocation().shares()) {
            if(group.settle()!=(settle && !group.kind().watch()))throw new IllegalStateException("Harvest mode changed");
            if(!group.settle())continue;
            for(int i=0;i<group.sources();i++) {
                long pos=receipt.at(group,i);
                long key=ChunkPos.asLong(BlockPos.of(pos));
                pending.computeIfAbsent(key,ignored->new ArrayDeque<>()).add(new Check(pos,group.kind(),group.keep(i)));
                remaining++;
            }
        }
        observed.clear();
        planned=true;
    }
    boolean done(){return planned && remaining==0 && pending.isEmpty();}
    int remaining(){return remaining;}

    // One chunk per invocation. A slow first operation still makes forward progress.
    void step(ServerLevel world,int maxBlocks,long started,long budgetNanos) {
        advance((key,batch)->{
            var chunk=world.getChunk(ChunkPos.getX(key),ChunkPos.getZ(key));
            drain(batch,maxBlocks,()->System.nanoTime()-started>=budgetNanos,
                p->kind(chunk.getBlockState(BlockPos.of(p)).getBlock()),
                row->world.setBlock(BlockPos.of(row.pos),Palette.FILL.get(row.kind).defaultBlockState(),
                        Block.UPDATE_CLIENTS|Block.UPDATE_KNOWN_SHAPE),
                row->chunk.getBlockState(BlockPos.of(row.pos)).is(Palette.FILL.get(row.kind)));
        });
    }
    void advance(BiConsumer<Long,Deque<Check>> work) {
        if(!planned || pending.isEmpty())throw new IllegalStateException("Invalid harvest step");
        var first=pending.firstEntry();
        var batch=first.getValue();
        int before=batch.size();
        work.accept(first.getKey(),batch);
        if(batch.size()>=before)throw new IllegalStateException("Harvest cursor stalled");
        remaining-=before-batch.size();
        if(batch.isEmpty())pending.pollFirstEntry();
    }
    static void drain(Deque<Check> batch,int maxBlocks,BooleanSupplier expired,LongFunction<Kind> read,
                      Predicate<Check> write,Predicate<Check> confirmed) {
        for(int n=0;n<Math.min(maxBlocks,128) && !batch.isEmpty() && (n==0 || !expired.getAsBoolean());n++) {
            var row=batch.getFirst();
            if(read.apply(row.pos)!=row.kind)
                throw new IllegalStateException("Harvest source changed at "+BlockPos.of(row.pos));
            if(!row.keep && (!write.test(row) || !confirmed.test(row)))
                throw new IllegalStateException("Harvest replacement failed at "+BlockPos.of(row.pos));
            batch.removeFirst();
        }
    }
}
