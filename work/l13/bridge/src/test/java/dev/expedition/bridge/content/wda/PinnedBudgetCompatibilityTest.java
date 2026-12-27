package dev.expedition.bridge.content.wda;

import com.google.gson.JsonPrimitive;
import dev.expedition.bridge.content.DungeonSpecJson;
import dev.expedition.bridge.diagnostics.AcceptanceFixtures;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class PinnedBudgetCompatibilityTest {
    private static DungeonCatalog.Choice old(String id) {
        var spec=AcceptanceFixtures.all().stream().filter(f->f.id().equals("camp_boss")).findFirst().orElseThrow().choice().content();
        var json=DungeonSpecJson.write(spec);
        json.getAsJsonObject("encounter_budget").getAsJsonObject("5").getAsJsonObject("roles")
                .getAsJsonObject("boss").getAsJsonArray("entities").set(0,new JsonPrimitive(id));
        assertThrows(IllegalArgumentException.class,()->DungeonSpecJson.read(spec.id(),json));
        return new DungeonCatalog.Choice(5,DungeonSpecJson.readSnapshot(spec.id(),json));
    }

    @Test void retiredRolesCompleteOnlyTheMatchingSavedBossAndOnlyOnce() {
        for(var root:List.of("minecraft:zombie","minecraft:skeleton","minecraft:spider","minecraft:cave_spider",
                "born_in_chaos_v1:skeleton_thrasher")) {
            var choice=old(root);
            var record=new PortalRecord(UUID.randomUUID(),NaturalEntryPlan.Type.CRIMSON,5,
                    new PortalRecord.Site("minecraft:overworld",1,67,1),123);
            record.selectContent(choice);
            var arrival=new PortalRecord.Site("dimdoors:dungeon_pockets",10,70,10);
            record.reserve(choice.content().target(),new PortalRecord.Destination(
                    arrival.dimension(),2,new BlockBounds(0,0,0,64,128,64),arrival));
            record.generationStarted();
            record.registerExit(arrival);
            record.generationComplete();
            var data=new ExpeditionSavedData();
            data.add(record);
            var restored=ExpeditionSavedData.load(data.save(new CompoundTag()));
            var saved=restored.get(record.id());
            var cfg=saved.selection().content().encounterBudget().get(5);
            assertFalse(EncounterPolicy.reviewedRole("boss",root));
            assertFalse(BossEncounter.pinnedTerminal(null,root,root,true,true));
            assertFalse(BossEncounter.pinnedTerminal(cfg,root,root,false,true));
            assertFalse(BossEncounter.pinnedTerminal(cfg,root,root,true,false));
            assertFalse(BossEncounter.pinnedTerminal(cfg,root,BossEncounter.STAGE_TWO,true,true));
            assertFalse(BossEncounter.pinnedTerminal(cfg,BossEncounter.CALLER,BossEncounter.STAGE_TWO,true,true));
            assertTrue(BossEncounter.pinnedTerminal(cfg,root,root,true,true));
            var key=BossEncounter.encounterId(0);
            assertTrue(saved.recordBossDefeat(key));
            assertFalse(ExpeditionSavedData.load(restored.save(new CompoundTag())).get(record.id()).recordBossDefeat(key));
        }
    }

    @Test void retiredChoicesCannotAllocateAndQuarantinedIdsNeverGainLegacyCredit() {
        for(var id:List.of("minecraft:zombie","born_in_chaos_v1:skeleton_thrasher","born_in_chaos_v1:firelight")) {
            var choice=old(id);
            assertThrows(IllegalArgumentException.class,()->WdaBuildQueue.validateBeforeAllocation(choice,choice.content().target()));
        }
        String id="born_in_chaos_v1:firelight";
        assertFalse(BossEncounter.pinnedTerminal(old(id).content().encounterBudget().get(5),id,id,true,true));
        assertThrows(IllegalArgumentException.class,()->WdaBuildQueue.validateBeforeAllocation(null,"test:missing"));
    }

    @Test void preflightRunsBeforeAnyAllocatorOrPlanningCall() throws Exception {
        var node=new ClassNode();
        try(var in=WdaBuildQueue.class.getResourceAsStream("WdaBuildQueue.class")){
            new ClassReader(Objects.requireNonNull(in)).accept(node,0);
        }
        var calls=new ArrayList<String>();
        var enqueue=node.methods.stream().filter(m->m.name.equals("enqueue")).findFirst().orElseThrow();
        for(var insn:enqueue.instructions)if(insn instanceof MethodInsnNode call)calls.add(call.name);
        int validation=calls.indexOf("validateBeforeAllocation");
        assertTrue(validation>=0 && validation<calls.indexOf("preparationStarted"));
        assertTrue(calls.indexOf("preparationStarted")<calls.indexOf("submit"));
        assertTrue(validation<calls.indexOf("planAndReserve"));
        calls.clear();
        var plan=node.methods.stream().filter(m->m.name.equals("planAndReserve")).findFirst().orElseThrow();
        for(var insn:plan.instructions)if(insn instanceof MethodInsnNode call)calls.add(call.name);
        assertTrue(calls.indexOf("prepare")>=0&&calls.indexOf("prepare")<calls.indexOf("reserve"));
    }
}
