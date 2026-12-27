package dev.expedition.bridge.portal;

import static dev.expedition.bridge.portal.GarrisonRoute.*;
import static org.junit.jupiter.api.Assertions.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

class GarrisonRouteTest {
    @Test void normalizeTheLandingBeforeQueueAdmission(){
        var low=new BlockPos(193,63,229);
        var step=low.east(2).above();
        assertFalse(surveyedCandidate(low,step,p->Cell.CLEAR));
        assertTrue(surveyedCandidate(low,step,p->p.equals(step)?Cell.HALF:Cell.CLEAR));
        assertFalse(surveyedCandidate(low,step.above(),p->p.equals(low)?Cell.HALF:Cell.CLEAR));
        assertTrue(surveyedCandidate(low,low.east(21).above(9),p->fail("no block read")));
        assertFalse(surveyedCandidate(low,low.east(29).above(),p->fail("outside radius")));
        assertTrue(surveyedCandidate(low,low.above(11),p->p.equals(low)?Cell.HALF:Cell.CLEAR));
        assertFalse(surveyedCandidate(low,low.above(10),p->p.equals(low.above(10))?Cell.HALF:Cell.CLEAR));
    }
    static final BlockPos A=BlockPos.ZERO,B=A.above(4);
    // Both floors overlap. Reaching the upper ward requires leaving the
    // target column, walking along the ascending side and turning back.
    static Terrain hall(Set<BlockPos> blocked){
        var floors=new HashSet<BlockPos>();
        for(int x=0;x<=6;x++)floors.add(B.east(x).below());
        for(int x=0;x<=2;x++)floors.add(A.east(x).below());
        for(int z=1;z<=4;z++)floors.add(A.east(z+1).south().above(z-1));
        floors.add(A.east(1).south().below());
        return p->blocked.contains(p)?Cell.BLOCKED:floors.contains(p)?Cell.FLOOR:Cell.CLEAR;
    }
    @Test void switchbackBothWaysUsesOnlySupportedCardinalSteps(){
        for(var start:List.of(A,B)){
            var end=start==A?B:A;
            var t=hall(Set.of());
            var plan=search(t,start,end);
            assertFalse(plan.steps().isEmpty());
            var prev=start;
            for(var p:plan.steps()){
                assertTrue(edge(t,prev,p));prev=p;
            }
            assertEquals(end.getY(),prev.getY());
            assertTrue(end.distSqr(prev)<=1);
        }
    }
    @Test void noHeadClipVoidOrFabricatedRoute(){
        for(var bad:List.of(A.east(3).south().above(2),A.east(3).south().above(),A.east(2).south().above(3))){
            assertTrue(search(hall(Set.of(bad)),A,B).steps().isEmpty());
            assertTrue(search(hall(Set.of(bad)),B,A).steps().isEmpty());
        }
        assertFalse(edge(hall(Set.of()),A,A.east().south()));
        assertFalse(edge(hall(Set.of()),A,B));
    }
    @Test void liveStairsMustStillFitTheApproachAfterAPlayerEdit(){
        var high=A.east().above();
        var map=new HashMap<BlockPos,Cell>();
        map.put(A.below(),Cell.FLOOR);map.put(high.below(),Cell.FLOOR);
        Terrain terrain=p->map.getOrDefault(p,Cell.CLEAR);
        assertTrue(stillWalkable(terrain,A,high));
        assertTrue(stillWalkable(terrain,high,A));
        map.put(A.above(2),Cell.BLOCKED);
        assertTrue(stand(terrain,high));
        assertFalse(stillWalkable(terrain,A,high));assertFalse(stillWalkable(terrain,high,A));
        map.remove(A.above(2));map.remove(A.below());
        assertFalse(stillWalkable(terrain,A,high));
        map.put(A.below(),Cell.HALF);
        assertFalse(stillWalkable(terrain,A,high));
        map.put(high.below(),Cell.HALF);
        assertTrue(stillWalkable(terrain,A,high));
    }
    @Test void sealedFloorDoesNotReturnPartialPathOrScanForever(){
        var plan=search(p->p.getY()==3||p.getY()==-1?Cell.FLOOR:Cell.CLEAR,A,B);
        assertTrue(plan.limited());assertEquals(MAX_VISITS,plan.visited());assertTrue(plan.steps().isEmpty());
        assertEquals(0,search(p->fail("out of range"),A,B.above(7)).visited());
    }
    static UUID id(int n){return new UUID(0,n);}
    @Test void crowdedPocketsRotateRefreshAndExpireWithoutExtraPathRequests(){
        var queue=new GarrisonRoute.Queue();
        for(int k=1;k<=4;k++)for(int u=1;u<=4;u++)queue.offer(new Ticket(id(k),id(u),id(8),0));
        var order=new ArrayList<UUID>();
        queue.offer(new Ticket(id(1),id(1),id(9),1));
        for(int tick=1;tick<=2;tick++){
            queue.run(tick,t->{
                order.add(t.pocket());assertEquals(id(8),t.target());
                if(t.pocket().equals(id(1)))assertEquals(id(2),t.unit());
                return Outcome.BLOCKED;
            });
            queue.run(tick,t->fail("same tick"));
        }
        assertEquals(List.of(id(1),id(2),id(3),id(4)),order);
        // The retargeted guard now belongs to a second player queue. Its
        // refreshed request is still valid at tick 10, unlike the old group.
        queue.run(10,t->{
            assertEquals(id(1),t.pocket());assertEquals(id(1),t.unit());
            assertEquals(id(9),t.target());return Outcome.BLOCKED;
        });
        assertEquals(Map.of(Outcome.BLOCKED,2L),queue.stops(id(1)));
        assertEquals(1,queue.stats(id(2)).stale());
        assertEquals(new Stats(4,2,0,0,2,0,0,0,0),queue.stats(id(1)));
    }

