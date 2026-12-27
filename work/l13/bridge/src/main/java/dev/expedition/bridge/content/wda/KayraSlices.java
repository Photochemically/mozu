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
    private final Map<Long,List<StructureBlockInfo>> buckets=new HashMap<>();
    private final Set<Long> consumed=new HashSet<>();
    private BlockPos base;
    private Rotation rotation;
    private int supplied;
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
        if(base==null){
            base=origin.immutable();rotation=turn;
            for(var info:blocks){
                var pos=info.pos().rotate(turn);
                long key=ChunkPos.asLong((pos.getX()+base.getX())>>4,(pos.getZ()+base.getZ())>>4);
                var payload=info.nbt()==null?null:payloads.get(info.pos());
                if(payload!=null){
                    if(!inspected.add(info.pos()))throw new IllegalStateException("Duplicate keep trap");
                    info=new StructureBlockInfo(info.pos(),info.state(),limit(info.nbt(),payload,tier));
                }
                buckets.computeIfAbsent(key,k->new ArrayList<>()).add(info);
            }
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
