package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.content.DungeonSpecJson;
import dev.expedition.bridge.diagnostics.AcceptanceFixtures;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.BoardingRouteSearch.Cell;
import dev.expedition.bridge.domain.InteriorBlockRules.Type;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.properties.SlabType;
import org.junit.jupiter.api.Test;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import java.io.ByteArrayInputStream;
import java.util.*;
import static dev.expedition.bridge.content.wda.BicTestSource.*;
import static dev.expedition.bridge.domain.BicPilot.*;
import static org.junit.jupiter.api.Assertions.*;

class HoundPilotTest {
    private static final WdaStructurePlanner.Environment ENV=
            new WdaStructurePlanner.Environment(64,8,6,8,IslandPlan.Surface.GRASS);

    @Test void onlyIsolatedMoundUsesThePinnedProfile() {
        var spec=HOUNDS.spec();
        var gates=AcceptanceFixtures.all().stream().filter(f->f.id().equals("bic_hounds_iii")).toList();
        assertEquals(1,gates.size());
        var gate=gates.get(0);
        assertEquals(spec,gate.choice().content());
        assertEquals(NaturalEntryPlan.Type.DARK_OAK,gate.door());
        assertEquals(3,gate.choice().tier());
        WdaBuildQueue.validateBeforeAllocation(gate.choice(),spec.target());
        var json=DungeonSpecJson.write(spec);
        assertEquals(spec,DungeonSpecJson.readSnapshot(spec.id(),json));
        assertThrows(IllegalArgumentException.class,()->DungeonSpecJson.readSnapshot(LOOKOUT.id,json));
        for(boolean enabled:List.of(true,false))
            assertThrows(IllegalArgumentException.class,()->new DungeonCatalog(enabled,List.of(spec),List.of(1,1,1,1,1)));
        assertFalse(NaturalGenerationRules.suppress(true,"minecraft:overworld","born_in_chaos_v1","mound_of_hounds"));
    }

    private static WdaTemplatePiece piece(Rotation rot) {
        var start=new BlockPos(7,63,-11);
        var mid=new BlockPos(2,0,2).rotate(rot).offset(start);
        return new WdaTemplatePiece(HOUNDS.template,start,rot,
                new BlockBounds(-2,0,-2,2,3,2).move(mid.getX(),mid.getY(),mid.getZ()),false);
    }

    @Test void noCompositeSubstituteOrShiftedRoot() {
        var p=piece(Rotation.NONE);
        assertThrows(IllegalArgumentException.class,()->HoundLayout.inspect(List.of(p,p),ENV));
        for(var wrong:List.of(new WdaTemplatePiece(p.id(),p.origin(),p.rotation(),p.bounds().expand(1),false),
                new WdaTemplatePiece(p.id(),p.origin().above(),p.rotation(),p.bounds().move(0,1,0),false),
                new WdaTemplatePiece(LOOKOUT.template,p.origin(),p.rotation(),p.bounds(),false),
                new WdaTemplatePiece(p.id(),p.origin(),p.rotation(),p.bounds(),true)))
            assertThrows(IllegalArgumentException.class,()->HoundLayout.inspect(List.of(wrong),ENV));
    }

    private static CompoundTag pinned() throws Exception {
        try(var jar=source()) {
            var refs=BicResources.forPilot(HOUNDS);
            checked(jar,"born_in_chaos_v1/worldgen/structure/mound_of_hounds.json",refs.structureSha());
            checked(jar,"born_in_chaos_v1/worldgen/template_pool/mound_of_hounds.json",refs.poolSha());
            var bytes=checked(jar,"born_in_chaos_v1/structures/mound_of_hounds.nbt",refs.templateSha());
            var nbt=NbtIo.readCompressed(new ByteArrayInputStream(bytes));
            assertEquals(List.of(5,4,5),ints(nbt,"size"));
            assertEquals(3,nbt.getList("entities",Tag.TAG_COMPOUND).size());
            return nbt;
        }
    }

