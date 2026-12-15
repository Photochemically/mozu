package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.content.DungeonSpecJson;
import dev.expedition.bridge.diagnostics.AcceptanceFixtures;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.BoardingRouteSearch.Cell;
import dev.expedition.bridge.domain.InteriorBlockRules.Type;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.util.*;
import java.util.jar.JarFile;
import static org.junit.jupiter.api.Assertions.*;

class CaravanPilotTest {
    private static final WdaStructurePlanner.Environment ENV =
            new WdaStructurePlanner.Environment(64,8,6,8,IslandPlan.Surface.GRASS);

    @Test void onlyTheExactFrozenFixtureCanEnterTheQueueAndItCannotEnterEitherCatalog() {
        var spec=CaravanPilot.spec();
        var gates=AcceptanceFixtures.all().stream().filter(f->f.choice()!=null
                && f.choice().content().provider()==DungeonSpec.Provider.BIC).toList();
        assertEquals(1,gates.size());
        assertEquals(CaravanPilot.GATE,gates.get(0).id());
        assertEquals(NaturalEntryPlan.Type.CHERRY,gates.get(0).door());
        assertEquals(spec,gates.get(0).choice().content());
        var json=DungeonSpecJson.write(spec);
        assertEquals(spec,DungeonSpecJson.readSnapshot(spec.id(),json));
        WdaBuildQueue.validateBeforeAllocation(gates.get(0).choice(),spec.target());
        assertThrows(IllegalArgumentException.class,()->WdaBuildQueue.validateBeforeAllocation(gates.get(0).choice(),"born_in_chaos_v1:dark_tower_plain"));
        for(boolean enabled:List.of(false,true))
            assertThrows(IllegalArgumentException.class,()->new DungeonCatalog(enabled,List.of(spec),List.of(1,1,1,1,1)));
        assertThrows(IllegalArgumentException.class,()->DungeonSpecJson.readSnapshot("test:copy",json));
        for(String target:List.of("born_in_chaos_v1:clown_caravan_taiga","dungeons_arise:clown_caravan","unknown:castle"))
            assertThrows(IllegalArgumentException.class,()->new DungeonSpec(spec.id(),spec.provider(),target,spec.tiers(),1,spec.environment(),1));
        assertThrows(IllegalArgumentException.class,()->new DungeonSpec(spec.id(),DungeonSpec.Provider.WDA,spec.target(),Set.of(1),1,spec.environment(),1));
        assertThrows(IllegalArgumentException.class,()->new DungeonSpec(spec.id(),spec.provider(),spec.target(),Set.of(2),1,spec.environment(),1));
        assertThrows(IllegalArgumentException.class,()->new DungeonSpec(spec.id(),spec.provider(),spec.target(),Set.of(1),1,spec.environment(),2));
    }

    @Test void pilotDoesNotReplaceNativeStartsOrFilterCaravanInhabitants() {
        for(String variant:List.of("plains","savanna","taiga"))
            assertFalse(NaturalGenerationRules.suppress(true,"minecraft:overworld","born_in_chaos_v1","clown_caravan_"+variant));
        var spec=CaravanPilot.spec();
        for(String id:List.of("minecraft:panda","minecraft:zombie_horse","minecraft:item_frame","born_in_chaos_v1:zombie_clown_not_despawn"))
            assertTrue(EncounterPolicy.keepsTemplateEntity(spec,1,id),id);
        assertThrows(IllegalArgumentException.class,()->new DungeonSpec(spec.id(),spec.provider(),spec.target(),
                Set.of(1),1,spec.environment(),1,List.of(),Map.of(1,List.of(EncounterPolicy.HOSTILE_ONLY))));
        assertThrows(IllegalArgumentException.class,()->new DungeonSpec(spec.id(),spec.provider(),spec.target(),Set.of(1),1,
                new DungeonSpec.Environment(64,8,6,8,IslandPlan.Surface.ROCK),1));
    }

