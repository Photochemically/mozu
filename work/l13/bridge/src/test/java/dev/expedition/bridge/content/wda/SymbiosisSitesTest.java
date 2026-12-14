package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.diagnostics.AcceptanceFixtures;
import dev.expedition.bridge.domain.EncounterBudget;
import dev.expedition.bridge.portal.MechanicState;
import java.util.*;
import java.util.function.BiPredicate;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;
import static dev.expedition.bridge.content.wda.WdaTemplateFixture.*;
import static org.junit.jupiter.api.Assertions.*;

class SymbiosisSitesTest {
    private static final BiPredicate<BlockPos,BlockPos> NEAR=(a,b)->a.distSqr(b)<=MechanicState.SYMBIOSIS_RADIUS_SQUARED;

    @Test void allEightFiveSiteSubassembliesKeepTheirOriginalPositionsAndPairCost() throws Exception {
        var gate=AcceptanceFixtures.all().stream().filter(f->f.id().equals("camp_symbiosis_iii")).findFirst().orElseThrow();
        var choice=gate.choice();
        var cfg=choice.content().encounterBudget().get(choice.tier());
        var t=templates("merchant_campsite");
        int misses=0;
        for(var rot:Rotation.values())for(int road:new int[]{0,2}) {
            var pieces=MerchantCampAuditTest.assembly(t,road,2,rot);
            var sites=new ArrayList<BlockPos>();
            for(var home:pieces) {
                if(!home.template().id().startsWith("tent_"))continue;
                for(var socket:home.template().blocks()) {
                    if(!socket.data().getString("target").equals("dungeons_arise:villager")
                            || !socket.props().getString("orientation").startsWith("up_"))continue;
                    var resident=connect(home,socket,t.get("villager_normal_0"),Direction.DOWN);
                    var p=resident.template().entities().getCompound(0).getList("pos",Tag.TAG_DOUBLE);
                    var offset=StructureTemplate.transform(new Vec3(p.getDouble(0),p.getDouble(1),p.getDouble(2)),
                            Mirror.NONE,resident.rotation(),BlockPos.ZERO);
                    sites.add(BlockPos.containing(offset).offset(resident.origin()));
                }
            }
            sites.sort(Comparator.comparingInt((BlockPos p)->p.getX()).thenComparingInt(BlockPos::getY).thenComparingInt(BlockPos::getZ));
            var initial=Set.copyOf(sites);
            assertEquals(5,initial.size());
            var plan=EncounterBudget.select(cfg,gate.defaultSeed(),0,sites.size(),EncounterBudget.environmentKey(choice.content()),choice.snapshot());
            assertTrue(SymbiosisSites.fixture(choice.content().id(),plan));
            assertFalse(SymbiosisSites.fixture("expedition_bridge:merchant_campsite",plan));
            if(!NEAR.test(sites.get(0),sites.get(1)))misses++;
            assertTrue(SymbiosisSites.prefer(sites,NEAR));
            assertEquals(initial,Set.copyOf(sites));
            var actual=plan.placed(cfg,5,(g,i)->false,(a,b)->NEAR.test(sites.get(a),sites.get(b)));
            assertEquals(6,actual.mechanicPoints());
            assertEquals(11,actual.usedBudget());
            assertEquals(List.of(1,0,-1,-1,-1),actual.symbionts());
        }
        assertEquals(4,misses);
    }

    @Test void isolatedSitesNeverForceAPairAndASpareSiteCanRescueOne() {
        var sites=new ArrayList<>(List.of(BlockPos.ZERO,new BlockPos(15,0,0),new BlockPos(50,0,0)));
        var before=List.copyOf(sites);
        assertFalse(SymbiosisSites.prefer(sites,NEAR));
        assertEquals(before,sites);
        sites.add(new BlockPos(58,0,0));
        assertTrue(SymbiosisSites.prefer(sites,NEAR));
        assertEquals(64,sites.get(0).distSqr(sites.get(1)));
    }
}
