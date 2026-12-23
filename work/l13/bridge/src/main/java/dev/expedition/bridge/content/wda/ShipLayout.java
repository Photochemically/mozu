package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.domain.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;

/** Authenticate the native graph, including the link chosen by WDA at each socket. Never rebuild the hull. */
public final class ShipLayout implements PerimeterLayout {
    private static final JsonObject DATA=read();
    private static JsonObject read(){
        try(var in=new InputStreamReader(Objects.requireNonNull(ShipLayout.class.getResourceAsStream("/fleet-v4.json")),StandardCharsets.UTF_8)){
            var data=JsonParser.parseReader(in).getAsJsonObject();
            if(data.getAsJsonObject("pins").size()!=35 || data.getAsJsonObject("maps").size()!=3)
                throw new IllegalArgumentException("Incomplete ship pins");
            return data;
        }catch(IOException ex){throw new UncheckedIOException(ex);}
    }
    public static void validate(ResourceManager manager,FleetSite only){
        for(var pin:DATA.getAsJsonObject("pins").entrySet()){
            var key=ResourceLocation.parse(pin.getKey());
            if(only!=null&&!key.getPath().contains(only.target.substring(only.target.indexOf(':')+1)))continue;
            try(var in=manager.getResourceOrThrow(key).open()){
                var bytes=in.readNBytes(1<<20);
                if(in.read()!=-1||!BicResources.matches(bytes,pin.getValue().getAsString()))
                    throw new IllegalArgumentException("Ship resource changed: "+key);
            }catch(IOException ex){throw new UncheckedIOException("Missing ship resource "+key,ex);}
        }
    }