    @Test void originalResidentsAreDistinctFromTheSpawnerAndLeader() throws Exception {
        var nbt=pinned();
        for(String id:List.of(HoundLayout.RESIDENT,TowerCageSite.HOUND.entity))
            assertThrows(IllegalArgumentException.class,()->BicResources.checkRegistrations(nbt,x->true,x->!id.equals(x)));
        for(var rot:Rotation.values()) {
            var layout=HoundLayout.inspect(List.of(piece(rot)),ENV).move(-73,8,39);
            var actual=new ArrayList<BicLayout.Spawn>();
            for(Tag row:nbt.getList("entities",Tag.TAG_COMPOUND)) {
                var n=(CompoundTag)row;
                var pos=n.getList("pos",Tag.TAG_DOUBLE);
                var data=n.getCompound("nbt");
                assertTrue(data.getBoolean("PersistenceRequired"));
                actual.add(new BicLayout.Spawn(layout.block((int)pos.getDouble(0),(int)pos.getDouble(1),
                        (int)pos.getDouble(2)),data.getString("id")));
            }
            assertTrue(layout.matchesEntities(actual));
            var spec=ExternalSiteBatch.spec(TowerRoutes.HOUNDS,true,true);
            for(int tier=1;tier<=5;tier++){
                int n=HoundLayout.residents(spec,tier);
                var residents=actual.stream().filter(s->layout.keep(s.feet(),n)).toList();
                assertTrue(layout.matches(residents,n));
                assertEquals(List.of(0,1,2,3,3).get(tier-1),residents.size());
                assertEquals(List.of(0,0,4,5,6).get(tier-1),HoundLayout.cageLimit(tier));
                var selection=new DungeonCatalog.Choice(tier,spec);
                for(var site:TowerCageSite.values())assertEquals(site==TowerCageSite.HOUND,site.matches(selection));
            }
            assertEquals(3,HoundLayout.residents(HOUNDS.spec(),3));
            assertThrows(IllegalStateException.class,()->layout.keep(layout.block(4,1,4),2));
            var first=actual.remove(0);
            assertFalse(layout.matchesEntities(actual));
            actual.add(new BicLayout.Spawn(first.feet(),TowerCageSite.HOUND.entity));
            assertFalse(layout.matchesEntities(actual));
            actual.set(2,actual.get(0));
            assertFalse(layout.matchesEntities(actual));
        }
    }

    @Test void sharedProcedureOnlyGetsOneOrdinaryHoundAttempt() {
        Object world=new Object();
        String ordinary="born_in_chaos_v1:dread_hound";
        var permit=new CagePredicate(world,TowerCageSite.HOUND.entity,-5,63,7,()->false);
        assertTrue(CagePredicate.evaluate(permit,()->{
            for(String id:List.of("born_in_chaos_v1:dire_hound_leader",HoundLayout.RESIDENT))
                assertFalse(CagePredicate.adapt(world,id,-5,63,7));
            assertFalse(CagePredicate.adapt(world,ordinary,-5,64,7));
            assertTrue(CagePredicate.adapt(world,ordinary,-5,63,7));
            return !CagePredicate.adapt(world,ordinary,-5,63,7);
        }));
        assertFalse(CagePredicate.adapt(world,ordinary,-5,63,7));
    }

    private static Cell cell(BlockPos p){return new Cell(p.getX(),p.getY(),p.getZ());}

    private static Set<Cell> build(HoundLayout layout,BlockBounds nativeBox) {
        var blocks=new HashSet<Cell>();
        var b=layout.shelter();
        for(int x=b.minX()>>4;x<=b.maxX()>>4;x++)for(int z=b.minZ()>>4;z<=b.maxZ()>>4;z++) {
            var clip=new BoundingBox(x*16,-64,z*16,x*16+15,319,z*16+15);
            layout.masonry(clip,(p,trim)->{
                assertTrue(clip.isInside(p));
                assertTrue(b.contains(p.getX(),p.getY(),p.getZ()));
                assertFalse(nativeBox.contains(p.getX(),p.getY(),p.getZ()));
                assertTrue(blocks.add(cell(p)),"double write");
            });
        }
        return blocks;
    }

