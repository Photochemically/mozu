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
import java.io.ByteArrayInputStream;
import java.util.*;
import static dev.expedition.bridge.content.wda.BicTestSource.*;
import static dev.expedition.bridge.domain.BicPilot.*;
import static org.junit.jupiter.api.Assertions.*;

class DarkTowerPilotTest {
    private static final WdaStructurePlanner.Environment ENV =
            new WdaStructurePlanner.Environment(64,8,6,8,IslandPlan.Surface.GRASS);

    @Test void onlyIsolatedPlainsFixtureRoundTripsAndThreeOverworldVariantsStayNative() {
        var gates=AcceptanceFixtures.all().stream().filter(f->f.choice()!=null
                && f.choice().content().provider()==DungeonSpec.Provider.BIC).toList();
        assertEquals(BicPilot.values().length,gates.size());
        var f=gates.stream().filter(g->g.id().equals("bic_dark_tower_v")).findFirst().orElseThrow();
        var spec=f.choice().content();
        assertEquals("born_in_chaos_v1:dark_tower_plain",spec.target());
        assertEquals(DARK_TOWER.spec(),spec);
        assertEquals(5,f.choice().tier());
        assertEquals(NaturalEntryPlan.Type.CRIMSON,f.door());
        WdaBuildQueue.validateBeforeAllocation(f.choice(),spec.target());
        var json=DungeonSpecJson.write(spec);
        assertEquals(spec,DungeonSpecJson.readSnapshot(spec.id(),json));
        assertThrows(IllegalArgumentException.class,()->DungeonSpecJson.readSnapshot(CARAVAN.id,json));
        assertThrows(IllegalArgumentException.class,()->WdaBuildQueue.validateBeforeAllocation(f.choice(),CARAVAN.target));
        for(boolean enabled:List.of(false,true))
            assertThrows(IllegalArgumentException.class,()->new DungeonCatalog(enabled,List.of(spec),List.of(1,1,1,1,1)));
        for(String variant:List.of("plain","forest","taiga"))
            assertFalse(NaturalGenerationRules.suppress(true,"minecraft:overworld","born_in_chaos_v1","dark_tower_"+variant));
        for(String target:List.of("born_in_chaos_v1:dark_tower_forest",DARK_TOWER.template,CARAVAN.target))
            assertThrows(IllegalArgumentException.class,()->new DungeonSpec(spec.id(),spec.provider(),target,Set.of(5),1,spec.environment(),1));
        assertThrows(IllegalArgumentException.class,()->new DungeonSpec(spec.id(),spec.provider(),spec.target(),Set.of(1,5),1,spec.environment(),1));
        assertThrows(IllegalArgumentException.class,()->new DungeonSpec(spec.id(),spec.provider(),spec.target(),Set.of(5),1,spec.environment(),2));
    }

    @Test void processorsCannotBypassTemplateOrProfileBinding() throws Exception {
        var tag=TagParser.parseTag("{location:\"born_in_chaos_v1:dark_tower\",processors:[{processor_type:\"minecraft:block_ignore\",blocks:[{Name:\"minecraft:structure_block\"}]}]}");
        assertTrue(BicResources.forPilot(DARK_TOWER).originalElement(tag));
        assertFalse(BicResources.forPilot(CARAVAN).originalElement(tag));
        tag.getList("processors",Tag.TAG_COMPOUND).getCompound(0).putString("processor_type","minecraft:gravity");
        assertFalse(BicResources.DARK_TOWER.originalElement(tag));
    }

    private static WdaTemplatePiece piece(Rotation rotation) {
        var p=new BlockPos(3,63,-7);
        var end=new BlockPos(20,47,20).rotate(rotation).offset(p);
        return new WdaTemplatePiece(DARK_TOWER.template,p,rotation,new BlockBounds(Math.min(3,end.getX()),63,
                Math.min(-7,end.getZ()),Math.max(3,end.getX()),110,Math.max(-7,end.getZ())),false);
    }

    @Test void exactFrameAndHeightAreRequiredBeforeReservation() {
        var p=piece(Rotation.CLOCKWISE_90);
        assertThrows(IllegalArgumentException.class,()->DarkTowerLayout.inspect(List.of(),ENV));
        assertThrows(IllegalArgumentException.class,()->DarkTowerLayout.inspect(List.of(p,p),ENV));
        for(var wrong:List.of(new WdaTemplatePiece(p.id(),p.origin(),p.rotation(),p.bounds(),true),
                new WdaTemplatePiece(CARAVAN.template,p.origin(),p.rotation(),p.bounds(),false),
                new WdaTemplatePiece(p.id(),p.origin().above(),p.rotation(),p.bounds().move(0,1,0),false),
                new WdaTemplatePiece(p.id(),p.origin(),p.rotation(),p.bounds().expand(1),false)))
            assertThrows(IllegalArgumentException.class,()->DarkTowerLayout.inspect(List.of(wrong),ENV));
    }

