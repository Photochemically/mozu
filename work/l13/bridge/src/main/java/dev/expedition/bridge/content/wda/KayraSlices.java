package dev.expedition.bridge.content.wda;

import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.levelgen.structure.templatesystem.*;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;

/** One original palette, in original placement order, bucketed for this reservation only.
 * No terrain-matching, mirrored, random processor or unrelated world placement is eligible. */
public final class KayraSlices {
    static final int SIZE=1_236_233;
    public interface Source { List<StructureBlockInfo> expedition$keepPalette(); }
    private final it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<List<StructureBlockInfo>> buckets=
            new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>(144);
    private List<StructureBlockInfo> source;
    private int indexed, batches, repaired;
    private long nanos,peak;
    private static final BlockPos SENSOR=new BlockPos(94,40,93);

    static net.minecraft.nbt.CompoundTag sensor(net.minecraft.nbt.CompoundTag tag){
        if(!"minecraft:sculk_sensor".equals(tag.getString("id"))||!tag.contains("listener",10))return tag;
        var listener=tag.getCompound("listener");
        // The pinned 1.19 template serialized a pending vibration in the author's world.
        // Keep modern selectors and every other field; never touch the manager's NBT.
        if(listener.contains("selector")||listener.getInt("range")!=8||listener.getInt("event_delay")!=0
                ||!"minecraft:block".equals(listener.getCompound("source").getString("type"))
                ||!Arrays.equals(listener.getCompound("source").getIntArray("pos"),new int[]{-242,-20,603}))return tag;
        var copy=tag.copy();
        copy.remove("listener");
        return copy;
    }
    void bind(BlockPos origin,Rotation turn,List<StructureBlockInfo> blocks){
        if(source!=null||blocks.size()!=SIZE)throw new IllegalStateException("Changed keep palette");
        base=origin.immutable();rotation=turn;source=blocks;
    }
    boolean ready(){return source!=null&&indexed==source.size();}
    void describe(com.google.gson.JsonObject view){
        view.addProperty("dryPrefixes",prefixes);
        view.addProperty("dryBlocks",prefixBlocks);
        view.addProperty("indexBatches",batches);
        view.addProperty("indexMilliseconds",nanos/1e6);
        view.addProperty("indexPeakMilliseconds",peak/1e6);
        view.addProperty("legacyListenerRepairs",repaired);
    }
    // One bounded prefix per solid step. Finish the tail before any native writes.
    void advance(int count,long deadline){
        if(count<1||source==null)throw new IllegalStateException("Invalid keep scan");
        if(ready())return;
        long start=System.nanoTime();
        int end=indexed+Math.min(count,source.size()-indexed);
        for(int i=0;indexed<end;i++){
            if(i!=0&&(i&255)==0 && System.nanoTime()-deadline>=0)break;
            var info=source.get(indexed++);
            var pos=info.pos().rotate(rotation);
            long key=ChunkPos.asLong((pos.getX()+base.getX())>>4,(pos.getZ()+base.getZ())>>4);
            if(info.nbt()!=null){
                var payload=payloads.get(info.pos());
                if(payload!=null){
                    if(!inspected.add(info.pos()))throw new IllegalStateException("Duplicate keep trap");
                    info=new StructureBlockInfo(info.pos(),info.state(),limit(info.nbt(),payload,tier));
                }else if(SENSOR.equals(info.pos())){
                    var fixed=sensor(info.nbt());
                    if(fixed!=info.nbt()){
                        repaired++;
                        info=new StructureBlockInfo(info.pos(),info.state(),fixed);
                    }
                }
            }
            var part=buckets.get(key);
            if(part==null){part=new ArrayList<>(1024);buckets.put(key,part);}
            part.add(info);
        }
        long duration=System.nanoTime()-start;
        nanos+=duration;peak=Math.max(peak,duration);batches++;
    }
    private final Set<Long> consumed=new HashSet<>();
    private BlockPos base;
    private Rotation rotation;
    private int supplied,prefixes,prefixBlocks;
    private List<StructureBlockInfo> partial;
    private long partialKey;
    private boolean claimed;
    static int dryRun(int remaining,java.util.function.IntPredicate dry){
        if(remaining<=4096)return 0;
        int n=0;
        while(n<3072&&dry.test(n))n++;
        return n<1024?0:n;
    }
    boolean prefix(long key,java.util.function.BooleanSupplier place){
        return prefix(key,block->{
            var state=block.state();
            return block.nbt()==null&&!state.hasBlockEntity()&&state.getFluidState().isEmpty()
                    &&!(state.getBlock() instanceof LiquidBlockContainer)
                    &&!state.is(Blocks.JIGSAW)&&!state.is(Blocks.STRUCTURE_BLOCK)&&!state.is(Blocks.STRUCTURE_VOID);
        },place);
    }
    boolean prefix(long key,java.util.function.Predicate<StructureBlockInfo> dry,java.util.function.BooleanSupplier place){
        if(!ready()||partial!=null||consumed.contains(key))throw new IllegalStateException("Invalid keep prefix");
        var part=buckets.get(key);
        if(part==null)return false;
        int size=dryRun(part.size(),i->dry.test(part.get(i)));
        if(size==0)return false;
        partialKey=key;
        partial=part.subList(0,size);
        claimed=false;
        try {
            if(!place.getAsBoolean()||!claimed)throw new IllegalStateException("Native keep prefix was not consumed");
            buckets.put(key,part.subList(size,part.size()));
            supplied+=size;
            prefixBlocks+=size;
            prefixes++;
            return true;
        } finally { partial=null; }
    }
    private final Map<BlockPos,KayraLayout.Payload> payloads;
    private final Set<BlockPos> inspected=new HashSet<>();
    private final int tier;
    KayraSlices(Map<BlockPos,KayraLayout.Payload> payloads,int tier){
        this.payloads=Map.copyOf(payloads);this.tier=tier;
    }
    // Copy before truncating. A cached template is also used by other worlds and other tiers.
    static net.minecraft.nbt.CompoundTag limit(net.minecraft.nbt.CompoundTag original,KayraLayout.Payload payload,int tier){
        var source=original.getList("Items",10);
        var seen=new BitSet();
        if(source.size()!=payload.potions().size())throw new IllegalArgumentException("Changed keep trap");
        for(int i=0;i<source.size();i++){
            var item=source.getCompound(i);
            int slot=Byte.toUnsignedInt(item.getByte("Slot"));
            if(slot>=source.size()||seen.get(slot)||!item.getString("id").equals("minecraft:splash_potion")
                    ||item.getByte("Count")!=1||!payload.potions().get(slot).equals(item.getCompound("tag").getString("Potion")))
                throw new IllegalArgumentException("Unexpected keep trap inventory");
            seen.set(slot);
        }
        var copy=original.copy();
        var items=copy.getList("Items",10);
        int limit=dev.expedition.bridge.domain.KayraSite.potionLimit(tier,payload.barrel());
        items.removeIf(tag->((net.minecraft.nbt.CompoundTag)tag).getByte("Slot")>=limit);
        return copy;
    }
    public static List<StructureBlockInfo> pick(ServerLevelAccessor region,BlockPos origin,
            StructurePlaceSettings settings,List<StructureBlockInfo> blocks){
        if(!(region instanceof IslandPlacementRegion area))return blocks;
        if(area.aviarySlices!=null)return area.aviarySlices.pick(origin,settings,blocks);
        if(area.kayraSlices==null||blocks.size()!=SIZE)return blocks;
        var clip=settings.getBoundingBox();
        if(clip==null||clip.getXSpan()!=16||clip.getZSpan()!=16||(clip.minX()&15)!=0||(clip.minZ()&15)!=0
                ||settings.getMirror()!=Mirror.NONE||!settings.getRotationPivot().equals(BlockPos.ZERO))
            throw new IllegalStateException("Unexpected keep clipping frame");
        return area.kayraSlices.take(origin,settings.getRotation(),blocks,ChunkPos.asLong(clip.minX()>>4,clip.minZ()>>4));
    }
    List<StructureBlockInfo> take(BlockPos origin,Rotation turn,List<StructureBlockInfo> blocks,long chunk){
        if(!ready()||source!=blocks)throw new IllegalStateException("Unprepared or replaced keep palette");
        if(partial!=null){
            if(claimed||chunk!=partialKey||!origin.equals(base)||rotation!=turn)
                throw new IllegalStateException("Misrouted or duplicate keep prefix");
            claimed=true;
            return partial;
        }
        if(!origin.equals(base)||rotation!=turn||!consumed.add(chunk))
            throw new IllegalStateException("Unexpected repeat or relocated keep slice");
        var part=buckets.remove(chunk);
        if(part==null)return List.of();
        supplied+=part.size();
        return part;
    }
    int verify(){
        if(supplied!=SIZE||!buckets.isEmpty()||!inspected.equals(payloads.keySet()))throw new IllegalStateException("Incomplete native keep palette");
        return consumed.size();
    }
}
