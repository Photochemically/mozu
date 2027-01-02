package dev.expedition.exchange;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import static dev.expedition.exchange.RegionPaths.*;
import static dev.expedition.exchange.RouteWalk.Change.*;

class RegionPathsTest {
    private final BlockPos feet=new BlockPos(-3,52,-1);
    private final Route sea=RegionSite.candidate(Kind.SEA,feet,63,0);
    private final Route ash=RegionSite.candidate(Kind.ASH,feet,63,1);
    @Test void oldAndNewWorldFlagsGrantOnlyTheirOwnRegion(){
        for(int bits=0;bits<16;bits++){
            var state=new WorldChapter();
            for(var mark:WorldChapter.Mark.values())if((bits&mark.bit)!=0)state.win(mark);
            var loaded=WorldChapter.read(state.save(new CompoundTag()));
            assertEquals((bits&1)!=0,RegionVisits.available(loaded,Kind.SEA));
            assertEquals((bits&2)!=0,RegionVisits.available(loaded,Kind.ASH));
            assertFalse(RegionVisits.available(loaded,null));
        }
        assertFalse(RegionVisits.available(WorldChapter.read(new CompoundTag()),Kind.SEA));
    }
    @Test void candidateFootprintStaysInOneLoadedChunkEvenAtNegativeCoordinates(){
        for(var kind:Kind.values())for(int x:new int[]{-17,-16,-1,0,15,16,255})for(int i=0;i<36;i++){
            var p=new BlockPos(x,60,-x);
            var r=RegionSite.candidate(kind,p,63,i);
            assertTrue(r.valid());assertEquals(Area.of(kind,p),r.area());
            assertEquals(kind==Kind.SEA?4:0,r.point(2).getY()-r.start().getY());
            for(int j=0;j<=8;j++)for(int side=-1;side<=1;side++){
                var tile=r.at(j,side);
                assertEquals(p.getX()>>4,tile.getX()>>4);assertEquals(p.getZ()>>4,tile.getZ()>>4);
            }
        }
    }
    @Test void everyTileAndBothMarginsMustRemainClear(){
        for(var r:new Route[]{sea,ash}){
            assertTrue(RegionSite.corridor(r,p->true));
            for(int i=0;i<=8;i++)for(int j=-1;j<=1;j++){
                var blocked=r.at(i,j);
                assertFalse(RegionSite.corridor(r,p->!p.equals(blocked)));
            }
        }
        assertFalse(RegionSite.corridor(new Route(Kind.SEA,new BlockPos(15,30,3),0),p->true));
    }
    @Test void districtIsSharedButDifferentDimensionsNeverCollide(){
        var paths=new RegionPaths();assertFalse(paths.isDirty());
        assertTrue(paths.settle(sea));assertTrue(paths.isDirty());
        assertFalse(paths.settle(sea));assertTrue(paths.settle(ash));
        assertFalse(paths.settle(RegionSite.candidate(Kind.SEA,feet.east(-16),63,3)));
        var tag=paths.save(new CompoundTag());
        var copy=RegionPaths.read(tag);
        assertTrue(copy.valid());assertFalse(copy.isDirty());
        assertEquals(sea,copy.known(sea.area()));assertEquals(ash,copy.known(ash.area()));
        assertEquals(tag,copy.save(new CompoundTag()));
        assertTrue(copy.settle(RegionSite.candidate(Kind.SEA,feet.east(64),63,0)));
    }
    @Test void unknownCorruptedOrDuplicatedRoutesAreNeverOverwritten(){
        var paths=new RegionPaths();paths.settle(sea);
        for(int i=0;i<6;i++){
            var tag=paths.save(new CompoundTag());
            var list=tag.getList("paths",Tag.TAG_COMPOUND);
            var row=list.getCompound(0);
            switch(i){
                case 0->tag.putInt("schema",9);
                case 1->row.putString("kind","end");
                case 2->row.putInt("direction",9);
                case 3->row.putLong("start",new BlockPos(15,51,0).asLong());
                case 4->list.add(row.copy());
                case 5->row.putString("unrecognized","preserve");
            }
            var copy=RegionPaths.read(tag);
            assertFalse(copy.valid());assertFalse(copy.settle(ash));assertFalse(copy.isDirty());
            assertNull(copy.known(sea.area()));assertEquals(tag,copy.save(new CompoundTag()));
        }
    }
    @Test void aRestoredEndCanBeUsedWithoutTraversingButCannotCompleteTheTrial(){
        var visitor=new RouteWalk();
        assertFalse(visitor.arrive(false,2));assertFalse(visitor.arrive(true,2));
        assertFalse(visitor.arrive(true,-1));assertTrue(visitor.arrive(true,2));
        assertFalse(visitor.arrive(true,2));assertEquals(NONE,visitor.visit(100,2));
        assertEquals(0,visitor.next());
    }
    @Test void noSkippingNoSharedCreditNoDuplicateBuff(){
        var a=new RouteWalk();var b=new RouteWalk();
        assertEquals(NONE,a.visit(0,1));assertEquals(START,a.visit(0,0));
        assertEquals(NONE,a.visit(1,2));assertEquals(NONE,b.visit(2,1));
        assertEquals(HALF,a.visit(5,1));assertEquals(START,b.visit(60,0));
        assertEquals(FINISH,a.visit(399,2));assertEquals(NONE,b.visit(399,2));
        assertEquals(EXPIRE,b.visit(460,1));assertEquals(0,b.next());
        assertEquals(NONE,a.visit(400,2));assertEquals(NONE,a.visit(1598,0));
        assertEquals(START,a.visit(1599,0));assertEquals(START,b.visit(1600,0));
    }
    @Test void routeScopeAndNominationAreIndependentOfObservationOrder(){
        for(long seed:new long[]{0,743,Long.MIN_VALUE,Long.MAX_VALUE})for(int n=-8;n<=8;n++){
            int seaCount=0,ashCount=0;
            for(int x=2*n;x<=2*n+1;x++)for(int z=-2*n;z<=-2*n+1;z++){
                if(RegionSite.chosen(Kind.SEA,x,z,seed))seaCount++;
                if(RegionSite.chosen(Kind.ASH,x,z,seed))ashCount++;
            }
            assertEquals(1,seaCount);assertEquals(2,ashCount);
        }
        assertTrue(RegionSite.structure(Kind.SEA,"minecraft","monument"));
        assertFalse(RegionSite.structure(Kind.ASH,"minecraft","monument"));
        assertTrue(RegionSite.structure(Kind.ASH,"minecraft","fortress"));
        assertFalse(RegionSite.structure(Kind.ASH,"other","fortress"));
        assertFalse(RegionSite.eligible(Kind.SEA,true,false,7,30));
        assertTrue(RegionSite.eligible(Kind.SEA,false,true,8,30));
        assertFalse(RegionSite.eligible(Kind.ASH,true,true,26,4));
        assertFalse(RegionSite.eligible(Kind.ASH,false,false,26,8));
        assertTrue(RegionSite.eligible(Kind.ASH,true,false,26,5));
    }
    @Test void lightsFollowTheRealCourseInAllDirections(){
        for(var k:Kind.values())for(int d=0;d<4;d++)for(int i=0;i<3;i++){
            var r=RegionSite.candidate(k,feet,63,d);
            var target=r.point(i).subtract(r.start());
            var parts=RegionScene.gates(r,i,false);
            assertTrue(parts.size()<=23);
            assertEquals(2,parts.stream().filter(p->p.block().equals("gold_block")).count());
            var marker=parts.stream().filter(p->p.w()>.85f && p.d()>.85f).findFirst().orElseThrow();
            assertEquals(target.getX(),marker.x());assertEquals(target.getZ(),marker.z());
            assertTrue(RouteWalk.near(.5,marker.y()-target.getY(),.5));
            assertFalse(RouteWalk.near(0,2,0));assertFalse(RouteWalk.near(1,0,1));
        }
    }
}