    private static CompoundTag original() throws Exception {
        var resources=BicResources.forPilot(DARK_TOWER);
        try(var jar=source()) {
            checked(jar,"born_in_chaos_v1/worldgen/structure/dark_tower_plain.json",resources.structureSha());
            checked(jar,"born_in_chaos_v1/worldgen/template_pool/dark_tower_plain.json",resources.poolSha());
            checked(jar,BicResources.STAGE_LOOT.replace(':','/'),BicResources.STAGE_SHA);
            assertEquals(4,resources.loot().size());
            for(var id:resources.loot().keySet())
                checked(jar,"minecraft/loot_tables/chests/"+id+".json",resources.loot().get(id));
            byte[] bytes=checked(jar,"born_in_chaos_v1/structures/dark_tower.nbt",resources.templateSha());
            var nbt=NbtIo.readCompressed(new ByteArrayInputStream(bytes));
            assertEquals(List.of(21,48,21),ints(nbt,"size"));
            return nbt;
        }
    }

    @Test void familyAndCageDependenciesAreCheckedSeparately() throws Exception {
        var nbt=original();
        for(String id:List.of(BossEncounter.STAGE_TWO,PocketPopulation.BABY,PocketPopulation.IMP))
            assertThrows(IllegalArgumentException.class,()->DarkTowerLayout.checkFamily(s->!id.equals(s)));
        for(String id:List.of(BossEncounter.TOWER_CALLER,"born_in_chaos_v1:baby_skeleton","minecraft:vex"))
            assertThrows(IllegalArgumentException.class,()->BicResources.checkRegistrations(nbt,s->true,s->!id.equals(s)));
    }

    @Test void realSourceAllRotationsAndMissingResidents() throws Exception {
        var nbt=original();
        for(var rotation:Rotation.values()) {
            var probe=new Source(nbt,rotation);
            probe.survey();
            var actual=new ArrayList<BicLayout.Spawn>();
            for(Tag tag:nbt.getList("entities",Tag.TAG_COMPOUND)) {
                var e=(CompoundTag)tag;
                var pos=e.getList("pos",Tag.TAG_DOUBLE);
                var p=probe.rotated((int)pos.getDouble(0),(int)pos.getDouble(1),(int)pos.getDouble(2));
                String id=e.getCompound("nbt").getString("id");
                assertTrue(EncounterPolicy.keepsTemplateEntity(DARK_TOWER.spec(),5,id));
                actual.add(new BicLayout.Spawn(new BlockPos(p.x(),p.y(),p.z()),id));
            }
            assertEquals(11,actual.size());
            assertEquals(1,Collections.frequency(actual,probe.tower.boss()));
            assertTrue(probe.tower.matchesEntities(actual));
            var lost=actual.remove(0);
            assertFalse(probe.tower.matchesEntities(actual));
            actual.add(new BicLayout.Spawn(lost.feet().above(),lost.id()));
            assertFalse(probe.tower.matchesEntities(actual));
            actual.set(10,actual.get(0));
            assertFalse(probe.tower.matchesEntities(actual));
        }
    }

    @Test void spiralLandingsWebAndExitCannotBeObstructedOrSilentlyRemoved() throws Exception {
        var probe=new Source(original(),Rotation.CLOCKWISE_90);
        var t=probe.tower;
        probe.survey();
        for(var p:List.of(t.at(2,1,10),t.at(5,1,10),t.at(7,2,10),t.at(9,2,10),t.at(9,16,10),t.at(9,5,11),
                t.at(11,27,10),t.at(11,28,9),t.at(11,30,9),t.at(6,28,9),t.at(5,13,6),
                t.at(4,23,12),probe.island.perimeterSites(1).get(0))) {
            probe.blocked=p;
            assertThrows(IllegalStateException.class,probe::survey,p.toString());
        }
    }

