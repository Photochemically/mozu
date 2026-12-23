package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.content.DungeonSpecJson;
import dev.expedition.bridge.diagnostics.AcceptanceFixtures;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.domain.InteriorBlockRules.Type;
import java.io.ByteArrayInputStream;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Test;
import static dev.expedition.bridge.content.wda.BicTestSource.*;
import static dev.expedition.bridge.domain.BicPilot.*;
import static org.junit.jupiter.api.Assertions.*;

class PumpkinPilotTest {
    private static final WdaStructurePlanner.Environment ENV=
            new WdaStructurePlanner.Environment(64,8,6,8,IslandPlan.Surface.GRASS);

    private static WdaTemplatePiece piece(Rotation rotation) {
        var origin=new BlockPos(14,63,-2);
        var center=new BlockPos(2,0,2).rotate(rotation).offset(origin);
        return new WdaTemplatePiece(PUMPKIN.template,origin,rotation,
                new BlockBounds(-2,0,-2,2,2,2).move(center.getX(),center.getY(),center.getZ()),false);
    }

    @Test void acceptanceOnlyWithNoProductionOrNaturalOverride() {
        var cases=AcceptanceFixtures.all().stream().filter(f->f.id().equals("bic_pumpkin_v")).toList();
        assertEquals(1,cases.size());
        var spec=PUMPKIN.spec();
        var gate=cases.get(0);
        assertEquals(NaturalEntryPlan.Type.CRIMSON,gate.door());
        assertEquals(5,gate.choice().tier());
        assertEquals(spec,gate.choice().content());
        WdaBuildQueue.validateBeforeAllocation(gate.choice(),spec.target());
        assertEquals(spec,DungeonSpecJson.readSnapshot(spec.id(),DungeonSpecJson.write(spec)));
        for(boolean enabled:List.of(true,false))
            assertThrows(IllegalArgumentException.class,()->new DungeonCatalog(enabled,List.of(spec),List.of(1,1,1,1,1)));
        assertFalse(NaturalGenerationRules.suppress(true,"minecraft:overworld","born_in_chaos_v1","infernal_pumpkin"));
    }

    @Test void realTemplateHasOneAltarAndEightLitCandleGroups() throws Exception {
        try(var jar=source()) {
            var pins=BicResources.forPilot(PUMPKIN);
            for(var head:BicResources.HEADS.entrySet())
                checked(jar,"born_in_chaos_v1/loot_tables/entities/"+head.getKey()+".json",head.getValue());
            checked(jar,"born_in_chaos_v1/worldgen/structure/infernal_pumpkin.json",pins.structureSha());
            checked(jar,"born_in_chaos_v1/worldgen/template_pool/infernal_pumpkin.json",pins.poolSha());
            var bytes=checked(jar,"born_in_chaos_v1/structures/pumkin_evil.nbt",pins.templateSha());
            var nbt=NbtIo.readCompressed(new ByteArrayInputStream(bytes));
            assertEquals(List.of(5,3,5),ints(nbt,"size"));
            assertTrue(nbt.getList("entities",Tag.TAG_COMPOUND).isEmpty());
            assertThrows(IllegalArgumentException.class,()->BicResources.checkRegistrations(nbt,
                    id->!id.equals(PumpkinTrigger.BLOCK),id->true));
            var palette=nbt.getList("palette",Tag.TAG_COMPOUND);
            var candles=new HashSet<PumpkinLayout.Candle>();
            int triggers=0;
            for(Tag raw:nbt.getList("blocks",Tag.TAG_COMPOUND)) {
                var block=(CompoundTag)raw;
                var pos=ints(block,"pos");
                var state=palette.getCompound(block.getInt("state"));
                var name=state.getString("Name");
                if(name.equals(PumpkinTrigger.BLOCK)) {
                    assertEquals(List.of(2,1,2),pos);
                    triggers++;
                } else if(name.equals("minecraft:candle")) {
                    assertEquals(1,pos.get(1));
                    var props=state.getCompound("Properties");
                    assertEquals("true",props.getString("lit"));
                    assertTrue(candles.add(new PumpkinLayout.Candle(pos.get(0),pos.get(2),Integer.parseInt(props.getString("candles")))));
                }
            }
            assertEquals(1,triggers);
            assertEquals(Set.copyOf(PumpkinLayout.CANDLES),candles);
            assertEquals(16,candles.stream().mapToInt(PumpkinLayout.Candle::count).sum());
        }
    }

