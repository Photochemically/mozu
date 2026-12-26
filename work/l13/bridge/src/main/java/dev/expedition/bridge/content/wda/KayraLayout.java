package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import java.util.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.level.block.Rotation;
import dev.expedition.bridge.domain.*;

/** Coordinates are in the unrotated 163 x 250 x 163 root frame, never guessed from a chunk. */
public final class KayraLayout {
    static final String MAIN="dungeons_arise:keep_kayra/keep_kayra_main_0";
    static final JsonObject DATA=load();
    private static JsonObject load(){
        try(var in=Objects.requireNonNull(KayraLayout.class.getResourceAsStream("/kayra-v10.json"));
            var reader=new InputStreamReader(in,StandardCharsets.UTF_8)){
            return JsonParser.parseReader(reader).getAsJsonObject();
        }catch(IOException ex){throw new UncheckedIOException(ex);}
    }
    public static void validate(ResourceManager manager){
        var pins=DATA.getAsJsonObject("pins");
        if(pins.size()!=19)throw new IllegalArgumentException("Invalid keep pins");
        for(var entry:pins.entrySet()){
            var key=ResourceLocation.parse(entry.getKey());
            try(var in=manager.getResourceOrThrow(key).open()){
                var bytes=in.readNBytes(4<<20);
                if(in.read()!=-1||!BicResources.matches(bytes,entry.getValue().getAsString()))
                    throw new IllegalArgumentException("Changed keep resource "+key);
            }catch(IOException ex){throw new UncheckedIOException("Missing keep resource "+key,ex);}
        }
    }
    record Cage(BlockPos pos,String mob,String rider){}
    record Cell(BlockPos pos,String role){}
    record Box(BlockPos pos,String table,String half){}
    record Payload(boolean barrel,List<String> potions){}
    final Map<BlockPos,Payload> fixtures=new HashMap<>();
    final List<BlockPos> doors=new ArrayList<>();
    final List<Cell> cells=new ArrayList<>();
    final List<Box> boxes=new ArrayList<>();
    final Map<BlockPos,BlockPos> paintings=new HashMap<>();
    final List<LargeEncounterSites.Sector> groups=new ArrayList<>();
    final List<List<BlockPos>> fullGroups=new ArrayList<>();
    final List<Cage> cages=new ArrayList<>();
    private final Set<BlockPos> approaches=new HashSet<>();
    boolean clearApproach(BlockPos p){return !approaches.contains(p);}
    final BlockPos base;
    final Rotation rotation;
    private final Map<BlockPos,String> picks;

    static BlockPos vec(JsonElement item){
        var r=item.getAsJsonArray();
        return new BlockPos(r.get(0).getAsInt(),r.get(1).getAsInt(),r.get(2).getAsInt());
    }
    BlockPos at(BlockPos p){return p.rotate(rotation).offset(base);}
    KayraLayout move(int x,int y,int z){return new KayraLayout(base.offset(x,y,z),rotation,picks);}
    private KayraLayout(BlockPos base,Rotation rotation,Map<BlockPos,String> picks){
        this.base=base;this.rotation=rotation;this.picks=Map.copyOf(picks);
        for(var e:DATA.getAsJsonArray("doors"))doors.add(at(vec(e)));
        for(var e:DATA.getAsJsonArray("cells"))cells.add(new Cell(at(vec(e)),e.getAsJsonArray().get(3).getAsString()));
        for(var e:DATA.getAsJsonArray("shafts")){
            var p=at(vec(e));
            for(int dx=-2;dx<=2;dx++)for(int dz=-2;dz<=2;dz++)
                for(int dy=-2;dy<=42;dy++)approaches.add(p.offset(dx,dy,dz));
        }
        for(var e:DATA.getAsJsonArray("boxes")){
            var a=e.getAsJsonArray();boxes.add(new Box(at(vec(e)),a.get(3).getAsString(),a.get(4).getAsString()));
        }
        for(var e:DATA.getAsJsonArray("sockets")){
            var v=DATA.getAsJsonObject("variants").getAsJsonObject(picks.get(vec(e)));
            cages.add(new Cage(at(vec(e)),v.get("mob").getAsString(),v.get("rider").getAsString()));
        }
        for(var e:DATA.getAsJsonArray("groups")){
            var feet=e.getAsJsonArray().asList().stream().map(p->at(vec(p))).toList();
            if(feet.size()!=6||new HashSet<>(feet).size()!=6)throw new IllegalStateException("Incomplete keep survey");
            fullGroups.add(feet);
            groups.add(new LargeEncounterSites.Sector(feet.subList(0,4)));
        }
        for(var e:DATA.getAsJsonArray("fixtures")){
            var row=e.getAsJsonArray();
            fixtures.put(vec(e),new Payload(row.get(3).getAsString().equals("barrel"),
                    row.get(4).getAsJsonArray().asList().stream().map(JsonElement::getAsString).toList()));
        }
        for(var e:DATA.getAsJsonArray("paintings")){
            var r=e.getAsJsonArray();
            double x=r.get(3).getAsDouble(),y=r.get(4).getAsDouble(),z=r.get(5).getAsDouble();
            var center=switch(rotation){
                case NONE -> BlockPos.containing(x,y,z);
                case CLOCKWISE_90 -> BlockPos.containing(1-z,y,x);
                case CLOCKWISE_180 -> BlockPos.containing(1-x,y,1-z);
                case COUNTERCLOCKWISE_90 -> BlockPos.containing(z,y,1-x);
            };
            paintings.put(center.offset(base),at(vec(e)));
        }
        if(doors.size()!=4||cells.size()!=968||cages.size()!=168||boxes.size()!=84||fixtures.size()!=17
                ||groups.size()!=12||paintings.size()!=20||new HashSet<>(paintings.values()).size()!=20)
            throw new IllegalArgumentException("Incomplete keep survey");
    }
    static KayraLayout inspect(List<WdaTemplatePiece> pieces,WdaStructurePlanner.Environment env){
        if(pieces.size()!=169||!env.equals(new WdaStructurePlanner.Environment(65,8,6,32,
                IslandPlan.Surface.ROCK,0,false,DungeonSpec.EntryMode.START_ROOM)))
            throw new IllegalArgumentException("Incomplete keep or unexpected environment");
        var root=pieces.get(0);
        if(!MAIN.equals(root.id())||root.terrainMatching()||root.origin().getY()!=53)
            throw new IllegalArgumentException("Changed keep root");
        root.requireFrame(root.origin(),root.rotation(),163,250,163);
        var expected=new HashMap<BlockPos,JsonElement>();
        for(var e:DATA.getAsJsonArray("sockets"))expected.put(vec(e).rotate(root.rotation()).offset(root.origin()),e);
        var picks=new HashMap<BlockPos,String>();
        for(var p:pieces.subList(1,pieces.size())){
            var socket=expected.remove(p.origin());
            var variant=DATA.getAsJsonObject("variants").getAsJsonObject(p.id());
            if(socket==null||p.terrainMatching()||variant==null||!variant.get("joint").equals(socket.getAsJsonArray().get(3)))
                throw new IllegalArgumentException("Wrong keep socket "+p.origin());
            p.requireFrame(p.origin(),p.rotation(),1,2,1);
            picks.put(vec(socket),p.id());
        }
        if(!expected.isEmpty())throw new IllegalArgumentException("Missing keep socket");
        return new KayraLayout(root.origin(),root.rotation(),picks);
    }
}
