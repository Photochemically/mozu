package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.domain.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import java.util.*;
import java.util.function.Function;

/** Follow a few loaded output positions from recorded pre-stocked hoppers. Never read a slot or simulate a transfer. */
final class HopperTrace {
    private HopperTrace() {}
    record Node(String id,Direction output,boolean enabled,int diamonds,boolean pending,int signal) {}
    static int diamonds(CompoundTag data) {
        if(data.contains("LootTable"))return -1;
        int count=0;
        for(Tag raw:data.getList("Items",Tag.TAG_COMPOUND)) {
            var item=(CompoundTag)raw;
            if("minecraft:diamond".equals(item.getString("id")) && item.contains("Count",Tag.TAG_BYTE))
                count+=Math.max(0,item.getByte("Count"));
        }
        return count;
    }
    static Node read(ServerLevel level,BlockPos p) {
        var chunk=level.getChunkSource().getChunkNow(p.getX()>>4,p.getZ()>>4);
        if(chunk==null)return null;
        var s=chunk.getBlockState(p);
        String id=BuiltInRegistries.BLOCK.getKey(s.getBlock()).toString();
        Direction facing=null;
        int count=-1,signal=-1;boolean active=false,pending=false;
        if(s.is(Blocks.HOPPER)) {
            facing=s.getValue(HopperBlock.FACING);active=s.getValue(HopperBlock.ENABLED);
        } else if(s.is(Blocks.COMPARATOR)) {
            facing=s.getValue(ComparatorBlock.FACING);
            if(chunk.getBlockEntity(p) instanceof ComparatorBlockEntity c)signal=c.getOutputSignal();
        }
        if(s.is(Blocks.HOPPER)||s.is(Blocks.DISPENSER)||s.is(Blocks.DROPPER)||s.is(Blocks.CHEST)
                ||s.is(Blocks.TRAPPED_CHEST)||s.is(Blocks.BARREL)) {
            if(chunk.getBlockEntity(p) instanceof RandomizableContainerBlockEntity b && !b.isRemoved()) {
                var data=b.saveWithoutMetadata();pending=data.contains("LootTable");count=diamonds(data);
            }
        }
        return new Node(id,facing,active,count,pending,signal);
    }
    static JsonObject at(BlockPos p) {
        var row=new JsonObject();
        row.addProperty("x",p.getX());row.addProperty("y",p.getY());row.addProperty("z",p.getZ());
        return row;
    }
    static JsonObject trace(BlockPos start,BlockBounds bounds,Function<BlockPos,Node> read) {
        var out=new JsonObject();var path=new JsonArray();var seen=new HashSet<BlockPos>();
        out.add("path",path);out.addProperty("stop","limit");
        var pos=start;
        for(int i=0;i<6;i++) {
            if(!inside(bounds,pos)){out.addProperty("stop","outside");break;}
            if(!seen.add(pos)){out.addProperty("stop","cycle");break;}
            var node=read.apply(pos);
            if(node==null){out.addProperty("stop","unloaded");break;}
            var row=at(pos);path.add(row);row.addProperty("id",node.id);
            row.addProperty("pendingTable",node.pending);
            if(node.diamonds>=0)row.addProperty("diamonds",node.diamonds);
            if(!node.id.equals("minecraft:hopper")){out.addProperty("stop",i==0?"changed":"target");break;}
            row.addProperty("enabled",node.enabled);
            row.addProperty("facing",node.output.getName());
            var readers=new JsonArray();var inputs=new JsonArray();
            int unknown=0;
            for(var d:Direction.values()) {
                var p=pos.relative(d);
                if(!inside(bounds,p)){unknown++;continue;}
                var other=read.apply(p);
                if(other==null){unknown++;continue;}
                if(other.id.equals("minecraft:comparator")&&other.output==d.getOpposite()) {
                    var reader=at(p);reader.addProperty("signal",other.signal);readers.add(reader);
                }
                if(other.id.equals("minecraft:hopper")&&other.output==d.getOpposite()) {
                    var input=at(p);input.addProperty("enabled",other.enabled);inputs.add(input);
                }
            }
            row.addProperty("unknownNeighbours",unknown);row.add("readers",readers);row.add("inputs",inputs);
            pos=pos.relative(node.output);
        }
        return out;
    }
    private static boolean inside(BlockBounds bounds,BlockPos p){return bounds.contains(p.getX(),p.getY(),p.getZ());}
    static void append(JsonObject loot,PortalRecord portal,ServerLevel level) {
        if(!loot.has("structureMaterials"))return;
        var starts=new LinkedHashSet<BlockPos>();
        for(var source:loot.getAsJsonObject("structureMaterials").getAsJsonArray("sources")) {
            var row=source.getAsJsonObject();
            if(row.get("origin").getAsString().equals("hopper"))
                starts.add(new BlockPos(row.get("x").getAsInt(),row.get("y").getAsInt(),row.get("z").getAsInt()));
        }
        if(starts.isEmpty())return;
        var traces=new JsonArray();
        for(var pos:starts) {
            if(traces.size()>=8)break;
            var row=trace(pos,portal.destination().bounds(),p->read(level,p));
            row.add("source",at(pos));traces.add(row);
        }
        loot.add("hopperPaths",traces);loot.addProperty("hopperPathsTruncated",traces.size()<starts.size());
    }
}
