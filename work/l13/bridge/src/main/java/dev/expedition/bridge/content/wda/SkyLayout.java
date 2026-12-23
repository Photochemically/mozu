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

/** Preserve the native generator's root, facing and chosen sub-pieces. Never synthesize a missing hull. */
public final class SkyLayout {
    private static final JsonObject ALL=load();
    private static JsonObject load(){
        try(var stream=Objects.requireNonNull(SkyLayout.class.getResourceAsStream("/sky-v9.json"));
            var reader=new InputStreamReader(stream,StandardCharsets.UTF_8)){
            return JsonParser.parseReader(reader).getAsJsonObject();
        }catch(IOException ex){throw new UncheckedIOException(ex);}
    }
    public static void validate(ResourceManager manager,SkySite ship){
        var pins=ALL.getAsJsonObject(ship.name).getAsJsonObject("pins");
        if(pins.size()!=ship.resources)throw new IllegalArgumentException("Invalid airship survey");
        for(var entry:pins.entrySet()){
            var key=ResourceLocation.parse(entry.getKey());
            try(var in=manager.getResourceOrThrow(key).open()){
                var bytes=in.readNBytes(1<<20);
                if(in.read()!=-1||!BicResources.matches(bytes,entry.getValue().getAsString()))
                    throw new IllegalArgumentException("Changed airship resource "+key);
            }catch(IOException ex){throw new UncheckedIOException("Missing airship resource "+key,ex);}
        }
    }
    static String pool(SkySite ship){return ALL.getAsJsonObject(ship.name).get("start").getAsString();}
    static boolean legacy(String template){
        return switch(template){
            case "dungeons_arise:heavenly_challenger/heavenly_challenger_skeleton_theater_2",
                 "dungeons_arise:heavenly_challenger/heavenly_challenger_skeleton_theater_3_main",
                 "dungeons_arise:heavenly_challenger/heavenly_challenger_hoglin_rider_0" -> true;
            default -> false;
        };
    }
    record Cell(BlockPos pos,String role){}
    record Box(BlockPos pos,String table,String block,String half){}
    record Cage(BlockPos pos,String mob,String rider){}
    final SkySite ship;
    final Rotation rotation;
    final String root;
    private final BlockPos origin;
    private final Map<BlockPos,String> picks;
    final List<Cell> cells=new ArrayList<>();
    final List<BlockPos> doors=new ArrayList<>(),actors=new ArrayList<>();
    final List<Cage> cages=new ArrayList<>();
    final Map<BlockPos,Box> boxes=new LinkedHashMap<>();
    final Set<BlockPos> protectedBoxes=new HashSet<>();
    final Map<String,List<BlockPos>> stock=new LinkedHashMap<>();
    private static BlockPos vec(JsonElement e){
        var a=e.getAsJsonArray();
        return new BlockPos(a.get(0).getAsInt(),a.get(1).getAsInt(),a.get(2).getAsInt());
    }
    private BlockPos at(JsonElement e){return vec(e).rotate(rotation).offset(origin);}
    private SkyLayout(SkySite ship,Rotation rotation,String root,BlockPos origin,Map<BlockPos,String> picks){
        this.ship=ship;this.rotation=rotation;this.root=root;this.origin=origin;this.picks=Map.copyOf(picks);
        var data=ALL.getAsJsonObject(ship.name);
        for(var e:data.getAsJsonArray("cells"))cells.add(new Cell(at(e),e.getAsJsonArray().get(3).getAsString()));
        for(var e:data.getAsJsonArray("doors"))doors.add(at(e));
        for(var e:data.getAsJsonArray("protect"))protectedBoxes.add(at(e));
        for(var e:data.getAsJsonArray("boxes")){
            var a=e.getAsJsonArray();var pos=at(e);
            boxes.put(pos,new Box(pos,a.get(3).getAsString(),a.get(4).getAsString(),a.get(5).getAsString()));
        }
        for(var e:data.getAsJsonObject("stock").entrySet())
            stock.put(e.getKey(),e.getValue().getAsJsonArray().asList().stream().map(this::at).toList());
        // Socket order is independent of native piece traversal, including after translating the reservation.
        for(var e:data.getAsJsonArray("sockets")){
            boolean actor=e.getAsJsonArray().get(4).getAsBoolean();
            var input=vec(e).above(actor?1:0);
            var v=data.getAsJsonObject("variants").getAsJsonObject(picks.get(input));
            var p=input.rotate(rotation).offset(origin);
            if(actor)actors.add(p.above());
            else cages.add(new Cage(p,v.get("mob").getAsString(),v.get("rider").getAsString()));
        }
        if(boxes.size()!=ship.boxes()||doors.size()!=ship.exits()||!boxes.keySet().containsAll(protectedBoxes)
                ||actors.size()!=ship.actors(5)||cages.size()+actors.size()!=ship.sockets)
            throw new IllegalArgumentException("Airship fixture mismatch");
    }
    SkyLayout move(int x,int y,int z){return new SkyLayout(ship,rotation,root,origin.offset(x,y,z),picks);}
    static SkyLayout inspect(SkySite ship,List<WdaTemplatePiece> pieces,WdaStructurePlanner.Environment env){
        var expected=SkySite.ENV;
        if(pieces.size()!=ship.parts+ship.sockets||!env.equals(new WdaStructurePlanner.Environment(
                expected.firstFreeY(),expected.padding(),expected.rim(),expected.foundationDepth(),expected.surface(),
                0,false,expected.entryMode())))throw new IllegalArgumentException("Incomplete airship or unexpected environment");
        var data=ALL.getAsJsonObject(ship.name);
        var frames=data.getAsJsonObject("origins");
        var first=pieces.get(0);var r=first.rotation();
        if(!data.getAsJsonArray("roots").contains(new JsonPrimitive(first.id())))
            throw new IllegalArgumentException("Unknown airship start");
        var base=first.origin().subtract(vec(frames.get(first.id())).rotate(r));
        var sockets=new HashMap<BlockPos,JsonArray>();
        for(var e:data.getAsJsonArray("sockets")){
            var a=e.getAsJsonArray();
            var p=vec(a).above(a.get(4).getAsBoolean()?1:0);
            sockets.put(p.rotate(r).offset(base),a);
        }
        var seen=new HashSet<String>();var picks=new HashMap<BlockPos,String>();
        for(var p:pieces){
            if(p.terrainMatching())throw new IllegalArgumentException("Terrain-matching airship piece");
            if(frames.has(p.id())){
                if(!seen.add(p.id()))throw new IllegalArgumentException("Duplicate hull section");
                var a=frames.getAsJsonArray(p.id());
                p.requireFrame(vec(a).rotate(r).offset(base),r,a.get(3).getAsInt(),a.get(4).getAsInt(),a.get(5).getAsInt());
            }else{
                var slot=sockets.remove(p.origin());var v=data.getAsJsonObject("variants").getAsJsonObject(p.id());
                if(slot==null||v==null||!slot.get(3).equals(v.get("socket")))
                    throw new IllegalArgumentException("Unexpected airship socket at "+p.origin());
                p.requireFrame(p.origin(),p.rotation(),1,v.get("height").getAsInt(),1);
                picks.put(vec(slot).above(slot.get(4).getAsBoolean()?1:0),p.id());
            }
        }
        if(!sockets.isEmpty()||seen.size()!=ship.parts||picks.size()!=ship.sockets)
            throw new IllegalArgumentException("Partial airship");
        return new SkyLayout(ship,r,first.id(),base,picks);
    }
}
