package dev.expedition.bridge.city;

import dev.expedition.bridge.domain.ExteriorStructure.Footprint;
import java.util.*;
import org.junit.jupiter.api.Test;
import static dev.expedition.bridge.city.CityPlan.*;
import static dev.expedition.bridge.city.CityRoom.*;
import static org.junit.jupiter.api.Assertions.*;

class CityRecognitionTest {
    static Column tower(){
        return new Column(-1,4,true,71,4,2,"lostcities:part",Footprint.city("lostcities:complex",-1,4,1,0,2,3),
                Ground.UNKNOWN,null,null,null,null,null);
    }
    static Column open(Ground ground){
        return new Column(-1,4,true,71,0,0,null,null,ground,null,null,null,null,null);
    }
    @Test void exactScopeRejectsEveryPortalDimensionAndAliases() {
        assertTrue(accepts("minecraft:overworld"));assertTrue(accepts("lostcities:lostcity"));
        for(String id:List.of("dimdoors:dungeon_pockets","dimdoors:personal_pockets","dimdoors:pocket",
                "dimdoors:limbo","minecraft:the_nether","minecraft:the_end","lostworlds:abyss","fake:overworld"))
            assertFalse(accepts(id));
        assertFalse(accepts(null));
        for(Status problem:Status.values())if(problem!=Status.OK) {
            var z=Sample.miss(problem).zone(72);
            assertEquals(problem==Status.EXCLUDED?Priority.OUT_OF_SCOPE:Priority.UNKNOWN,priority(z,Result.NONE));
        }
    }
    @Test void cellarAboveRoofAndNegativeChunkCoordinates(){
        var c=tower();
        assertEquals(-2,c.footprint().x());assertEquals(4,c.footprint().z());
        assertEquals(Zone.BELOW,c.at(58));
        assertEquals(Zone.CELLAR,c.at(59));assertEquals(-1,c.floor(70));
        assertEquals(Zone.BUILDING,c.at(71));assertEquals(Zone.BUILDING,c.at(94));
        assertEquals(Zone.ROOF,c.at(95));assertEquals(Zone.ABOVE,c.at(101));
        assertThrows(IllegalArgumentException.class,()->new Column(0,4,true,71,4,2,"other",c.footprint(),
                Ground.UNKNOWN,null,null,null,null,null));
    }
    @Test void collapsedFloorAndTransitAreNotOrdinaryInteriors(){
        var c=new Column(-1,4,true,71,5,3,"part",tower().footprint(),Ground.STREET,86,"HORIZONTAL",59,65,95);
        assertEquals(Zone.CELLAR,c.at(58));assertEquals(Zone.RAIL,c.at(59));
        assertEquals(Zone.HIGHWAY,c.at(70));assertEquals(Zone.BUILDING,c.at(71));
        assertEquals(Zone.RUIN,c.at(86));assertEquals(Zone.HIGHWAY,c.at(96));
        assertEquals(Zone.ABOVE,c.at(110));
    }
    @Test void absentBuildingDoesNotProveStreetOrCity(){
        assertEquals(Zone.STREET,open(Ground.STREET).at(72));
        assertEquals(Zone.PARK,open(Ground.PARK).at(72));
        assertEquals(Zone.CITY_OPEN,open(Ground.UNKNOWN).at(72));
        assertEquals(Zone.ABOVE,open(Ground.STREET).at(77));
        assertEquals(Zone.BELOW,open(Ground.STREET).at(70));
        assertEquals(Zone.OUTSIDE,new Column(0,0,false,71,0,0,null,null,Ground.OPEN,null,null,null,null,null).at(72));
    }
    static final class TestRoom implements View {
        int width=4,depth=3,light=10;
        boolean bed=true,work=true,enemy=false;
        int queries;
        final Map<Cell,Tile> edits=new HashMap<>();
        void set(int x,int z,Kind kind){edits.put(new Cell(x,z),Tile.edge(kind));}
        public Tile read(int x,int z){
            var p=new Cell(x,z);if(edits.containsKey(p))return edits.get(p);
            if(x==0&&z==-1&&work)return Tile.edge(Kind.WORK);
            if(x<0||x>=width||z<0||z>=depth)return Tile.edge(Kind.WALL);
            return new Tile(bed&&x==1&&z==0?Kind.BED:Kind.FREE,light,3,false);
        }
        public boolean enemyInside(Map<Cell,Integer> cells){
            queries++;assertTrue(cells.containsKey(new Cell(1,0)));assertFalse(cells.containsKey(new Cell(-1,1)));
            return enemy;
        }
        Result run(){return scan(0,0,this);}
    }
    @Test void localLightingAndCleanupAreReevaluatedWithoutDayOrPlayerScaling(){
        var r=new TestRoom();
        assertEquals(12,r.run().cells());assertEquals(State.LIVING,r.run().state());
        r.enemy=true;assertEquals(State.CONTESTED,r.run().state());r.enemy=false;
        r.set(2,-1,Kind.SPAWNER);assertEquals(State.CONTESTED,r.run().state());
        r.edits.clear();r.work=false;assertEquals(Reason.NO_WORK,r.run().reason());
        r.work=true;r.bed=false;assertEquals(Reason.NO_BED,r.run().reason());
        r.bed=true;r.light=7;assertEquals(Reason.WEAK_LIGHT,r.run().reason());
        r.edits.put(new Cell(3,2),new Tile(Kind.FREE,0,4,false));
        assertEquals(Reason.DARK_SPOT,r.run().reason());
        r.edits.put(new Cell(3,2),new Tile(Kind.FREE,8,4,false));assertEquals(State.LIVING,r.run().state());
        r.edits.put(new Cell(3,2),new Tile(Kind.FREE,8,4,true));assertEquals(State.CONTESTED,r.run().state());
    }
    @Test void doorBreachRoofHolesWaterAndUnloadedNeighbours(){
        var room=new TestRoom();
        room.set(4,2,Kind.CLOSED_DOOR);assertEquals(State.LIVING,room.run().state());
        for(var kind:List.of(Kind.GAP,Kind.NO_ROOF,Kind.WET)) {
            room.set(4,2,kind);assertEquals(State.OPEN,room.run().state());
        }
        for(var kind:List.of(Kind.UNAVAILABLE,Kind.OBSTRUCTED)){
            room.set(4,2,kind);assertEquals(State.UNKNOWN,room.run().state());
        }
        assertEquals(1,room.queries);
        room.set(0,0,Kind.WALL);assertEquals(Reason.ORIGIN,room.run().reason());
    }
    @Test void onlyAlignedTwoBlockPaneOrBarPartitionsCountAsWalls(){
        int full=axes(true,false,false,false,false);
        int eastWest=axes(false,true,true,false,false);
        int northSouth=axes(false,false,false,true,true);
        int isolated=axes(false,false,false,false,false);
        int corner=axes(false,true,false,true,false);
        int half=axes(false,true,false,false,false);
        assertTrue(partition(full,full));assertTrue(partition(full,northSouth));
        assertTrue(partition(eastWest,eastWest));assertTrue(partition(northSouth,full));
        assertFalse(partition(northSouth,eastWest));assertFalse(partition(half,full));
        assertFalse(partition(full,isolated));assertFalse(partition(corner,corner));
    }
    @Test void wallsAndBudgetsBoundTheWork(){
        var r=new TestRoom();r.width=2;r.depth=2;
        assertEquals(Reason.TINY,r.run().reason());
        r.width=100;assertEquals(Reason.RADIUS,r.run().reason());
        r.depth=100;var result=scan(16,16,r);
        assertEquals(Reason.AREA,result.reason());assertEquals(192,result.cells());
        assertTrue(result.inspected()<=625);assertEquals(0,r.queries);
        r.width=6;r.depth=4;
        for(int z=0;z<4;z++)r.set(3,z,Kind.WALL);
        r.set(4,1,Kind.SPAWNER);
        assertEquals(State.LIVING,r.run().state());
        assertEquals(State.CONTESTED,scan(4,2,new View(){
            public Tile read(int x,int z){return r.read(x,z);}
            public boolean enemyInside(Map<Cell,Integer> cells){return false;}
        }).state());
    }
    @Test void streetAndBuildingEligibilityYieldToLocalShelterButNeverOverrideScope(){
        var r=new TestRoom();var living=r.run();
        assertEquals(Priority.LIVING,priority(Zone.CELLAR,living));
        assertEquals(Priority.OUT_OF_SCOPE,priority(Zone.EXCLUDED,living));
        assertEquals(Priority.OUT_OF_SCOPE,priority(Zone.OUTSIDE,living));
        r.light=0;var dark=r.run();
        assertEquals(Priority.INTERIOR_WATCH,priority(Zone.CELLAR,dark));
        assertEquals(Priority.BUILDING_WATCH,priority(Zone.BUILDING,dark));
        assertEquals(Priority.STREET_WATCH,priority(Zone.STREET,dark));
        assertEquals(Priority.BASELINE,priority(Zone.PARK,dark));
        assertEquals(Priority.UNKNOWN,priority(Zone.BUILDING,Result.NONE));
    }
}
