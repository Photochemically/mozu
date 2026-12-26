package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.BoardingRouteSearch.Cell;
import net.minecraft.core.BlockPos;
import java.util.*;
import java.util.function.Predicate;
import static org.junit.jupiter.api.Assertions.*;

/** Run the actual field search and distribution on assembled source graphs, never a live Level. */
final class FieldCoverage {
    static void perimeter(PerimeterLayout layout,IslandPlan island,WdaTemplateFixture.Terrain model){
        String id=layout instanceof HindLayout?HindLayout.TARGET:
                layout instanceof ThornbornLayout?ThornbornLayout.TARGET:InfestedLayout.TARGET;
        run(id,layout,null,doors(island),p->layout instanceof HindLayout?
                LargeEncounterSites.clearFootprint(p,(cell,floor,body)->{
                    var type=model.at(new Cell(cell.getX(),cell.getY(),cell.getZ()));
                    return floor?type==InteriorBlockRules.Type.SUPPORT:!body||type==InteriorBlockRules.Type.AIR;
                }):LargeEncounterSitesTest.clear(model,p));
    }
    static void palace(ShirazAuditTest.Model m){
        run(ShirazLayout.TARGET,m.layout,null,doors(m.island),p->LargeEncounterSites.clearFootprint(p,(cell,floor,body)->{
            var key=new Cell(cell.getX(),cell.getY(),cell.getZ());
            var s=m.state(key);
            if(s==null||s.props().getString("waterlogged").equals("true")
                    || Set.of("minecraft:water","minecraft:lava","minecraft:fire","minecraft:magma_block").contains(s.id()))return false;
            return floor?m.at(key)==InteriorBlockRules.Type.SUPPORT:!body||s.id().equals("minecraft:air");
        }));
    }
    private static List<PortalRecord.Site> doors(IslandPlan island){
        return island.perimeterSites(4).stream().map(p->new PortalRecord.Site(TechSupplies.DIMENSION,p.x(),p.y(),p.z())).toList();
    }
    static void run(String id,PerimeterLayout layout,PlagueLayout asylum,List<PortalRecord.Site> doors,Predicate<BlockPos> clear){
        run(id,layout,asylum,doors,clear,p->false);
    }
    static void run(String id,PerimeterLayout layout,PlagueLayout asylum,List<PortalRecord.Site> doors,
                    Predicate<BlockPos> clear,Predicate<BlockPos> walk){
        for(int tier:new int[]{3,4,5}){
            var first=FieldGarrison.forMap(id,tier);
            if(first==null)continue;
            for(var formation:List.of(first,first.current(id))){
                var seeds=asylum==null?LargeEncounterSites.forLayout(layout,formation.config(id)):
                        LargeEncounterSites.forPlague(asylum,doors,clear,12);
                if(layout instanceof InfestedLayout)assertEquals(12,seeds.size());
                if(layout instanceof ThornbornLayout t)assertEquals(t.towers().size()*3,seeds.size());
                if(layout instanceof ShirazLayout)assertEquals(10,seeds.size());
                int target=formation.ranks().size();
                var search=new FieldPositions(seeds,List.of(),target,asylum,formation.dense());
                int steps=0;
                while(!search.step(System.nanoTime(),Long.MAX_VALUE,p->LargeEncounterSites.awayFromDoors(p,doors)&&clear.test(p),
                        p->false,p->LargeEncounterSites.awayFromDoors(p,doors)&&walk.test(p)))
                    assertTrue(++steps<160);
                assertTrue(search.probes()<=4096);
                var feet=new HashSet<BlockPos>();
                var used=LargeEncounterSites.place(search.sectors(),formation.ranks(),(i,p)->{
                    assertTrue(clear.test(p)&&LargeEncounterSites.awayFromDoors(p,doors));
                    assertTrue(feet.stream().noneMatch(q->q.distSqr(p)<9));
                    if(asylum!=null)assertTrue(asylum.rooms().stream().skip(1).anyMatch(r->LargeEncounterSites.roomSpace(r,p)));
                    return feet.add(p);
                });
                int zones=(int)search.surveyed().stream().filter(group->group.stream().anyMatch(feet::contains)).count();
                long levels=feet.stream().map(BlockPos::getY).distinct().count();
                System.out.printf("fieldCoverage %s %d %d %d %d %d %d %d%n",id,tier,target,used.size(),zones,levels,
                        search.surveyed().stream().mapToInt(List::size).sum(),search.probes());
                int expected=layout instanceof InfestedLayout?12:layout instanceof ShirazLayout?10:
                        layout instanceof ThornbornLayout?6:layout instanceof HindLayout?3:7;
                assertTrue(zones>=expected,id+" dispersed across "+zones);
                assertEquals(target,used.size(),id);
            }
        }
    }
}
