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

class LookoutPilotTest {
    private static final WdaStructurePlanner.Environment ENV =
            new WdaStructurePlanner.Environment(64,8,6,8,IslandPlan.Surface.GRASS);

    @Test void onlyIsolatedPlainsFixtureRoundTripsAndBothOverworldVariantsStayNative() {
        var gates=AcceptanceFixtures.all().stream().filter(f->f.choice()!=null
                && f.choice().content().provider()==DungeonSpec.Provider.BIC).toList();
        assertEquals(BicPilot.values().length,gates.size());
        var f=gates.stream().filter(g->g.id().equals("bic_lookout_iv")).findFirst().orElseThrow();
        var spec=f.choice().content();
        assertEquals("born_in_chaos_v1:observation_tower_plains",spec.target());
        assertEquals(LOOKOUT.spec(),spec);
        assertEquals(4,f.choice().tier());
        assertEquals(NaturalEntryPlan.Type.WARPED,f.door());
        WdaBuildQueue.validateBeforeAllocation(f.choice(),spec.target());
        var json=DungeonSpecJson.write(spec);
        assertEquals(spec,DungeonSpecJson.readSnapshot(spec.id(),json));
        assertThrows(IllegalArgumentException.class,()->DungeonSpecJson.readSnapshot(CARAVAN.id,json));
        assertThrows(IllegalArgumentException.class,()->WdaBuildQueue.validateBeforeAllocation(f.choice(),CARAVAN.target));
        for(boolean enabled:List.of(false,true))
            assertThrows(IllegalArgumentException.class,()->new DungeonCatalog(enabled,List.of(spec),List.of(1,1,1,1,1)));
        for(String variant:List.of("plains","forest"))
            assertFalse(NaturalGenerationRules.suppress(true,"minecraft:overworld","born_in_chaos_v1","observation_tower_"+variant));
        for(String target:List.of("born_in_chaos_v1:observation_tower_forest",LOOKOUT.template,CARAVAN.target))
            assertThrows(IllegalArgumentException.class,()->new DungeonSpec(spec.id(),spec.provider(),target,Set.of(4),1,spec.environment(),1));
        assertThrows(IllegalArgumentException.class,()->new DungeonSpec(spec.id(),spec.provider(),spec.target(),Set.of(1,4),1,spec.environment(),1));
        assertThrows(IllegalArgumentException.class,()->new DungeonSpec(spec.id(),spec.provider(),spec.target(),Set.of(4),1,spec.environment(),2));
    }

    @Test void processorsCannotBypassTemplateOrProfileBinding() throws Exception {
        var tag=TagParser.parseTag("{location:\"born_in_chaos_v1:lookout_tower\",processors:[{processor_type:\"minecraft:block_ignore\",blocks:[{Name:\"minecraft:structure_block\"}]}]}");
        assertTrue(BicResources.forPilot(LOOKOUT).originalElement(tag));
        assertFalse(BicResources.forPilot(CARAVAN).originalElement(tag));
        tag.getList("processors",Tag.TAG_COMPOUND).getCompound(0).putString("processor_type","minecraft:gravity");
        assertFalse(BicResources.LOOKOUT.originalElement(tag));
    }

    private static WdaTemplatePiece piece(Rotation rotation) {
        var p=new BlockPos(3,63,-7);
        var end=new BlockPos(12,47,12).rotate(rotation).offset(p);
        return new WdaTemplatePiece(LOOKOUT.template,p,rotation,new BlockBounds(Math.min(3,end.getX()),63,
                Math.min(-7,end.getZ()),Math.max(3,end.getX()),110,Math.max(-7,end.getZ())),false);
    }

    @Test void exactFrameAndHeightAreRequiredBeforeReservation() {
        var p=piece(Rotation.CLOCKWISE_90);
        assertThrows(IllegalArgumentException.class,()->LookoutLayout.inspect(List.of(),ENV));
        assertThrows(IllegalArgumentException.class,()->LookoutLayout.inspect(List.of(p,p),ENV));
        for(var wrong:List.of(new WdaTemplatePiece(p.id(),p.origin(),p.rotation(),p.bounds(),true),
                new WdaTemplatePiece(CARAVAN.template,p.origin(),p.rotation(),p.bounds(),false),
                new WdaTemplatePiece(p.id(),p.origin().above(),p.rotation(),p.bounds().move(0,1,0),false),
                new WdaTemplatePiece(p.id(),p.origin(),p.rotation(),p.bounds().expand(1),false)))
            assertThrows(IllegalArgumentException.class,()->LookoutLayout.inspect(List.of(wrong),ENV));
    }

    private static CompoundTag original() throws Exception {
        var resources=BicResources.forPilot(LOOKOUT);
        try(var jar=source()) {
            checked(jar,"born_in_chaos_v1/worldgen/structure/observation_tower_plains.json",resources.structureSha());
            checked(jar,"born_in_chaos_v1/worldgen/template_pool/observation_tower_plains.json",resources.poolSha());
            for(var id:List.of("basic_chest","chest_level_1"))
                checked(jar,"minecraft/loot_tables/chests/"+id+".json",resources.loot().get(id));
            byte[] bytes=checked(jar,"born_in_chaos_v1/structures/lookout_tower.nbt",resources.templateSha());
            var nbt=NbtIo.readCompressed(new ByteArrayInputStream(bytes));
            assertEquals(List.of(13,48,13),ints(nbt,"size"));
            return nbt;
        }
    }