    @Test void inlineProcessorIsNotAGeneralBypass() throws Exception {
        var element=TagParser.parseTag("{location:\"born_in_chaos_v1:clown_caravan\",processors:{processors:[{processor_type:\"minecraft:block_ignore\",blocks:[{Name:\"minecraft:structure_block\"}]}]}}");
        assertTrue(CaravanResources.originalElement(element));
        var processors=element.getCompound("processors").getList("processors",Tag.TAG_COMPOUND);
        element.put("processors",processors);
        assertTrue(CaravanResources.originalElement(element));
        processors.add(processors.getCompound(0).copy());
        assertFalse(CaravanResources.originalElement(element));
        processors.remove(1);
        processors.getCompound(0).getList("blocks",Tag.TAG_COMPOUND).getCompound(0).putString("Name","minecraft:chest");
        assertFalse(CaravanResources.originalElement(element));
    }

    private static WdaTemplatePiece piece(Rotation rotation) {
        var origin=new BlockPos(-3,63,9);
        var end=new BlockPos(30,10,31).rotate(rotation).offset(origin);
        return new WdaTemplatePiece(CaravanPilot.TEMPLATE,origin,rotation,
                new BlockBounds(Math.min(-3,end.getX()),63,Math.min(9,end.getZ()),
                        Math.max(-3,end.getX()),73,Math.max(9,end.getZ())),false);
    }

    @Test void missingExtraShiftedAndResizedPiecesAreRefused() {
        var p=piece(Rotation.NONE);
        assertThrows(IllegalArgumentException.class,()->CaravanLayout.inspect(List.of(),ENV));
        assertThrows(IllegalArgumentException.class,()->CaravanLayout.inspect(List.of(p,p),ENV));
        assertThrows(IllegalArgumentException.class,()->CaravanLayout.inspect(List.of(new WdaTemplatePiece(
                p.id(),p.origin().above(),p.rotation(),p.bounds().move(0,1,0),false)),ENV));
        assertThrows(IllegalArgumentException.class,()->CaravanLayout.inspect(List.of(new WdaTemplatePiece(
                p.id(),p.origin(),p.rotation(),p.bounds().expand(1),false)),ENV));
    }

    private static byte[] checked(JarFile jar,String path,String sha) throws IOException {
        try(var stream=jar.getInputStream(jar.getJarEntry("data/"+path))) {
            var data=stream.readAllBytes();
            assertTrue(CaravanResources.matches(data,sha),path);
            assertFalse(CaravanResources.matches(Arrays.copyOf(data,data.length-1),sha));
            return data;
        }
    }

    @Test void pinnedSourceReachesBothChestsInAllRotationsAndRejectsContentLoss() throws Exception {
        String file=System.getenv("MOZU_BIC_JAR");
        Assumptions.assumeTrue(file!=null && !file.isBlank(),"Requires pinned local BiC jar");
        try(var jar=new JarFile(file)) {
            checked(jar,"born_in_chaos_v1/worldgen/structure/clown_caravan_plains.json",CaravanResources.STRUCTURE_SHA);
            checked(jar,"born_in_chaos_v1/worldgen/template_pool/clown_caravan_plains.json",CaravanResources.POOL_SHA);
            checked(jar,"minecraft/loot_tables/chests/shater.json",CaravanResources.LOOT_SHA);
            var bytes=checked(jar,"born_in_chaos_v1/structures/clown_caravan.nbt",CaravanResources.TEMPLATE_SHA);
            var nbt=NbtIo.readCompressed(new ByteArrayInputStream(bytes));
            assertEquals(List.of(31,11,32),ints(nbt,"size"));
            for(var rot:Rotation.values())verify(nbt,rot);
        }
    }

    private static List<Integer> ints(CompoundTag tag,String key) {
        var list=tag.getList(key,Tag.TAG_INT);
        return List.of(list.getInt(0),list.getInt(1),list.getInt(2));
    }