    @Test void everyChestCageAndStockedBarrelIsReadWithoutUnpackingLoot() throws Exception {
        var probe=new Source(original(),Rotation.CLOCKWISE_180);
        var before=new HashMap<Cell,CompoundTag>();
        probe.entities.forEach((p,tag)->before.put(p,tag.copy()));
        probe.survey();
        assertEquals(before,probe.entities);
        int chests=0,cages=0,barrels=0;
        for(var entry:before.entrySet()) {
            var p=entry.getKey();
            var tag=probe.saved(p);
            switch(tag.getString("id")) {
                case "minecraft:chest" -> { tag.putString("LootTable","minecraft:empty"); chests++; }
                case "minecraft:mob_spawner" -> { tag.remove("SpawnData"); cages++; }
                case "minecraft:barrel" -> {
                    if(tag.getList("Items",Tag.TAG_COMPOUND).isEmpty())continue;
                    tag.remove("Items"); barrels++;
                }
                default -> { continue; }
            }
            assertThrows(IllegalStateException.class,probe::survey,p.toString());
            probe.entities.put(p,entry.getValue().copy());
        }
        assertEquals(List.of(9,8,13),List.of(chests,cages,barrels));
        probe.saved(probe.tower.at(6,20,10)).remove("SpawnPotentials");
        assertThrows(IllegalStateException.class,probe::survey);
    }

    private static final class Source implements DarkTowerRoute.Probe {
        final Map<Cell,CompoundTag> blocks=new HashMap<>(),entities=new HashMap<>();
        final DarkTowerLayout tower;
        final IslandPlan island;
        Cell blocked;

        Source(CompoundTag nbt,Rotation rot) {
            var p=piece(rot);
            tower=DarkTowerLayout.inspect(List.of(p),ENV).move(-128,32,71);
            island=new IslandPlan(p.bounds().move(-128,32,71),96,8,6,8,IslandPlan.Surface.GRASS);
            var palette=nbt.getList("palette",Tag.TAG_COMPOUND);
            for(Tag tag:nbt.getList("blocks",Tag.TAG_COMPOUND)) {
                var b=(CompoundTag)tag;
                var pos=ints(b,"pos");
                var cell=rotated(pos.get(0),pos.get(1),pos.get(2));
                assertNull(blocks.put(cell,palette.getCompound(b.getInt("state"))));
                if(b.contains("nbt"))entities.put(cell,b.getCompound("nbt").copy());
            }
            assertEquals(21168,blocks.size());
        }
        Cell rotated(int x,int y,int z) {
            var origin=new Cell(-125,95,64);
            return switch(tower.rotation()) {
                case NONE -> origin.move(x,y,z);
                case CLOCKWISE_90 -> origin.move(-z,y,x);
                case CLOCKWISE_180 -> origin.move(-x,y,-z);
                case COUNTERCLOCKWISE_90 -> origin.move(z,y,-x);
            };
        }
        public Type at(Cell p) {
            if(p.equals(blocked))return Type.BLOCKED;
            var b=blocks.get(p);
            if(b==null)return p.y()<=tower.origin().getY()?Type.SUPPORT:Type.AIR;
            var props=b.getCompound("Properties");
            return InteriorBlockRules.classify(b.getString("Name"),props.getString("type"),props.getString("half"),
                    "true".equals(props.getString("waterlogged")),entities.containsKey(p));
        }
        public boolean slab(Cell p,SlabType half) {
            var b=blocks.get(p);
            if(p.equals(blocked) || b==null || !b.getString("Name").equals("minecraft:dark_oak_slab"))return false;
            var props=b.getCompound("Properties");
            return half.getSerializedName().equals(props.getString("type"))
                    && !"true".equals(props.getString("waterlogged"));
        }
        public boolean stair(Cell p,net.minecraft.core.Direction expected) {
            if(!block(p,"born_in_chaos_v1:black_argillite_brick_stairs_n"))return false;
            var props=blocks.get(p).getCompound("Properties");
            var dir=net.minecraft.core.Direction.byName(props.getString("facing"));
            return dir!=null && tower.rotation().rotate(dir)==expected && props.getString("half").equals("bottom")
                    && props.getString("shape").equals("straight") && props.getString("waterlogged").equals("false");
        }
        public boolean floor(Cell p) {
            var state=blocks.get(p);
            return !p.equals(blocked) && state!=null && state.getString("Name").contains("black_argillite_");
        }
        public boolean block(Cell p,String id) {
            return !p.equals(blocked) && blocks.containsKey(p) && id.equals(blocks.get(p).getString("Name"));
        }
        public CompoundTag saved(Cell p) { return entities.getOrDefault(p,new CompoundTag()); }
        void survey() {
            var route=new DarkTowerRoute(tower,island,1,this);
            for(int i=0;i<2200;i++)if(route.getAsBoolean())return;
            fail("Unbounded perimeter or spiral survey");
        }
    }
}