    @Test void approachAndHeadroomSurviveRotationAndRelocation() {
        for(var rot:Rotation.values()) {
            var layout=PumpkinLayout.inspect(List.of(piece(rot)),ENV).move(-80,32,16);
            assertEquals(new BlockPos(2,1,2).rotate(rot).offset(layout.origin()),layout.altar());
            assertTrue(layout.matchesEntities(List.of()));
            assertFalse(layout.matchesEntities(List.of(new BicLayout.Spawn(layout.altar(),"minecraft:zombie"))));
            var island=new IslandPlan(layout.arena(),96,8,6,8,IslandPlan.Surface.GRASS);
            assertEquals(49,island.coreMaxX()-island.coreMinX()+1);
            assertEquals(layout.altar().getX()+19,island.entryX());
            assertEquals(layout.altar().getZ(),island.entryZ());
            var guards=layout.guards().stream().flatMap(g->g.feet().stream()).toList();
            assertEquals(8,new HashSet<>(guards).size());
            for(var foot:guards){
                assertEquals(island.entryY(),foot.getY());
                assertTrue(layout.arena().contains(foot.getX(),foot.getY(),foot.getZ()));
                assertTrue(Math.abs(foot.getZ()-island.entryZ())>=7);
                assertTrue(foot.distSqr(new BlockPos(island.entryX(),island.entryY(),island.entryZ()))>=144);
            }
            var fixture=AcceptanceFixtures.all().stream().filter(f->f.id().equals(PUMPKIN.gate)).findFirst().orElseThrow();
            var p=fixture.record(new PortalRecord.Site("minecraft:overworld",0,72,8),AcceptanceFixtures.DEFAULT_SEED);
            String dim="dimdoors:dungeon_pockets";
            p.reserve(PUMPKIN.target,new PortalRecord.Destination(dim,42,island.completeBounds(),
                    new PortalRecord.Site(dim,island.entryX(),island.entryY(),island.entryZ())));
            p.generationStarted();
            layout.bind(p);
            p.generationComplete();
            var loaded=dev.expedition.bridge.storage.PortalNbt.read(dev.expedition.bridge.storage.PortalNbt.write(p));
            assertEquals(PumpkinTrigger.State.ARMED,loaded.pumpkin().state());
            assertEquals(42,loaded.pumpkin().pocket());
            assertEquals(layout.altar().getX(),loaded.pumpkin().site().x());
            assertTrue(island.completeBounds().contains(layout.altar().getX(),108,layout.altar().getZ()));
            for(boolean blocked:List.of(false,true)) {
                var route=layout.route(island,1,cell->cell.y()==95?Type.SUPPORT:
                        (blocked && cell.equals(layout.at(-1,1,2))) || cell.equals(layout.at(2,1,2))?Type.BLOCKED:Type.AIR);
                if(blocked)assertThrows(IllegalStateException.class,()->finish(route));
                else finish(route);
            }
        }
    }

    private static void finish(DryPerimeterRoute route) {
        for(int i=0;i<3000;i++)if(route.step())return;
        fail("Survey exceeded island area");
    }

    @Test void noOtherLayoutCanIssueAShrine() {
        var p=piece(Rotation.NONE);
        assertThrows(IllegalArgumentException.class,()->PumpkinLayout.inspect(List.of(p,p),ENV));
        for(var bad:List.of(new WdaTemplatePiece(p.id(),p.origin(),p.rotation(),p.bounds().expand(1),false),
                new WdaTemplatePiece(HOUNDS.template,p.origin(),p.rotation(),p.bounds(),false),
                new WdaTemplatePiece(p.id(),p.origin(),p.rotation(),p.bounds(),true)))
            assertThrows(IllegalArgumentException.class,()->PumpkinLayout.inspect(List.of(bad),ENV));
    }
}
