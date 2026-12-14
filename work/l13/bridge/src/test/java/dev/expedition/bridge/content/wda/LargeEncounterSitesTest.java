package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.diagnostics.AcceptanceFixtures;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.BoardingRouteSearch.Cell;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Test;
import java.util.*;
import java.util.zip.ZipFile;
import static org.junit.jupiter.api.Assertions.*;

class LargeEncounterSitesTest {
    private static final List<String> GATES=List.of("hind_iv","hind_v","palace_iv","palace_v",
            "infested_iv","infested_v","thornborn_iv","thornborn_v");
    private static DungeonCatalog.Choice choice(String id) {
        return AcceptanceFixtures.all().stream().filter(f->id.equals(f.id())).findFirst().orElseThrow().choice();
    }

    @Test void verifyCandidateFloorAndClearanceAgainstOriginalTemplates() throws Exception {
        try(var jar=new ZipFile("libs/DungeonsArise-1.20.x-2.1.58-release.jar")) {
            checkTemplates(jar,"ceryneian_hind",LargeEncounterSites.HIND,false);
            checkTemplates(jar,"shiraz_palace",LargeEncounterSites.PALACE,true);
            checkInfested(jar);
            checkThornborn(jar);
        }
    }

    private static final Set<String> INFESTED_FLOOR=Set.of("minecraft:smooth_quartz","minecraft:spruce_planks",
            "minecraft:dark_oak_planks","minecraft:oak_planks","minecraft:spruce_wood","minecraft:dark_oak_wood",
            "minecraft:oak_wood","minecraft:stone","minecraft:bookshelf","minecraft:dark_prismarine");
    private static final Set<String> INFESTED_AIR=Set.of("minecraft:air","minecraft:cobweb","minecraft:spruce_carpet",
            "minecraft:cyan_carpet","minecraft:spruce_slab");

    /** Infested feet sit on even floors only; odd floors rotate the template 180 degrees, so a
     * pinned foot must not depend on them. Every foot resolves to the same template-local cell
     * in each of the three level variants the generator may select. */
    private static void checkInfested(ZipFile jar) throws Exception {
        var levels=new ArrayList<Map<Cell,String>>();
        for(var name:List.of("level_0","level_1","level_2"))
            levels.add(template(jar,"infested_temple/infested_temple_"+name));
        for(var feet:LargeEncounterSites.INFESTED) {
            int tier=feet.y()/32,inTier=feet.y()-tier*32,floorInTier=inTier/8,ly=inTier%8;
            assertTrue(floorInTier%2==0 && ly>=0 && ly<8,feet+" must sit on an even floor (odd floors rotate 180)");
            var local=new Cell(feet.x()-12,ly,feet.z()-12);
            assertTrue(local.x()>=0 && local.x()<39 && local.z()>=0 && local.z()<39,feet+" outside the inner shell");
            for(var cells:levels) {
                var below=cells.get(local.move(0,-1,0));
                assertTrue(below!=null && INFESTED_FLOOR.contains(below),feet+" lacks solid floor in "+cells.size());
                for(int dy=0;dy<3;dy++) {
                    var v=cells.get(local.move(0,dy,0));
                    assertTrue(v==null || INFESTED_AIR.contains(v),feet+" blocked headroom at +"+dy);
                }
            }
        }
    }

    /** Thornborn feet pin the rigid main tower and the roof chamber; the support tower below
     * keeps its embedded-room socket and is intentionally left out of the sectors. */
    private static void checkThornborn(ZipFile jar) throws Exception {
        var main=template(jar,"thornborn_towers/thornborn_towers_part_0_main");
        var roofs=List.of(template(jar,"thornborn_towers/thornborn_towers_roof_0"),
                template(jar,"thornborn_towers/thornborn_towers_roof_1"));
        for(var feet:LargeEncounterSites.THORNBORN) {
            var local=new Cell(feet.x(),feet.y(),feet.z());
            var candidates=feet.piece().equals("roof")?roofs:List.of(main);
            for(var cells:candidates) {
                var below=cells.get(local.move(0,-1,0));
                assertTrue(below!=null && THORNBORN_FLOOR.contains(below),feet+" lacks solid floor in "+feet.piece());
                for(int dy=0;dy<3;dy++) {
                    var v=cells.get(local.move(0,dy,0));
                    assertTrue(v==null || THORNBORN_AIR.contains(v),feet+" blocked headroom at +"+dy);
                }
            }
        }
    }