    @Test void rejectMissingPaletteResidentCurrentOrFutureSpawnerTypeBeforeReservation() throws Exception {
        var nbt=original();
        BicResources.checkRegistrations(nbt,id->true,id->true);
        assertThrows(IllegalArgumentException.class,()->BicResources.checkRegistrations(nbt,
                id->!id.equals("born_in_chaos_v1:black_argillite_brick_stairs"),id->true));
        for(var missing:List.of("born_in_chaos_v1:door_knight_not_despawn","born_in_chaos_v1:restless_spirit","minecraft:vex"))
            assertThrows(IllegalArgumentException.class,()->BicResources.checkRegistrations(nbt,id->true,id->!id.equals(missing)));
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
                assertTrue(EncounterPolicy.keepsTemplateEntity(LOOKOUT.spec(),4,id));
                actual.add(new BicLayout.Spawn(new BlockPos(p.x(),p.y(),p.z()),id));
            }
            assertEquals(4,actual.size());
            assertTrue(probe.tower.matchesEntities(actual));
            var lost=actual.remove(0);
            assertFalse(probe.tower.matchesEntities(actual));
            actual.add(new BicLayout.Spawn(lost.feet().above(),lost.id()));
            assertFalse(probe.tower.matchesEntities(actual));
            actual.set(3,actual.get(0));
            assertFalse(probe.tower.matchesEntities(actual));
        }
    }

    @Test void severedSpiralBlockedBranchesChestLidsAndExitFailClosed() throws Exception {
        var probe=new Source(original(),Rotation.COUNTERCLOCKWISE_90);
        var tower=probe.tower;
        probe.survey();
        for(var p:List.of(tower.at(6,1,8),tower.at(4,1,4),tower.at(6,1,7),tower.at(5,14,8),
                tower.at(7,17,6),tower.at(7,19,6),tower.at(4,25,8),tower.at(9,25,3),
                tower.at(5,33,5),tower.at(4,35,5),probe.island.perimeterSites(1).get(0))) {
            probe.blocked=p;
            assertThrows(IllegalStateException.class,probe::survey,p.toString());
        }
    }

    @Test void alteredSpawnerCurrentOrNextChangedLootOrLostStockRefusedWithoutOpening() throws Exception {
        var probe=new Source(original(),Rotation.CLOCKWISE_180);
        var t=probe.tower;
        var before=new HashMap<Cell,CompoundTag>();
        probe.entities.forEach((p,tag)->before.put(p,tag.copy()));
        probe.survey();
        assertEquals(before,probe.entities);
        for(var p:List.of(t.at(4,1,3),t.at(4,14,8),t.at(9,25,2),t.at(5,25,10),t.at(4,34,5))) {
            probe.saved(p).putString("LootTable","minecraft:empty");
            assertThrows(IllegalStateException.class,probe::survey);
            probe.entities.put(p,before.get(p).copy());
        }
        for(var p:List.of(t.at(4,10,4),t.at(10,25,3),t.at(3,31,6))) {
            probe.saved(p).remove("SpawnData");
            assertThrows(IllegalStateException.class,probe::survey);
            probe.entities.put(p,before.get(p).copy());
        }
        var top=t.at(3,31,6);
        probe.saved(top).getList("SpawnPotentials",Tag.TAG_COMPOUND).getCompound(0)
                .getCompound("data").getCompound("entity").putString("id","born_in_chaos_v1:restless_spirit");
        assertThrows(IllegalStateException.class,probe::survey);
        probe.entities.put(top,before.get(top).copy());
        var barrel=t.at(2,25,9);
        assertTrue(TowerBarrels.verify(t,2,25,9,probe.saved(barrel))>0);
        for(String key:List.of("id","Slot","Count")){
            var items=probe.saved(barrel).getList("Items",Tag.TAG_COMPOUND);
            var first=items.getCompound(0);
            switch(key){
                case "id"->first.putString(key,"minecraft:diamond");
                case "Count"->first.putByte(key,(byte)41);
                case "Slot"->first.putByte(key,items.getCompound(1).getByte(key));
            }
            assertThrows(IllegalStateException.class,probe::survey);
            probe.entities.put(barrel,before.get(barrel).copy());
        }
        probe.saved(t.at(2,26,9)).remove("Items");
        assertThrows(IllegalStateException.class,probe::survey);
    }

    /** The source is sparse. Untouched air above the island stays air. */
    private static final class Source implements LookoutRoute.Probe {
        final Map<Cell,CompoundTag> blocks=new HashMap<>(),entities=new HashMap<>();
        final LookoutLayout tower;
        final IslandPlan island;
        Cell blocked;

        Source(CompoundTag nbt,Rotation rot) {
            var p=piece(rot);
            tower=LookoutLayout.inspect(List.of(p),ENV).move(-128,32,71);
            island=new IslandPlan(p.bounds().move(-128,32,71),96,8,6,8,IslandPlan.Surface.GRASS);
            var palette=nbt.getList("palette",Tag.TAG_COMPOUND);
            for(Tag tag:nbt.getList("blocks",Tag.TAG_COMPOUND)) {
                var b=(CompoundTag)tag;
                var pos=ints(b,"pos");
                var cell=rotated(pos.get(0),pos.get(1),pos.get(2));
                assertNull(blocks.put(cell,palette.getCompound(b.getInt("state"))));
                if(b.contains("nbt"))entities.put(cell,b.getCompound("nbt").copy());
            }
            assertEquals(4426,blocks.size());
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
            if(p.equals(blocked) || b==null || !b.getString("Name").equals("minecraft:spruce_slab"))return false;
            var props=b.getCompound("Properties");
            return half.getSerializedName().equals(props.getString("type"))
                    && !"true".equals(props.getString("waterlogged"));
        }
        public CompoundTag saved(Cell p) { return entities.getOrDefault(p,new CompoundTag()); }
        void survey() {
            var route=new LookoutRoute(tower,island,1,this);
            for(int i=0;i<1200;i++)if(route.getAsBoolean())return;
            fail("Unbounded perimeter or spiral survey");
        }
    }
}
