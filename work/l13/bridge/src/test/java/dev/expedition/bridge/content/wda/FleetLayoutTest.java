package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import dev.expedition.bridge.domain.*;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class FleetLayoutTest {
    private static WdaTemplatePiece piece(String name,BlockPos p,Rotation r,int x,int y,int z){
        var q=new BlockPos(x-1,y-1,z-1).rotate(r).offset(p);
        return new WdaTemplatePiece(name,p,r,new BlockBounds(Math.min(p.getX(),q.getX()),p.getY(),
                Math.min(p.getZ(),q.getZ()),Math.max(p.getX(),q.getX()),q.getY(),Math.max(p.getZ(),q.getZ())),false);
    }
    @Test void bothRootOrdersEveryRotationAndAllEightUndeadCageAssignments()throws Exception{
        var data=JsonParser.parseString(Files.readString(Path.of("src/main/resources/fleet-v4.json"))).getAsJsonObject();
        var env=new WdaStructurePlanner.Environment(64,8,6,24,IslandPlan.Surface.WATER,12,true);
        int cases=0;
        for(var site:List.of(FleetSite.CORSAIR,FleetSite.GALLEY,FleetSite.PIRATE)){
            var row=data.getAsJsonObject("maps").getAsJsonObject(site.target);
            var counts=new TreeMap<String,Integer>();
            for(var r:row.getAsJsonArray("boxes"))counts.merge(r.getAsJsonArray().get(4).getAsString(),1,Integer::sum);
            assertEquals(site.roots,counts);
            String part=site.target+"/"+site.target.split(":")[1]+"_part_";
            for(var rotation:Rotation.values())for(int root=0;root<2;root++)
                for(int draw=0;draw<(site==FleetSite.PIRATE?8:1);draw++){
                    var left=new BlockPos(-113,63,-25);
                    var right=new BlockPos(32,0,0).rotate(rotation).offset(left);
                    var pieces=new ArrayList<WdaTemplatePiece>();
                    pieces.add(piece(part+0,left,rotation,32,48,31));
                    pieces.add(piece(part+1,right,rotation,31,48,31));
                    if(root==1)Collections.reverse(pieces);
                    int choice=0;
                    for(var raw:row.getAsJsonArray("joints")){
                        var slot=raw.getAsJsonArray();
                        var at=new BlockPos(slot.get(0).getAsInt(),slot.get(1).getAsInt(),slot.get(2).getAsInt()).rotate(rotation).offset(left);
                        var options=row.getAsJsonObject("children").entrySet().stream().filter(k->
                                k.getValue().getAsJsonObject().get("socket").equals(slot.get(3))).toList();
                        var child=options.get(options.size()==1?0:(draw>>choice++)&1);
                        pieces.add(piece(child.getKey(),at,Rotation.NONE,1,child.getValue().getAsJsonObject().get("cage").getAsBoolean()?2:3,1));
                    }
                    var layout=ShipLayout.inspect(site,pieces,env);
                    assertEquals(site==FleetSite.PIRATE?6:1,layout.cages().size());
                    var moved=layout.move(8192,-47,511);
                    var backwards=new ArrayList<>(pieces);
                    Collections.reverse(backwards);
                    var other=ShipLayout.inspect(site,backwards,env);
                    for(int tier=1;tier<=5;tier++){
                        var crew=layout.crew(tier);
                        assertEquals(crew,other.crew(tier));
                        assertEquals(site.natives(tier),new HashSet<>(crew).size());
                        assertEquals(crew.stream().map(c->c.feet().offset(8192,-47,511)).toList(),
                                moved.crew(tier).stream().map(BicLayout.Spawn::feet).toList());
                        assertEquals(site==FleetSite.CORSAIR && tier>=4,crew.stream().anyMatch(c->c.id().equals("minecraft:evoker")));
                        var berths=crew.stream().map(layout::officerDeck).filter(Objects::nonNull).toList();
                        if(tier>=4&&site!=FleetSite.GALLEY){
                            var socket=site==FleetSite.CORSAIR?new BlockPos(21,6,5):new BlockPos(11,8,15);
                            var deck=socket.rotate(rotation).offset(left);
                            assertEquals(List.of(deck),berths);
                            assertEquals(List.of(deck.offset(8192,-47,511)),moved.crew(tier).stream()
                                    .map(moved::officerDeck).filter(Objects::nonNull).toList());
                        }else assertTrue(berths.isEmpty());
                    }
                    assertThrows(IllegalArgumentException.class,()->ShipLayout.inspect(site,pieces.subList(1,pieces.size()),env));
                    pieces.remove(pieces.size()-1);
                    assertThrows(IllegalArgumentException.class,()->ShipLayout.inspect(site,pieces,env));
                    pieces.add(pieces.get(2));
                    assertThrows(IllegalArgumentException.class,()->ShipLayout.inspect(site,pieces,env));
                    cases++;
                }
        }
        assertEquals(80,cases);
    }
    @Test void originalLookoutGateKeepsAllFourAndNewChoicesUseDistinctFloors(){
        assertNull(FleetSite.selected(BicPilot.LOOKOUT.spec()));
        for(var r:Rotation.values()){
            var tower=new LookoutLayout(new BlockPos(-2,7,4),r);
            assertTrue(tower.matchesEntities(tower.crew(5)));
            for(int tier=1;tier<=5;tier++){
                var keep=tower.crew(tier);
                assertEquals(tier-1,keep.size());
                assertEquals(Math.max(0,tier-3),keep.stream().filter(c->c.id().contains("decaying")).count());
                assertEquals(tier>=3,keep.stream().anyMatch(c->c.id().contains("door_knight")));
            }
        }
    }
    @Test void infectionAndConversionShareOnePeakWithoutChangingOtherMobTypes(){
        String bic="born_in_chaos_v1:";
        for(String name:List.of("decrepit_skeleton","swarmer","corpse_fly","bloody_gadfly","maggot")){
            assertFalse(FleetSite.secondaryAllowed(3,bic+name,0,0));
            assertTrue(FleetSite.secondaryAllowed(4,bic+name,0,4));
            assertFalse(FleetSite.secondaryAllowed(4,bic+name,0,5));
            assertTrue(FleetSite.secondaryAllowed(5,bic+name,0,7));
            assertFalse(FleetSite.secondaryAllowed(5,bic+name,0,8));
        }
        assertFalse(FleetSite.secondaryAllowed(4,bic+"swarmer",1,1));
        assertFalse(FleetSite.secondaryAllowed(5,bic+"bloody_gadfly",1,2));
        assertTrue(FleetSite.secondaryAllowed(1,"minecraft:spider",10,10));
    }
    @Test void admissionCeilingsIncludeReselectionAndDistinguishTheRiderVehicle(){
        var t=FleetSite.LOOKOUT;
        for(int tier=1;tier<=5;tier++){
            assertEquals(tier-1,t.cap(tier,"minecraft:spider"));
            assertEquals(Math.max(0,tier-3),t.cap(tier,"minecraft:vex"));
            assertEquals(tier>=3,t.cap(tier,TowerCageSite.LOWER.entity)>0);
            assertEquals(Math.max(0,tier-2),FleetSite.CORSAIR.cap(tier,"minecraft:vindicator"));
            assertEquals(Math.max(0,tier-3),FleetSite.PIRATE.cap(tier,"minecraft:dolphin"));
            assertEquals(tier>=3,FleetSite.PIRATE.cap(tier,"minecraft:skeleton")>0);
            assertEquals(0,t.cap(tier,"minecraft:skeleton"));
        }
    }
}