    private static final Set<String> THORNBORN_FLOOR=Set.of("minecraft:spruce_planks","minecraft:granite",
            "minecraft:terracotta","minecraft:polished_andesite","minecraft:bricks","minecraft:dark_oak_planks",
            "minecraft:stone_bricks","minecraft:dark_prismarine","minecraft:red_glazed_terracotta",
            "minecraft:polished_granite","minecraft:jungle_planks");
    private static final Set<String> THORNBORN_AIR=Set.of("minecraft:air","minecraft:spruce_slab","minecraft:birch_leaves");

    /** Reads one structure template into a local cell-to-block map. */
    private static Map<Cell,String> template(ZipFile jar,String path) throws Exception {
        var entry=jar.getEntry("data/dungeons_arise/structures/"+path+".nbt");
        CompoundTag nbt;
        try(var in=jar.getInputStream(entry)){nbt=NbtIo.readCompressed(in);}
        var palette=nbt.getList("palette",Tag.TAG_COMPOUND);
        var out=new HashMap<Cell,String>();
        for(var raw:nbt.getList("blocks",Tag.TAG_COMPOUND)) {
            var b=(CompoundTag)raw;
            var pos=b.getList("pos",Tag.TAG_INT);
            out.put(new Cell(pos.getInt(0),pos.getInt(1),pos.getInt(2)),
                    palette.getCompound(b.getInt("state")).getString("Name"));
        }
        return out;
    }

    private static void checkTemplates(ZipFile jar,String id,List<Cell> sites,boolean palace) throws Exception {
        var tracked=new HashSet<Cell>();
        for(var pos:sites)for(int y=-1;y<=2;y++)tracked.add(pos.move(0,y,0));
        var cells=new HashMap<Cell,String>();
        var sockets=new HashSet<Cell>();
        for(int i=0;i<(palace?27:3);i++) {
            var file=jar.getEntry("data/dungeons_arise/structures/"+id+"/"+id+"_part_"+i+".nbt");
            CompoundTag nbt;
            try(var in=jar.getInputStream(file)){nbt=NbtIo.readCompressed(in);}
            assertTrue(nbt.getList("entities",Tag.TAG_COMPOUND).isEmpty());
            int ox=palace?ShirazLayout.GRID[i%9][0]:48*i;
            int oz=palace?ShirazLayout.GRID[i%9][1]:0;
            int oy=palace?32*(i/9):0;
            var palette=nbt.getList("palette",Tag.TAG_COMPOUND);
            for(var raw:nbt.getList("blocks",Tag.TAG_COMPOUND)) {
                var b=(CompoundTag)raw;
                var local=b.getList("pos",Tag.TAG_INT);
                var p=new Cell(ox+local.getInt(0),oy+local.getInt(1),oz+local.getInt(2));
                if(!tracked.contains(p)&&!b.contains("nbt"))continue;
                var state=palette.getCompound(b.getInt("state"));
                String block=state.getString("Name");
                if(tracked.contains(p))cells.put(p,block);
                if(block.equals("minecraft:jigsaw") && b.getCompound("nbt").getString("pool").contains("spawners"))
                    sockets.add(p);
            }
        }
        assertEquals(palace?61:0,sockets.size());
        for(var feet:sites) {
            // The sparse fossil leaves the island's grass support and air untouched.
            var floor=cells.getOrDefault(feet.move(0,-1,0),palace?"missing":"minecraft:grass_block");
            assertTrue(Set.of("minecraft:grass_block","minecraft:acacia_planks","minecraft:warped_planks").contains(floor),feet+" "+floor);
            for(int y=0;y<3;y++)assertEquals("minecraft:air",cells.getOrDefault(feet.move(0,y,0),"minecraft:air"));
            for(var socket:sockets)assertTrue(distance2(feet,socket)>16*16,feet+" near "+socket);
        }
    }
    private static int distance2(Cell a,Cell b) {
        int x=a.x()-b.x(),y=a.y()-b.y(),z=a.z()-b.z();
        return x*x+y*y+z*z;
    }