    private record Station(BlockPos local,String type,boolean cage,boolean commander){}
    private final FleetSite site;
    private final BlockPos origin;
    private final Rotation facing;
    private final List<Station> stations;
    private ShipLayout(FleetSite site,BlockPos origin,Rotation facing,List<Station> stations){
        this.site=site;this.origin=origin;this.facing=facing;this.stations=List.copyOf(stations);
    }
    private BlockPos world(BlockPos local){return local.rotate(facing).offset(origin);}
    private static BlockPos pos(JsonArray row){return new BlockPos(row.get(0).getAsInt(),row.get(1).getAsInt(),row.get(2).getAsInt());}
    private static JsonObject map(FleetSite site){return DATA.getAsJsonObject("maps").getAsJsonObject(site.target);}
    static ShipLayout inspect(FleetSite site,List<WdaTemplatePiece> pieces,WdaStructurePlanner.Environment env){
        var e=site.environment();
        if(site==FleetSite.LOOKOUT||!env.equals(new WdaStructurePlanner.Environment(e.firstFreeY(),e.padding(),e.rim(),
                e.foundationDepth(),e.surface(),e.waterDepth(),true)))throw new IllegalArgumentException("Invalid ship environment");
        String base=site.target+"/"+site.target.substring(site.target.indexOf(':')+1)+"_part_";
        var root=pieces.stream().filter(p->p.id().equals(base+"0")).findFirst()
                .orElseThrow(()->new IllegalArgumentException("Missing original hull half 0 of "+site.target));
        if(root.origin().getY()+1!=env.firstFreeY())throw new IllegalArgumentException("Ship off waterline");
        var frame=new ShipLayout(site,root.origin(),root.rotation(),List.of());
        var slots=new LinkedHashMap<BlockPos,JsonArray>();
        var pins=map(site);
        for(var raw:pins.getAsJsonArray("joints")){
            var row=raw.getAsJsonArray();
            if(slots.put(frame.world(pos(row)),row)!=null)throw new IllegalArgumentException("Duplicate ship socket");
        }
        var halves=new HashSet<String>();
        var placed=new HashMap<BlockPos,Station>();
        for(var piece:pieces){
            if(piece.terrainMatching())throw new IllegalArgumentException("Non-rigid hull");
            if(piece.id().equals(base+"0")||piece.id().equals(base+"1")){
                boolean left=piece.id().equals(base+"0");
                piece.requireFrame(frame.world(new BlockPos(left?0:32,0,0)),frame.facing,left?32:31,48,31);
                if(!halves.add(piece.id()))throw new IllegalArgumentException("Duplicate hull half");
            }else{
                var child=pins.getAsJsonObject("children").getAsJsonObject(piece.id());
                var slot=slots.get(piece.origin());
                if(child==null||slot==null||!child.get("socket").equals(slot.get(3)))
                    throw new IllegalArgumentException("Wrong native ship attachment "+piece.id());
                boolean cage=child.get("cage").getAsBoolean();
                piece.requireFrame(piece.origin(),piece.rotation(),1,cage?2:3,1);
                var station=new Station(pos(slot),child.get("type").getAsString(),cage,
                        piece.id().endsWith("_captain_0")||piece.id().endsWith("_evoker_0"));
                if(placed.put(piece.origin(),station)!=null)throw new IllegalArgumentException("Repeated ship attachment");
            }
        }
        if(halves.size()!=2||placed.size()!=slots.size())
            throw new IllegalArgumentException("Incomplete ship, halves="+halves.size()+", attachments="+placed.size()+"/"+slots.size());
        // Use template order rather than assembly order. Alternate sides on the lower tiers.
        var all=slots.keySet().stream().map(placed::get).toList();
        return new ShipLayout(site,frame.origin,frame.facing,all);
    }
    @Override public ShipLayout move(int x,int y,int z){return new ShipLayout(site,origin.offset(x,y,z),facing,stations);}
    List<BicLayout.Spawn> crew(int tier){
        var port=new ArrayDeque<Station>();
        var starboard=new ArrayDeque<Station>();
        var result=new ArrayList<BicLayout.Spawn>();
        for(var station:stations)if(!station.cage()){
            if(station.commander()){
                if(tier>=4)result.add(new BicLayout.Spawn(world(station.local()).above(),station.type()));
            }else (station.local().getX()<32?port:starboard).addLast(station);
        }
        while(result.size()<site.natives(tier)){
            var next=result.size()%2==0?port:starboard;
            if(next.isEmpty())next=port.isEmpty()?starboard:port;
            var station=next.removeFirst();
            result.add(new BicLayout.Spawn(world(station.local()).above(),station.type()));
        }
        return List.copyOf(result);
    }
    // The native entity child is one above the joint, and its feet are another block up.
    // Both officer sockets have a low slab at joint + 3 in the hull. Preserve the native
    // entity, loot and X/Z, but settle on the joint before the first tick, even if the
    // captain's child cleared the ceiling. No reliance on falling through a collision.
    BlockPos officerDeck(BicLayout.Spawn spawn){
        for(var s:stations)if(s.commander()&&s.type().equals(spawn.id())
                &&world(s.local()).above().equals(spawn.feet()))return spawn.feet().below(2);
        return null;
    }
    void settleOfficer(ServerLevel level,BicLayout.Spawn spawn,Entity entity){
        var deck=officerDeck(spawn);
        if(deck==null)return;
        var support=level.getBlockState(deck.below());
        if(!support.is(site==FleetSite.PIRATE?Blocks.CHEST:Blocks.JUNGLE_PLANKS)
                ||!level.getBlockState(deck).isAir()||!level.getBlockState(deck.above()).isAir())
            throw new IllegalStateException("Obstructed officer berth at "+deck);
        entity.setPos(entity.getX(),deck.getY(),entity.getZ());
    }
    Map<BlockPos,String> cages(){
        var result=new HashMap<BlockPos,String>();
        for(var s:stations)if(s.cage())result.put(world(s.local()),s.type());
        return Map.copyOf(result);
    }
    @Override public BooleanSupplier survey(ServerLevel level,IslandPlan island,int exits){
        var boxes=map(site).getAsJsonArray("boxes").iterator();
        var salvage=map(site).getAsJsonArray("salvage").iterator();
        if(exits!=site.exits()||!island.hasTerrain())throw new IllegalArgumentException("Unaudited boarding island");
        return ()->{
            if(salvage.hasNext()){
                var block=salvage.next().getAsJsonArray();
                var at=world(pos(block));
                if(!level.hasChunkAt(at)||!BuiltInRegistries.BLOCK.getKey(level.getBlockState(at).getBlock())
                        .toString().equals(block.get(3).getAsString()))
                    throw new IllegalStateException("Missing ship salvage at "+at);
                return false;
            }
            if(!boxes.hasNext())return true;
            var row=boxes.next().getAsJsonArray();
            var p=world(pos(row));
            if(!level.hasChunkAt(p)||!BuiltInRegistries.BLOCK.getKey(level.getBlockState(p).getBlock()).toString().equals(row.get(3).getAsString())
                    ||!(level.getBlockEntity(p) instanceof RandomizableContainerBlockEntity box)
                    ||!row.get(4).getAsString().equals(box.saveWithoutMetadata().getString("LootTable")))
                throw new IllegalStateException("Missing or changed original ship container at "+p);
            return false;
        };
    }
}