    @Test void everyCageFootprintIsScreenedFromDirectDaylight() {
        for(var rot:Rotation.values()) {
            var p=piece(rot);
            var h=HoundLayout.inspect(List.of(p),ENV).move(-10,11,10);
            var walls=build(h,p.bounds().move(-10,11,10));
            var c=h.at(2,0,2);
            // Conservative horizontal distance from every exterior cell at feet level. Ignore the
            // native obstacles. A solid ceiling and screen throughout the body height preclude shortcuts.
            Set<Cell> sky=new HashSet<>();
            for(int x=-11;x<=11;x++)for(int z=-11;z<=11;z++) {
                if(Math.max(Math.abs(x),Math.abs(z))==11)sky.add(c.move(x,1,z));
                else {
                    assertTrue(walls.contains(c.move(x,5,z)));
                    if(walls.contains(c.move(x,1,z)))for(int y=2;y<=4;y++)assertTrue(walls.contains(c.move(x,y,z)));
                }
            }
            for(int i=0;i<14;i++)for(var start:Set.copyOf(sky)) {
                for(var next:List.of(start.move(1,0,0),start.move(-1,0,0),start.move(0,0,1),start.move(0,0,-1)))
                    if(Math.abs(next.x()-c.x())<=10 && Math.abs(next.z()-c.z())<=10 && !walls.contains(next))sky.add(next);
            }
            var cage=h.at(2,0,3);
            assertTrue(sky.contains(c.move(9,1,0)));
            for(int x=-4;x<=4;x++)for(int z=-4;z<=4;z++)assertFalse(sky.contains(cage.move(x,1,z)));
        }
    }

    @Test void realMoundReachableFromExitAndChangedCageOrSealedDoorRejected() throws Exception {
        var nbt=pinned();
        for(var rot:Rotation.values()) {
            var piece=piece(rot);
            var h=HoundLayout.inspect(List.of(piece),ENV).move(-25,16,28);
            var box=piece.bounds().move(-25,16,28);
            var island=new IslandPlan(IslandPlan.union(box.expand(12),h.shelter()),80,8,6,8,IslandPlan.Surface.GRASS);
            var walls=build(h,box);
            var ground=new HashMap<Cell,Type>();
            var tiles=new HashMap<Cell,CompoundTag>();
            var palette=nbt.getList("palette",Tag.TAG_COMPOUND);
            for(Tag tag:nbt.getList("blocks",Tag.TAG_COMPOUND)) {
                var row=(CompoundTag)tag;
                var xyz=ints(row,"pos");
                var at=h.at(xyz.get(0),xyz.get(1),xyz.get(2));
                var id=palette.getCompound(row.getInt("state")).getString("Name");
                ground.put(at,InteriorBlockRules.classify(id,"",false,row.contains("nbt")));
                if(id.equals("minecraft:spawner"))tiles.put(at,row.getCompound("nbt").copy());
            }
            var probe=new TowerRoute.Probe(){
                public boolean slab(Cell p,SlabType half){throw new AssertionError();}
                public Type at(Cell p) {
                    if(walls.contains(p))return Type.BLOCKED;
                    return ground.getOrDefault(p,p.y()==79?Type.SUPPORT:Type.AIR);
                }
                public CompoundTag saved(Cell p) {return Objects.requireNonNull(tiles.get(p));}
            };
            int budget=5000;
            var step=h.survey(probe,island,1);
            while(!step.getAsBoolean())assertTrue(--budget>0);
            var c=h.at(2,0,2);
            for(int z=-1;z<=1;z++)walls.add(c.move(10,1,z));
            var blocked=h.survey(probe,island,1);
            assertThrows(IllegalStateException.class,()->{
                for(int i=0;i<5000;i++)if(blocked.getAsBoolean())fail("Walked through sealed door");
                fail("Unbounded survey");
            });
            tiles.get(h.at(2,0,3)).putBoolean("ignore_light",true);
            assertThrows(IllegalStateException.class,()->h.survey(probe,island,1));
        }
    }
}
