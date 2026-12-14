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
    private static final List<String> GATES=List.of("hind_iv","hind_v","palace_iv","palace_v");
    private static DungeonCatalog.Choice choice(String id) {
        return AcceptanceFixtures.all().stream().filter(f->id.equals(f.id())).findFirst().orElseThrow().choice();
    }

    @Test void verifyCandidateFloorAndClearanceAgainstOriginalTemplates() throws Exception {
        try(var jar=new ZipFile("libs/DungeonsArise-1.20.x-2.1.58-release.jar")) {
            checkTemplates(jar,"ceryneian_hind",LargeEncounterSites.HIND,false);
            checkTemplates(jar,"shiraz_palace",LargeEncounterSites.PALACE,true);
        }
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
            boolean palace=id.startsWith("palace");
            var origin=new BlockPos(-1000,14,1500);
            PerimeterLayout layout=palace?new ShirazLayout(origin,turn,List.of()):new HindLayout(origin,turn,List.of());
            var sites=LargeEncounterSites.forLayout(layout,cfg);
            int areas=palace?4:3;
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
            int full=(id.startsWith("palace")?13:10)+(tier==5?1:0);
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
                        assertTrue(p.byRole().get("melee")>= (id.startsWith("palace")?7:5));
                        assertTrue(p.byRole().get("ranged")>= (id.startsWith("palace")?4:3));
                    }
                }
        }
    }
}