    @Test void aBottomSlabIsNotASpringboardForAOneAndAHalfBlockJump(){
        var slab=A.below();
        Terrain t=p->p.equals(slab)?Cell.HALF:p.equals(A.east())?Cell.FLOOR:Cell.CLEAR;
        assertEquals(A,node(t,slab));
        assertTrue(stand(t,A));assertTrue(stand(t,A.east().above()));
        assertFalse(edge(t,A,A.east().above()));
        assertFalse(edge(t,A.east().above(),A));
    }

    @Test void b3CompleteNineBlockFlightAndBothLandings(){
        // Z229 after the B3 fight. X194..210 alternate lower and double slabs.
        for(var rotation:net.minecraft.world.level.block.Rotation.values()){
            var cells=new HashMap<BlockPos,Cell>();
            for(int x=193;x<=217;x++){
                var p=new BlockPos(x,x==193?62:x>=211?71:63+(x-194)/2,229).rotate(rotation);
                cells.put(p,x>=194&&x<=210&&x%2==0?Cell.HALF:Cell.FLOOR);
            }
            Terrain t=p->cells.getOrDefault(p,Cell.CLEAR);
            var base=new BlockPos(193,63,229).rotate(rotation);
            for(int x:new int[]{211,217}){
                var platform=new BlockPos(x,72,229).rotate(rotation);
                assertTrue(base.distSqr(platform)>400);
                for(var from:List.of(base,platform)){
                    var to=from==base?platform:base;
                    assertTrue(candidate(from,to));assertTrue(inRange(from,to));
                    var plan=search(t,from,to);
                    // Downward, the last lower slab is a node above the destination.
                    assertEquals(x-(from==base?194:193),plan.steps().size());
                    assertTrue(plan.visited()<=MAX_VISITS);
                }
            }
            var half=new BlockPos(194,63,229).rotate(rotation);
            assertEquals(half.above(),node(t,half));
            cells.remove(new BlockPos(204,68,229).rotate(rotation));
            assertTrue(search(t,base,new BlockPos(211,72,229).rotate(rotation)).steps().isEmpty());
        }
        assertFalse(inRange(A,A.east(29).above(2)));
        assertFalse(inRange(A,A.east(28).above(11)));
        assertTrue(candidate(A,A.above(1)));
        assertFalse(inRange(A,A.above(1)));
    }
    @Test void actualAsylumStairwaySupportsBothDirectionsInAllRotations()throws Exception{
        var path=java.nio.file.Path.of("libs/DungeonsArise-1.20.x-2.1.58-release.jar");
        var hash=java.security.MessageDigest.getInstance("SHA-256").digest(java.nio.file.Files.readAllBytes(path));
        assertEquals("f8f1254dbe7ed7c1d5403f20361a36f0d0587c82b71313e3f427c7f1ce7c8a90",HexFormat.of().formatHex(hash));
        var cells=new HashMap<BlockPos,Cell>();
        try(var jar=new java.util.zip.ZipFile(path.toFile());
                var in=jar.getInputStream(jar.getEntry("data/dungeons_arise/structures/plague_asylum/plague_asylum_corridor_3_stairway.nbt"))){
            var root=net.minecraft.nbt.NbtIo.readCompressed(in);
            var palette=root.getList("palette",10);
            var blocks=root.getList("blocks",10);
            for(int i=0;i<blocks.size();i++){
                var block=blocks.getCompound(i);
                var pos=block.getList("pos",3);
                var state=palette.getCompound(block.getInt("state"));
                // Deliberately close everything except the actual timber stairway.
                var cell=switch(state.getString("Name")){
                    case "minecraft:air" -> Cell.CLEAR;
                    case "minecraft:spruce_planks" -> Cell.FLOOR;
                    case "minecraft:spruce_slab" -> state.getCompound("Properties").getString("type").equals("bottom")
                            ?Cell.HALF:Cell.FLOOR;
                    default -> Cell.BLOCKED;
                };
                cells.put(new BlockPos(pos.getInt(0),pos.getInt(1),pos.getInt(2)),cell);
            }
        }
        for(var r:net.minecraft.world.level.block.Rotation.values()){
            var rotated=new HashMap<BlockPos,Cell>();
            cells.forEach((p,c)->rotated.put(p.rotate(r),c));
            Terrain t=p->rotated.getOrDefault(p,Cell.BLOCKED);
            var bottom=new BlockPos(5,2,15).rotate(r);
            var top=new BlockPos(5,9,1).rotate(r);
            for(var start:List.of(bottom,top)){
                var end=start==top?bottom:top;
                var route=search(t,start,end);
                assertFalse(route.steps().isEmpty());
                assertTrue(route.steps().stream().filter(p->t.at(p.below())==Cell.HALF).count()>=5);
                var prev=start;
                for(var step:route.steps()){assertTrue(edge(t,prev,step));prev=step;}
                assertEquals(end.getY(),prev.getY());
                assertTrue(prev.distSqr(end)<=1);
                assertTrue(search(p->t.at(p)==Cell.HALF?Cell.BLOCKED:t.at(p),start,end).steps().isEmpty());
            }
        }
    }

