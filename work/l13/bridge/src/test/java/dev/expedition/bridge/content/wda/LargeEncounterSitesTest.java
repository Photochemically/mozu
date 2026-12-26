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

    private static int count(List<LargeEncounterSites.Sector> areas) {
        return areas.stream().mapToInt(a->a.feet().size()).sum();
    }

    private static void exercise(List<LargeEncounterSites.Sector> areas,String id,int blocked) {
        var choice=choice(id);
        var cfg=choice.content().encounterBudget().get(choice.tier());
        var plan=EncounterBudget.select(cfg,88,0,count(areas),EncounterBudget.environmentKey(choice.content()),choice.snapshot());
        var leaders=new HashSet<Integer>();
        var taken=new HashSet<BlockPos>();
        var slots=LargeEncounterSites.place(areas,plan.squadRoles(),(index,pos)->{
            int area=java.util.stream.IntStream.range(0,areas.size())
                    .filter(k->areas.get(k).feet().contains(pos)).findFirst().orElseThrow();
            if(area==blocked)return false;
            assertTrue(taken.add(pos));
            if(Set.of("elite","boss").contains(plan.squadRoles().get(index)))assertTrue(leaders.add(area));
            return true;
        });
        assertEquals(slots.size(),taken.size());
        if(blocked<0 && areas.size()>=3 && count(areas)>=plan.squad().size())assertEquals(plan.squad().size(),taken.size());
        if(blocked>=0)assertTrue(taken.size()<=4*(areas.size()-1));
        var actual=plan.placedSlots(cfg,slots,(a,b)->false,(a,b)->false);
        assertEquals(slots.stream().map(plan.squad()::get).toList(),actual.squad());
        assertEquals(slots.stream().map(plan.squadRoles()::get).toList(),actual.squadRoles());
        assertTrue(actual.usedBudget()<=plan.usedBudget());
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
                var tower=new ThornbornLayout.Tower(new ThornbornLayout.Landing(origin,turn,false),
                        new ThornbornLayout.Landing(origin.above(17),turn,false));
                layout=new ThornbornLayout(80,List.of(),List.of(),List.of(tower));
            }
            var sites=LargeEncounterSites.forLayout(layout,cfg);
            int areas=id.startsWith("hind")||id.startsWith("thornborn")?3:4;
            assertEquals(areas,sites.size());
            assertEquals(4*areas,sites.stream().flatMap(a->a.feet().stream()).distinct().count());
            for(int missing=-1;missing<areas;missing++)exercise(sites,id,missing);
        }
    }

    @Test void aRejectedLeaderDoesNotDiscardOrdinaryRanksOrChargeItsMechanics() {
        var c=choice("infested_v");
        var cfg=c.content().encounterBudget().get(5);
        var areas=LargeEncounterSites.forLayout(new InfestedLayout(BlockPos.ZERO,Rotation.NONE,List.of()),cfg);
        for(int seed=0;seed<60;seed++) {
            var plan=EncounterBudget.select(cfg,seed,0,16,"default",c.snapshot());
            int skip=plan.squadRoles().lastIndexOf("elite");
            var slots=LargeEncounterSites.place(areas,plan.squadRoles(),(i,p)->i!=skip);
            assertEquals(plan.squad().size()-1,slots.size());
            assertFalse(slots.contains(skip));
            assertTrue(slots.contains(skip+1));
            var settled=plan.placedSlots(cfg,slots,(i,j)->false,(i,j)->false);
            assertEquals(1,settled.byRole().get("elite"));
            assertEquals(plan.byRole().get("melee"),settled.byRole().get("melee"));
            assertEquals(slots.stream().map(plan.squad()::get).toList(),settled.squad());
            assertTrue(settled.usedBudget()<=plan.usedBudget()-cfg.role("elite").cost()-plan.memberFees().get(skip));
            assertEquals(settled.usedBudget(),settled.mechanicPoints()+settled.squadRoles().stream()
                    .mapToInt(role->cfg.role(role).cost()).sum());
            assertThrows(IllegalArgumentException.class,()->plan.placedSlots(cfg,List.of(2,2),(i,j)->true,(i,j)->true));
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
                        if(cfg.openingRoles().isEmpty()) {
                            assertTrue(p.byRole().get("melee")>= (large?7:5));
                            assertTrue(p.byRole().get("ranged")>= (large?4:3));
                        } else {
                            assertEquals(cfg.openingRoles(),p.squadRoles().subList(0,full));
                            assertTrue(p.byRole().get("melee")>=(large?6:4));
                            assertTrue(p.byRole().get("ranged")>=(large?4:2));
                            assertTrue(p.byRole().get("mobile")>=1);
                        }
                    }
                }
        }
    }

    static boolean clear(WdaTemplateFixture.Terrain model,BlockPos p) {
        return LargeEncounterSites.clearFootprint(p,(cell,floor,body)->{
            var key=new Cell(cell.getX(),cell.getY(),cell.getZ());
            var state=model.placed.get(key);
            if(state==null)return false;
            String block=state.id().replace("minecraft:","");
            if("true".equals(state.props().getString("waterlogged")) || HAZARDS.contains(block))return false;
            if(floor)return model.at(key)==InteriorBlockRules.Type.SUPPORT
                    || EXTRA_SUPPORT.contains(block);
            return !body || block.equals("air");
        });
    }
    private static final Set<String> HAZARDS=Set.of("lava","water","magma_block","campfire","fire","soul_fire","cactus","powder_snow");
    private static final Set<String> EXTRA_SUPPORT=Set.of("smooth_quartz","bookshelf","red_glazed_terracotta","terracotta",
            "spruce_wood","dark_oak_wood","oak_wood","stone","stone_bricks","gray_concrete");

    static void checkAssembled(PerimeterLayout layout,WdaTemplateFixture.Terrain model) {
        boolean thorn=layout instanceof ThornbornLayout;
        String prefix=thorn?"thornborn":"infested";
        var cfg=choice(prefix+"_v").content().encounterBudget().get(5);
        var areas=LargeEncounterSites.forLayout(layout,cfg);
        assertEquals(4,areas.size());
        var actualFloors=new HashSet<String>();
        for(var sector:areas) {
            var floors=new HashSet<String>();
            for(var p:sector.feet()) {
                assertTrue(clear(model,p),prefix+" unsafe assembled site "+p);
                int tower=0;
                if(layout instanceof ThornbornLayout graph) {
                    var owner=graph.towers().stream().filter(pair->{
                        var center=pair.main().at(8,0,8);
                        return Math.abs(center.x()-p.getX())<=8 && Math.abs(center.z()-p.getZ())<=8;
                    }).findFirst().orElseThrow();
                    tower=graph.towers().indexOf(owner);
                    var main=owner.main().at(8,0,8);
                    assertEquals(main.move(0,17,0),owner.roof().at(8,0,8));
                }
                floors.add(tower+"/"+p.getY());
            }
            assertEquals(1,floors.size());
            assertTrue(actualFloors.add(floors.iterator().next()));
        }
        if(layout instanceof ThornbornLayout graph) {
            assertEquals(2,graph.towers().size());
            assertTrue(actualFloors.stream().anyMatch(key->key.startsWith("1/")));
            var shifted=LargeEncounterSites.forLayout(graph.move(37,12,-41),cfg);
            for(int i=0;i<areas.size();i++)assertEquals(areas.get(i).feet().stream()
                    .map(p->p.offset(37,12,-41)).toList(),shifted.get(i).feet());
        }
        exercise(areas,prefix+"_iv",-1);
        exercise(areas,prefix+"_v",-1);
    }

    static void checkAsylum(PlagueLayout layout,WdaTemplateFixture.Terrain model,List<PortalRecord.Site> doors) {
        FieldCoverage.run(PlagueLayout.TARGET,null,layout,doors,p->clear(model,p),p->{
            var key=new Cell(p.getX(),p.getY(),p.getZ());
            return model.at(key)==InteriorBlockRules.Type.AIR&&model.at(key.move(0,1,0))==InteriorBlockRules.Type.AIR
                    &&model.at(key.move(0,-1,0))==InteriorBlockRules.Type.SUPPORT;
        });
        var areas=LargeEncounterSites.forPlague(layout,doors,p->clear(model,p));
        assertEquals(areas,LargeEncounterSites.forPlague(layout,doors,p->clear(model,p)));
        assertEquals(4,areas.size(),"asylum room coverage");
        assertEquals(16,count(areas),"asylum safe feet");
        var owners=new HashSet<InteriorRoom>();
        for(var sector:areas) {
            var room=layout.rooms().stream().skip(1).filter(r->sector.feet().stream().allMatch(
                    p->r.bounds().contains(p.getX(),p.getY(),p.getZ()))).findFirst().orElseThrow();
            assertTrue(owners.add(room));
            for(var pos:sector.feet()) {
                assertTrue(clear(model,pos));
                assertTrue(room.passages().stream().noneMatch(q->Math.abs(q.x()-pos.getX())<=2
                        && Math.abs(q.z()-pos.getZ())<=2 && Math.abs(q.y()-pos.getY())<=2));
                for(int i=0;i<doors.size();i++) {
                    var d=doors.get(i);
                    assertTrue(pos.distSqr(new BlockPos(d.x(),d.y(),d.z()))>=(i==0?144:16));
                }
            }
        }
        exercise(areas,"plague_iv",-1);
        exercise(areas,"plague_v",-1);
    }

    @Test void noUncheckedPaddingWhenOnlyOneFootIsAvailable() {
        var room=new InteriorRoom(new BlockBounds(0,0,0,16,8,16),List.of(new Cell(8,1,0)));
        var layout=new PlagueLayout(List.of(room.move(24,0,24),room),List.of());
        var doors=List.of(new PortalRecord.Site("dimdoors:dungeon",32,1,32));
        var point=new BlockPos(11,1,8);
        var one=LargeEncounterSites.forPlague(layout,doors,point::equals);
        assertEquals(1,count(one));
        assertEquals(List.of(point),one.get(0).feet());
        assertTrue(LargeEncounterSites.forPlague(layout,doors,p->false).isEmpty());
        var slots=LargeEncounterSites.place(one,List.of("boss","elite","melee"),(i,p)->i!=0);
        assertEquals(List.of(1),slots);
    }

    @Test void blockedRoomFallbackCannotCrossPassagesOrDoors() {
        var room=new InteriorRoom(new BlockBounds(0,0,0,6,6,6),List.of(new Cell(3,1,3)));
        var layout=new PlagueLayout(List.of(room.move(20,0,20),room),List.of());
        var door=new PortalRecord.Site("dimdoors:dungeon",22,1,22);
        assertTrue(LargeEncounterSites.forPlague(layout,List.of(door),p->true).isEmpty());
        assertThrows(IllegalStateException.class,()->LargeEncounterSites.forPlague(layout,List.of(),p->true));
        var start=new PortalRecord.Site("dimdoors:dungeon",-105,9,222);
        assertFalse(LargeEncounterSites.awayFromDoors(new BlockPos(-102,9,213),List.of(start)));
        assertFalse(LargeEncounterSites.awayFromDoors(new BlockPos(-122,9,249),
                List.of(start,new PortalRecord.Site("dimdoors:dungeon",-121,9,248))));
        assertTrue(LargeEncounterSites.awayFromDoors(new BlockPos(-93,9,222),List.of(start)));
    }

    @Test void everySupportAndFluidCellAndBodyClearanceAreRequired() {
        var p=new BlockPos(7,1,3);
        for(var pos:BlockPos.betweenClosed(p.offset(-1,-1,-1),p.offset(1,2,1))) {
            assertFalse(LargeEncounterSites.clearFootprint(p,(c,f,b)->!c.equals(pos)));
            if(pos.getY()==0)assertFalse(LargeEncounterSites.clearFootprint(p,(c,f,b)->!f||!c.equals(pos)));
            if(pos.getY()>0 && pos.getX()==7 && pos.getZ()==3)
                assertFalse(LargeEncounterSites.clearFootprint(p,(c,f,b)->!b||!c.equals(pos)));
        }
    }
}