    @Test void rotationsAndBlockedSitesKeepHeavyUnitsInSeparateSectors() {
        for(var id:GATES)for(var turn:Rotation.values()) {
            var choice=choice(id);
            var cfg=choice.content().encounterBudget().get(choice.tier());
            var origin=new BlockPos(-1000,14,1500);
            PerimeterLayout layout;
            if(id.startsWith("hind"))layout=new HindLayout(origin,turn,List.of());
            else if(id.startsWith("palace"))layout=new ShirazLayout(origin,turn,List.of());
            else if(id.startsWith("infested"))layout=new InfestedLayout(origin,turn,List.of());
            else {
                var towers=new LinkedHashMap<String,ThornbornLayout.Landing>();
                towers.put("part_0_main",new ThornbornLayout.Landing(origin,turn,false));
                towers.put("roof",new ThornbornLayout.Landing(origin.above(17),turn,false));
                layout=new ThornbornLayout(80,List.of(),List.of(),towers);
            }
            var sites=LargeEncounterSites.forLayout(layout,cfg);
            int areas=id.startsWith("hind")?3:4;
            assertEquals(4*areas,new HashSet<>(sites).size());
            var plan=EncounterBudget.select(cfg,88,0,sites.size(),"default",choice.snapshot());
            for(int missing=-1;missing<areas;missing++) {
                int blocked=missing;
                var heavy=new HashSet<Integer>();
                var taken=new HashSet<BlockPos>();
                LargeEncounterSites.place(sites,plan.squadRoles(),(index,pos)->{
                    int area=sites.indexOf(pos)%areas;
                    if(area==blocked)return false;
                    assertEquals(taken.size(),index);
                    assertTrue(taken.add(pos));
                    if(Set.of("elite","boss").contains(plan.squadRoles().get(index)))assertTrue(heavy.add(area));
                    return true;
                });
                if(blocked<0)assertEquals(plan.squad().size(),taken.size());
                else assertTrue(taken.size()<=4*(areas-1));
                var charged=plan.placed(cfg,taken.size(),(a,b)->false);
                assertTrue(charged.usedBudget()<=plan.usedBudget());
            }
        }
    }

    @Test void limitedSlotsAndRetainedEnemiesConstrainPaidRanksIncludingUpgrades() {
        for(var id:GATES) {
            var choice=choice(id);
            int tier=choice.tier();
            var cfg=choice.content().encounterBudget().get(tier);
            boolean large=cfg.sizeBonus()==EncounterScale.X.bonus();
            int full=(large?13:10)+(tier==5?1:0);
            for(int kept:new int[]{0,2,6,full+1})for(int slots:new int[]{0,1,5,8,16})
                for(long seed=0;seed<50;seed++) {
                    var p=EncounterBudget.select(cfg,seed,kept,slots,"default",choice.snapshot());
                    assertTrue(p.usedBudget()+cfg.reservePoints()<=cfg.battlePoints());
                    assertTrue(p.squad().size()+kept<=full+1);
                    assertTrue(p.squad().size()<=slots);
                    if(kept==0)assertTrue(p.squad().size()>=Math.min(full,slots));
                    if(!p.squad().isEmpty())assertEquals(tier==5?"boss":"elite",p.squadRoles().get(0));
                    if(slots>=full && kept==0) {
                        assertEquals(2,p.byRole().get("elite"));
                        assertEquals(tier==5?1:0,p.byRole().getOrDefault("boss",0));
                        assertTrue(p.byRole().get("melee")>= (large?7:5));
                        assertTrue(p.byRole().get("ranged")>= (large?4:3));
                    }
                }
        }
    }

    @Test void plagueSectorsDeriveFromAssembledRoomsAndSkipTheStartRoom() {
        var cfg=choice("plague_iv").content().encounterBudget().get(4);
        var rooms=new ArrayList<InteriorRoom>();
        for(int i=0;i<7;i++) {
            var bounds=new BlockBounds(i*20,0,i*20,i*20+16,8,i*20+16);
            rooms.add(new InteriorRoom(bounds,List.of(new Cell(i*20+8,2,i*20+8))));
        }
        var layout=new PlagueLayout(rooms,List.of());
        var sites=LargeEncounterSites.forPlague(layout,cfg);
        assertEquals(16,sites.size());
        var seen=new HashSet<BlockPos>();
        sites.forEach(seen::add);
        assertEquals(16,seen.size());
        // The start room (index 0) is never a sector; the four largest rooms follow.
        for(var p:sites)assertTrue(p.getX()>=20 && p.getX()<=156,"sector outside assembled rooms: "+p);
        for(var p:sites)assertTrue(p.getY()==1,"feet sit one block above the room floor: "+p);
        // Every sector keeps exactly four feet so rank placement stays aligned.
        for(int i=0;i<4;i++) {
            var sector=sites.subList(i*4,i*4+4);
            long distinct=sector.stream().map(BlockPos::asLong).distinct().count();
            assertEquals(4,distinct);
        }
        // Deterministic across calls.
        assertEquals(sites,LargeEncounterSites.forPlague(layout,cfg));
    }
}