    private static void verify(CompoundTag nbt,Rotation rot) {
        var p=piece(rot);
        var cart=CaravanLayout.inspect(List.of(p),ENV).move(-208,16,365);
        var island=new IslandPlan(p.bounds().expand(12).move(-208,16,365),80,8,6,8,IslandPlan.Surface.GRASS);
        var spawns=new ArrayList<CaravanLayout.Spawn>();
        for(Tag value:nbt.getList("entities",Tag.TAG_COMPOUND)) {
            var e=(CompoundTag)value;
            var pos=e.getList("pos",Tag.TAG_DOUBLE);
            spawns.add(new CaravanLayout.Spawn(cart.block((int)pos.getDouble(0),(int)pos.getDouble(1),
                    (int)pos.getDouble(2)),e.getCompound("nbt").getString("id")));
        }
        assertTrue(cart.matchesEntities(spawns));
        var lost=spawns.remove(1);
        assertFalse(cart.matchesEntities(spawns));
        spawns.add(new CaravanLayout.Spawn(lost.feet().above(),lost.id()));
        assertFalse(cart.matchesEntities(spawns));
        spawns.set(4,spawns.get(0));
        assertFalse(cart.matchesEntities(spawns));

        var probe=new TemplateProbe(nbt,cart);
        var step=CaravanRoute.survey(cart,island,1,probe);
        int budget=10000;
        while(!step.getAsBoolean())assertTrue(--budget>0);
        for(var blocked:List.of(cart.at(11,1,14),cart.at(22,1,8),cart.at(7,4,14),cart.at(9,3,14),island.perimeterSites(1).get(0))) {
            probe.blocked=blocked;
            assertThrows(IllegalStateException.class,()->{
                var survey=CaravanRoute.survey(cart,island,1,probe);
                for(int i=0;i<10000;i++)if(survey.getAsBoolean())fail("Admitted blocked route "+blocked);
                fail("Unbounded route");
            });
        }
        probe.blocked=null;
        assertEquals(2,probe.chests.size());
        for(var chest:List.copyOf(probe.chests)) {
            probe.chests.remove(chest);
            assertThrows(IllegalStateException.class,()->CaravanRoute.survey(cart,island,1,probe));
            probe.chests.add(chest);
        }
    }

    /** Read the original NBT, preserving actual palette states without launching Minecraft. */
    static final class TemplateProbe implements CaravanRoute.Probe {
        final Map<Cell,CompoundTag> blocks=new HashMap<>();
        final Set<Cell> chests=new HashSet<>();
        final CaravanLayout cart;
        Cell blocked;
        TemplateProbe(CompoundTag nbt,CaravanLayout cart) {
            this.cart=cart;
            var palette=nbt.getList("palette",Tag.TAG_COMPOUND);
            for(Tag value:nbt.getList("blocks",Tag.TAG_COMPOUND)) {
                var b=(CompoundTag)value;
                var pos=ints(b,"pos");
                var p=cart.at(pos.get(0),pos.get(1),pos.get(2));
                var state=palette.getCompound(b.getInt("state"));
                assertNull(blocks.put(p,state));
                if("minecraft:chest".equals(state.getString("Name")) &&
                        "minecraft:chests/shater".equals(b.getCompound("nbt").getString("LootTable")))chests.add(p);
            }
            assertEquals(31*11*32,blocks.size());
        }

        public Type at(Cell p) {
            if(p.equals(blocked))return Type.BLOCKED;
            var state=blocks.get(p);
            if(state==null)return p.y()<=cart.origin().getY()?Type.SUPPORT:Type.AIR;
            var props=state.getCompound("Properties");
            return InteriorBlockRules.classify(state.getString("Name"),props.getString("type"),
                    props.getString("half"),"true".equals(props.getString("waterlogged")),chests.contains(p));
        }
        public boolean originalChest(Cell p) { return chests.contains(p) && at(p.move(0,1,0))==Type.AIR; }
        boolean matches(Cell p,Direction facing,String id,String half) {
            var state=blocks.get(p);
            var props=state.getCompound("Properties");
            return id.equals(state.getString("Name")) && half.equals(props.getString("half"))
                    && cart.rotation().rotate(Direction.byName(props.getString("facing")))==facing;
        }
        public boolean spruceStep(Cell p,Direction facing) {
            return matches(p,facing,"minecraft:spruce_stairs","bottom")
                    && "straight".equals(blocks.get(p).getCompound("Properties").getString("shape"));
        }
        public boolean mangroveDoor(Cell p,Direction facing) {
            return matches(p,facing,"minecraft:mangrove_door","lower")
                    && matches(p.move(0,1,0),facing,"minecraft:mangrove_door","upper");
        }
    }
}
