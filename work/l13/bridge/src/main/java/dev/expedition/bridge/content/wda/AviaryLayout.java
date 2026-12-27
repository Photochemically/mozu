package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.domain.*;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.block.Rotation;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Fixed local frame, derived from paired sockets, including the transposed east and west pieces. */
public final class AviaryLayout {
    private static final String ROOT="dungeons_arise:aviary/aviary_part_13";
    private static final JsonObject DATA=load();
    private static JsonObject load(){
        try(var stream=Objects.requireNonNull(AviaryLayout.class.getResourceAsStream("/aviary-v8.json"));
            var reader=new InputStreamReader(stream,StandardCharsets.UTF_8)){
            return JsonParser.parseReader(reader).getAsJsonObject();
        }catch(IOException e){throw new UncheckedIOException(e);}
    }
    static List<ResourceLocation> bodyTemplates(){
        var pins=DATA.getAsJsonObject("pins");
        var keys=new ArrayList<ResourceLocation>(27);
        for(int i=0;i<27;i++){
            var path="aviary/aviary_part_"+i;
            if(!pins.has("dungeons_arise:structures/"+path+".nbt"))
                throw new IllegalArgumentException("Unpinned aviary part "+i);
            keys.add(ResourceLocation.parse("dungeons_arise:"+path));
        }
        return List.copyOf(keys);
    }
    public static void validate(ResourceManager manager){
        var pins=DATA.getAsJsonObject("pins");
        if(pins.size()!=39)throw new IllegalArgumentException("Invalid aviary survey");
        for(var pin:pins.entrySet()){
            var id=ResourceLocation.parse(pin.getKey());
            try(var in=manager.getResourceOrThrow(id).open()){
                var bytes=in.readNBytes(1<<20);
                if(in.read()!=-1||!BicResources.matches(bytes,pin.getValue().getAsString()))
                    throw new IllegalArgumentException("Changed aviary resource "+id);
            }catch(IOException e){throw new UncheckedIOException("Missing aviary resource "+id,e);}
        }
    }
    record Fixture(BlockPos pos,String kind,int count,String potion){}
    private final BlockPos base;
    final Rotation rotation;
    final List<Fixture> fixtures;
    final Set<BlockPos> crystals;
    final Map<BlockPos,BlockPos> paintingAnchors;
    final List<BlockPos> shelves;
    final Map<BlockPos,String> cages;
    private static BlockPos vec(JsonElement e){
        var a=e.getAsJsonArray();
        return new BlockPos(a.get(0).getAsInt(),a.get(1).getAsInt(),a.get(2).getAsInt());
    }
    BlockPos at(BlockPos p){return p.rotate(rotation).offset(base);}
    private AviaryLayout(BlockPos base,Rotation rotation,Map<BlockPos,String> variants){
        this.base=base;this.rotation=rotation;
        var list=new ArrayList<Fixture>();
        for(String name:List.of("boxes","special","sockets"))for(var e:DATA.getAsJsonArray(name)){
            var a=e.getAsJsonArray();
            list.add(new Fixture(at(vec(e)),a.get(3).getAsString(),a.size()==6?a.get(4).getAsInt():0,
                    a.size()==6?a.get(5).getAsString():""));
        }
        fixtures=List.copyOf(list);
        var nodes=new HashSet<BlockPos>();
        for(var e:DATA.getAsJsonArray("crystals"))nodes.add(at(vec(e)));
        crystals=Set.copyOf(nodes);
        // The placement clip tests blockPos, but Painting.moveTo floors the rotated canvas centre.
        // Undo that displacement, including the +1 for a rotated point on a block boundary.
        var anchors=new HashMap<BlockPos,BlockPos>();
        for(var p:DATA.getAsJsonArray("paintings")){
            var row=p.getAsJsonArray();
            double x=row.get(3).getAsDouble(),y=row.get(4).getAsDouble(),z=row.get(5).getAsDouble();
            var center=switch(rotation){
                case NONE -> BlockPos.containing(x,y,z);
                case CLOCKWISE_90 -> BlockPos.containing(1-z,y,x);
                case CLOCKWISE_180 -> BlockPos.containing(1-x,y,1-z);
                case COUNTERCLOCKWISE_90 -> BlockPos.containing(z,y,1-x);
            };
            anchors.put(center.offset(base),at(vec(p)));
        }
        if(anchors.size()!=16||new HashSet<>(anchors.values()).size()!=16)
            throw new IllegalArgumentException("Ambiguous aviary painting anchors");
        paintingAnchors=Map.copyOf(anchors);
        shelves=DATA.getAsJsonArray("shelves").asList().stream().map(e->at(vec(e))).toList();
        cages=Map.copyOf(variants);
        if(nodes.size()!=13||shelves.size()!=8||fixtures.size()!=78)
            throw new IllegalArgumentException("Invalid aviary inventory");
    }
    AviaryLayout move(int x,int y,int z){
        var moved=new HashMap<BlockPos,String>();
        cages.forEach((p,id)->moved.put(p.offset(x,y,z),id));
        return new AviaryLayout(base.offset(x,y,z),rotation,moved);
    }
    static AviaryLayout inspect(List<WdaTemplatePiece> pieces,WdaStructurePlanner.Environment env){
        var e=AviarySite.ENV;
        if(!env.equals(new WdaStructurePlanner.Environment(e.firstFreeY(),e.padding(),e.rim(),e.foundationDepth(),
                e.surface(),0,false,e.entryMode()))||pieces.size()!=63||!ROOT.equals(pieces.get(0).id()))
            throw new IllegalArgumentException("Incomplete aviary or changed environment");
        var root=pieces.get(0);var r=root.rotation();
        var base=root.origin().subtract(new BlockPos(48,32,48).rotate(r));
        var origins=DATA.getAsJsonObject("origins");
        var sockets=new HashMap<BlockPos,String>();
        for(var p:DATA.getAsJsonArray("sockets"))sockets.put(vec(p).rotate(r).offset(base),p.getAsJsonArray().get(3).getAsString());
        var seen=new HashSet<String>();
        var variants=new HashMap<BlockPos,String>();
        for(var p:pieces){
            if(p.terrainMatching())throw new IllegalArgumentException("Non-rigid aviary");
            if(origins.has(p.id())){
                if(!seen.add(p.id()))throw new IllegalArgumentException("Duplicate aviary piece");
                p.requireFrame(vec(origins.get(p.id())).rotate(r).offset(base),r,48,32,48);
            }else{
                var type=DATA.getAsJsonObject("cages").get(p.id());
                if(type==null||!type.getAsString().equals(sockets.remove(p.origin())))
                    throw new IllegalArgumentException("Misplaced aviary cage "+p.id());
                p.requireFrame(p.origin(),p.rotation(),1,2,1);
                variants.put(p.origin(),p.id());
            }
        }
        if(!sockets.isEmpty()||seen.size()!=27||variants.size()!=36)
            throw new IllegalArgumentException("Incomplete original aviary graph");
        return new AviaryLayout(base,r,variants);
    }
}
