package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.domain.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.block.Rotation;

/** Pins the source, never an assembly. Native depth, intersection checks, pool weights and order survive. */
public final class FoundryLayout {
    private static final String START="dungeons_arise:foundry/foundry_crossing_start_0";
    private static final JsonObject DATA=read();
    private static JsonObject read(){
        try(var in=new InputStreamReader(Objects.requireNonNull(FoundryLayout.class.getResourceAsStream(
                "/foundry-v6.json")),StandardCharsets.UTF_8)){
            var data=JsonParser.parseReader(in).getAsJsonObject();
            if(data.getAsJsonObject("pins").size()!=55||data.getAsJsonObject("parts").size()!=47)
                throw new IllegalArgumentException("Incomplete foundry pins");
            return data;
        }catch(IOException ex){throw new UncheckedIOException(ex);}
    }
    public static void validate(ResourceManager manager){
        for(var pin:DATA.getAsJsonObject("pins").entrySet()){
            var key=ResourceLocation.parse(pin.getKey());
            try(var in=manager.getResourceOrThrow(key).open()){
                var bytes=in.readNBytes(1<<20);
                if(in.read()!=-1||!BicResources.matches(bytes,pin.getValue().getAsString()))
                    throw new IllegalArgumentException("Changed foundry resource "+key);
            }catch(IOException ex){throw new UncheckedIOException("Missing foundry resource "+key,ex);}
        }
        var base="dungeons_arise:worldgen/template_pool/underworld/foundry/foundry_corridor_";
        var expected=pool(manager,base+"deco.json");
        expected.addProperty("name","dungeons_arise:underworld/foundry/foundry_corridor_gears");
        if(!expected.equals(pool(manager,base+"gears.json")))throw new IllegalArgumentException("Foundry gear alias changed");
    }
    private static JsonObject pool(ResourceManager manager,String path){
        try(var reader=manager.getResourceOrThrow(ResourceLocation.parse(path)).openAsReader()){
            return JsonParser.parseReader(reader).getAsJsonObject();
        }catch(IOException ex){throw new UncheckedIOException(ex);}
    }
    record Feature(BlockPos pos,String kind,String id){}
    final BlockPos origin;
    final Rotation rotation;
    final List<Feature> features;
    final FoundryBudget.Stock stock;
    final Map<String,Integer> roots;
    private FoundryLayout(BlockPos origin,Rotation rotation,List<Feature> features,FoundryBudget.Stock stock){
        this.origin=origin;this.rotation=rotation;this.features=List.copyOf(features);
        this.stock=Objects.requireNonNull(stock);
        var counts=new TreeMap<String,Integer>();
        for(var f:features)if(f.kind.equals("box"))counts.merge(f.id,1,Integer::sum);
        roots=Map.copyOf(counts);
    }
    static FoundryLayout inspect(List<WdaTemplatePiece> pieces,WdaStructurePlanner.Environment env){
        var e=FoundrySite.ENV;
        if(!env.equals(new WdaStructurePlanner.Environment(e.firstFreeY(),e.padding(),e.rim(),e.foundationDepth(),
                e.surface(),0,false,e.entryMode()))||pieces.isEmpty()||pieces.size()>16384)
            throw new IllegalArgumentException("Invalid foundry plan");
        var root=pieces.get(0);
        var features=new ArrayList<Feature>();
        var occupied=new HashSet<BlockPos>();
        boolean corridor=false,stair=false;
        for(int i=0;i<pieces.size();i++){
            var p=pieces.get(i);
            var def=DATA.getAsJsonObject("parts").getAsJsonObject(p.id());
            if(def==null||p.terrainMatching()||START.equals(p.id())!=(i==0))
                throw new IllegalArgumentException("Unexpected foundry piece "+p.id());
            var size=def.getAsJsonArray("size");
            p.requireFrame(p.origin(),p.rotation(),size.get(0).getAsInt(),size.get(1).getAsInt(),size.get(2).getAsInt());
            corridor|=p.id().contains("foundry_corridor_")&&p.bounds().width()==31&&p.bounds().depth()==31;
            stair|=p.id().endsWith("passage_0_stairway_exterior");
            for(var row:def.getAsJsonArray("sites")){
                var r=row.getAsJsonArray();
                var at=new BlockPos(r.get(0).getAsInt(),r.get(1).getAsInt(),r.get(2).getAsInt())
                        .rotate(p.rotation()).offset(p.origin());
                if(!occupied.add(at))throw new IllegalArgumentException("Overlapping foundry features");
                features.add(new Feature(at,r.get(3).getAsString(),r.get(4).getAsString()));
            }
        }
        if(!corridor||!stair)throw new IllegalArgumentException("Foundry lost an exploration deck");
        return new FoundryLayout(root.origin(),root.rotation(),features,
                FoundryStock.count(pieces.stream().map(WdaTemplatePiece::id).toList()));
    }
    BlockPos at(int x,int y,int z){return new BlockPos(x,y,z).rotate(rotation).offset(origin);}
    FoundryLayout move(int x,int y,int z){
        return new FoundryLayout(origin.offset(x,y,z),rotation,features.stream()
                .map(f->new Feature(f.pos.offset(x,y,z),f.kind,f.id)).toList(),stock);
    }
}
