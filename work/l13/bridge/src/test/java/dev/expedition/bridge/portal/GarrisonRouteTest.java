package dev.expedition.bridge.portal;

import static dev.expedition.bridge.portal.GarrisonRoute.*;
import static org.junit.jupiter.api.Assertions.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

class GarrisonRouteTest {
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
                order.add(t.pocket());if(t.pocket().equals(id(1)))assertEquals(id(9),t.target());
                return Outcome.BLOCKED;
            });
            queue.run(tick,t->fail("same tick"));
        }
        assertEquals(List.of(id(1),id(2),id(3),id(4)),order);
        queue.run(10,t->fail("stale"));
        assertEquals(new Stats(4,2,1,0,1,0,0,0),queue.stats(id(1)));
    }

    @Test void aBottomSlabIsNotASpringboardForAOneAndAHalfBlockJump(){
        var slab=A.below();
        Terrain t=p->p.equals(slab)?Cell.HALF:p.equals(A.east())?Cell.FLOOR:Cell.CLEAR;
        assertEquals(A,node(t,slab));
        assertTrue(stand(t,A));assertTrue(stand(t,A.east().above()));
        assertFalse(edge(t,A,A.east().above()));
        assertFalse(edge(t,A.east().above(),A));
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
}
