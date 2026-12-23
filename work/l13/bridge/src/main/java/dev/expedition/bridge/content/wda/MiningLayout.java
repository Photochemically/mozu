package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.domain.*;
import net.minecraft.core.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.block.Rotation;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** A survey of the native result, including optional child cages. Never synthesizes a missing branch. */
public final class MiningLayout {
    private static final JsonObject DATA=read();
    private static JsonObject read(){
        try(var r=new InputStreamReader(Objects.requireNonNull(MiningLayout.class.getResourceAsStream(
                "/mining-v7.json")),StandardCharsets.UTF_8)){
            var data=JsonParser.parseReader(r).getAsJsonObject();
            if(data.getAsJsonObject("pins").size()!=11||data.getAsJsonObject("parts").size()!=8)
                throw new IllegalArgumentException("Invalid mining manifest");
            return data;
        }catch(IOException ex){throw new UncheckedIOException(ex);}
    }
    public static void validate(ResourceManager manager){
        for(var pin:DATA.getAsJsonObject("pins").entrySet()){
            var key=ResourceLocation.parse(pin.getKey());
            try(var in=manager.getResourceOrThrow(key).open()){
                var bytes=in.readNBytes(1<<20);
                if(in.read()!=-1||!BicResources.matches(bytes,pin.getValue().getAsString()))
                    throw new IllegalArgumentException("Changed mining resource "+key);
            }catch(IOException ex){throw new UncheckedIOException("Missing mining resource "+key,ex);}
        }
    }
    record Feature(BlockPos pos,String kind,String shape,Rotation rotation){
        boolean rail(){return kind.equals("rail")||kind.equals("powered_rail");}
    }
    record Pad(BlockPos pos,Direction towards){
        BlockPos track(){return pos.relative(towards,2);}
        Pad move(int x,int y,int z){return new Pad(pos.offset(x,y,z),towards);}
    }
    record Stop(Pad gate,Pad berth){}
    final List<Stop> stops;
    final List<Feature> features;
    final MiningReceipt receipt;
    private MiningLayout(List<Stop> stops,List<Feature> features,MiningReceipt receipt){
        this.stops=List.copyOf(stops);this.features=List.copyOf(features);this.receipt=receipt;
    }
    private static BlockPos vector(JsonArray a){
        return new BlockPos(a.get(0).getAsInt(),a.get(1).getAsInt(),a.get(2).getAsInt());
    }
    private static BlockPos at(JsonArray coords,WdaTemplatePiece p){
        return vector(coords).rotate(p.rotation()).offset(p.origin());
    }
    static MiningLayout inspect(List<WdaTemplatePiece> pieces,WdaStructurePlanner.Environment env){
        var e=MiningSite.ENV;
        if(!env.equals(new WdaStructurePlanner.Environment(e.firstFreeY(),e.padding(),e.rim(),e.foundationDepth(),
                e.surface(),0,false,e.entryMode()))||pieces.isEmpty()||pieces.size()>192)
            throw new IllegalArgumentException("Invalid mining environment");
        var features=new ArrayList<Feature>();
        var stops=new ArrayList<Stop>();
        var occupied=new HashSet<BlockPos>();
        var rail=new HashSet<BlockPos>();
        var counts=new HashMap<String,Integer>();
        int straight=0,triple=0,turn=0,descent=0,cages=0;
        for(var p:pieces){
            var def=DATA.getAsJsonObject("parts").getAsJsonObject(p.id());
            if(def==null||p.terrainMatching())throw new IllegalArgumentException("Unreviewed mine piece "+p.id());
            var size=vector(def.getAsJsonArray("size"));
            p.requireFrame(p.origin(),p.rotation(),size.getX(),size.getY(),size.getZ());
            if(def.has("platform")){
                String id=p.id().substring(p.id().lastIndexOf('/')+1);
                boolean fork=id.equals("mining_system_triple_0");
                switch(id){
                    case "mining_system_straight_0" -> straight++;
                    case "mining_system_triple_0" -> triple++;
                    case "mining_system_turn_0" -> turn++;
                    case "mining_system_descent_0" -> descent++;
                    default -> throw new IllegalArgumentException("Unknown mining passage");
                }
                var pads=def.getAsJsonArray("platform");
                stops.add(new Stop(new Pad(at(pads.get(0).getAsJsonArray(),p),p.rotation().rotate(fork?Direction.WEST:Direction.SOUTH)),
                        new Pad(at(pads.get(1).getAsJsonArray(),p),p.rotation().rotate(fork?Direction.WEST:Direction.NORTH))));
            }else{
                if(stops.isEmpty())throw new IllegalArgumentException("Mine cannot start at a cage");
                cages++;
            }
            for(var raw:def.getAsJsonArray("sites")){
                var a=raw.getAsJsonArray();
                var site=new Feature(at(a,p),a.get(3).getAsString(),a.size()==5?a.get(4).getAsString():"",p.rotation());
                if(!occupied.add(site.pos))throw new IllegalArgumentException("Overlap in mining assembly");
                if(site.rail())rail.add(site.pos);
                counts.merge(site.kind,1,Integer::sum);
                features.add(site);
            }
        }
        var receipt=new MiningReceipt(straight,triple,turn,descent,cages);
        for(var goal:Map.of("cage",cages,"barrel",receipt.barrels(),"chest",descent,"iron_ore",receipt.iron(),
                "coal_ore",receipt.coal(),"rail",receipt.plain(),"powered_rail",receipt.powered(),"bubble_base",turn*2,
                "magma_block",turn*171+descent*151).entrySet())
            if(!goal.getValue().equals(counts.getOrDefault(goal.getKey(),0)))
                throw new IllegalArgumentException("Mine survey mismatch "+goal.getKey());
        for(var stop:stops)for(var pad:List.of(stop.gate,stop.berth)){
            if(!rail.contains(pad.track())||occupied.contains(pad.pos)||occupied.contains(pad.pos.relative(pad.towards)))
                throw new IllegalArgumentException("Missing connection to mining station "+pad.pos);
        }
        return new MiningLayout(stops,features,receipt);
    }
    MiningLayout move(int x,int y,int z){
        return new MiningLayout(stops.stream().map(s->new Stop(s.gate.move(x,y,z),s.berth.move(x,y,z))).toList(),
                features.stream().map(f->new Feature(f.pos.offset(x,y,z),f.kind,f.shape,f.rotation)).toList(),receipt);
    }
}