    @Test void secondGuardPrefersOtherStairAndNarrowHallQueuesBehindLeader(){
        Terrain wide=p->{
            if(p.getX()<0||p.getX()>5||Math.abs(p.getZ())>1)return Cell.BLOCKED;
            if(p.getZ()==0&&p.getX()>0&&p.getX()<5)return Cell.BLOCKED;
            return p.getY()==Math.max(0,p.getX()-1)-1?Cell.FLOOR:Cell.CLEAR;
        };
        var end=A.east(5).above(4);
        var leader=search(wide,A,end);
        assertTrue(leader.steps().size()>3);
        var stalled=new Traffic();
        stalled.avoid(leader.steps().get(0));
        var other=search(wide,A,end,stalled);
        assertNotEquals(leader.steps().get(0),other.steps().get(0));
        assertFalse(stalled.yieldFirst(other.steps()));
        assertTrue(other.visited()<=MAX_VISITS);
        var traffic=new Traffic();
        traffic.occupy(leader.steps().get(0));
        traffic.lead(leader.steps().get(1));traffic.lead(leader.steps().get(2));
        var follower=search(wide,A,end,traffic);
        assertFalse(traffic.yieldFirst(follower.steps()));
        assertEquals(-leader.steps().get(0).getZ(),follower.steps().get(0).getZ());
        var narrow=hall(Set.of());
        var only=search(narrow,A,B);
        var queue=new Traffic();
        queue.avoid(only.steps().get(0));
        assertEquals(only.steps(),search(narrow,A,B,queue).steps());
        assertFalse(queue.yieldFirst(only.steps()));
        queue.lead(only.steps().get(0));
        assertTrue(queue.yieldFirst(search(narrow,A,B,queue).steps()));
        assertFalse(new Traffic().yieldFirst(only.steps()));
    }
    @Test void targetRotationDoesNotStarveSecondPlayerOrKeepFormerTarget(){
        var q=new GarrisonRoute.Queue();
        for(int i=1;i<=72;i++)q.offer(new Ticket(id(1),id(i),id(101),100));
        q.offer(new Ticket(id(1),id(72),id(102),100));
        q.offer(new Ticket(id(1),id(71),id(103),100));
        q.offer(new Ticket(id(1),id(71),id(103),101));
        var targets=new ArrayList<UUID>();
        for(int tick=101;tick<=104;tick++)q.run(tick,t->{
            targets.add(t.target());return Outcome.CONGESTED;
        });
        assertEquals(List.of(id(101),id(102),id(103),id(101)),targets);
        assertEquals(4,q.stats(id(1)).congested());
        assertEquals(68,q.stats(id(1)).pending());
        assertEquals(72,q.stats(id(1)).offered());
        for(int tick=110;tick<200;tick++)q.run(tick,t->fail("stale"));
        assertEquals(68,q.stats(id(1)).stale());
    }
    @Test void staleAssistedRouteYieldsToTargetMovementAndRetriesAreStaggered(){
        assertFalse(GarrisonPursuit.drifted(A,A.above()));
        assertTrue(GarrisonPursuit.drifted(A,A.below(2)));
        assertTrue(GarrisonPursuit.drifted(A,A.west(5)));
        var delays=new HashSet<Integer>();
        for(int n=0;n<72;n++)delays.add(GarrisonPursuit.delay(id(n)));
        assertEquals(20,delays.size());assertEquals(10,Collections.min(delays));assertEquals(29,Collections.max(delays));
    }
}
