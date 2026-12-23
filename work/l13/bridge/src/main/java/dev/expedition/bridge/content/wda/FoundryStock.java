package dev.expedition.bridge.content.wda;

import com.google.gson.JsonParser;
import dev.expedition.bridge.domain.FoundryBudget.Stock;
import net.minecraft.nbt.*;
import net.minecraft.resources.RegistryOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.structure.PoolElementStructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.level.levelgen.structure.pools.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Once per candidate start, never a volume search. No chunk requests, placement or block edits. */
final class FoundryStock {
    private static final Map<String,Stock> PIECES=load();
    private static Map<String,Stock> load(){
        var parts=new HashMap<String,Stock>();
        try(var in=new InputStreamReader(Objects.requireNonNull(FoundryStock.class.getResourceAsStream(
                "/b4/foundry-stock-v1.json")),StandardCharsets.UTF_8)){
            JsonParser.parseReader(in).getAsJsonObject().entrySet().forEach(e->{
                var a=e.getValue().getAsJsonArray();
                if(a.size()!=3)throw new IllegalStateException("Invalid foundry manifest");
                parts.put(e.getKey(),new Stock(a.get(0).getAsInt(),a.get(1).getAsInt(),a.get(2).getAsInt()));
            });
        }catch(IOException ex){throw new UncheckedIOException(ex);}
        if(parts.size()!=47)throw new IllegalStateException("Incomplete foundry manifest");
        return Map.copyOf(parts);
    }
    static Stock count(List<String> ids){
        if(ids.isEmpty()||ids.size()>16384)return null;
        int debris=0,blocks=0,ore=0;
        for(var id:ids){
            var s=PIECES.get(id);
            if(s==null)return null;
            debris+=s.debris();blocks+=s.goldBlocks();ore+=s.goldOre();
        }
        return new Stock(debris,blocks,ore);
    }
    static Stock inspect(ServerLevel level,StructureStart start){
        try{return read(level,start);}
        catch(RuntimeException unexpected){
            // A registry or codec change must not abort unloading an unrelated chunk.
            return null;
        }
    }
    private static Stock read(ServerLevel level,StructureStart start){
        if(start.getPieces().size()>16384)return null;
        var ops=RegistryOps.create(NbtOps.INSTANCE,level.registryAccess());
        var names=new ArrayList<String>();
        var cache=new IdentityHashMap<StructurePoolElement,String>();
        for(var part:start.getPieces()){
            if(!(part instanceof PoolElementStructurePiece p)||p.getElement().getClass()!=SinglePoolElement.class)return null;
            var element=p.getElement();
            var id=cache.get(element);
            if(id==null){
                var data=StructurePoolElement.CODEC.encodeStart(ops,element).result().orElse(null);
                if(!(data instanceof CompoundTag n)||!"minecraft:empty".equals(n.getString("processors")))return null;
                id=n.getString("location");
                cache.put(element,id);
            }
            names.add(id);
        }
        return count(names);
    }
}
