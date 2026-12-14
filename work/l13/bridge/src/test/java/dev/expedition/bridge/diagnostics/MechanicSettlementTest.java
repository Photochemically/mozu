package dev.expedition.bridge.diagnostics;

import dev.expedition.bridge.content.DungeonSpecJson;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.storage.PortalNbt;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class MechanicSettlementTest {
    private static AcceptanceFixtures.Fixture gate(String id) {
        return AcceptanceFixtures.all().stream().filter(f->f.id().equals(id)).findFirst().orElseThrow();
    }
    private static EncounterBudget.Config config(String id) {
        var choice=gate(id).choice();
        return choice.content().encounterBudget().get(choice.tier());
    }
    private static EncounterBudget.Plan draw(String id,long seed,int retained) {
        var choice=gate(id).choice();
        return EncounterBudget.select(config(id),seed,retained,id.startsWith("camp")?10:8,
                EncounterBudget.environmentKey(choice.content()),choice.snapshot());
    }

    @Test void pairedGatesFreezeSameSeedRolesAndCostsButDrawDifferentAbilities() {
        for(String on:List.of("camp_mech_iii","monastery_mech_iv")) {
            String off=on.replace("_mech_","_plain_");
            var cfg=config(on);
            var seed=gate(on).defaultSeed();
            assertEquals(gate(off).defaultSeed(),seed);
            assertEquals(gate(on).choice().content().target(),gate(off).choice().content().target());
            assertEquals(new EncounterBudget.Config(cfg.budget(),cfg.roles(),cfg.retainedCost(),cfg.leadRole()),config(off));
            assertEquals(0,draw(off,seed,0).mechanicPoints());
            var p=draw(on,seed,0);
            assertEquals(cfg.budget(),p.usedBudget());
            if(on.startsWith("camp")) {
                assertEquals(Map.of("armor",1,"tough",1),p.byMechanic());
                assertEquals(4,p.mechanicPoints());
            } else {
                assertEquals(List.of(List.of("strong"),List.of("frenzy"),List.of("guard"),List.of()),p.squadMechanics());
                assertEquals(List.of(-1,-1,-1,2),p.guards());
                assertEquals(List.of(3,3,4,0),p.memberFees());
                assertEquals(10,p.mechanicPoints());
            }
        }
    }

    @Test void thirdLinkNeedsItsOwnPointAndRefundsOnlyTheSurchargeWhenOutOfReach() {
        var registry=gate("monastery_mech_iv").choice().snapshot();
        var roles=Map.of(
                "elite",new EncounterBudget.Role("elite",3,1,1,List.of("born_in_chaos_v1:zombie_bruiser")),
                "melee",new EncounterBudget.Role("melee",1,1,4,List.of("minecraft:zombie")));
        for(int budget:List.of(10,11)) {
            var cfg=new EncounterBudget.Config(budget,roles,1,"elite",List.of("guard"),1);
            var plan=java.util.stream.LongStream.range(0,128)
                    .mapToObj(seed->EncounterBudget.select(cfg,seed,0,5,"default",registry))
                    .filter(a->a.byMechanic().containsKey("guard")).findFirst().orElseThrow();
            assertEquals(budget,plan.usedBudget());
            assertEquals(4,plan.squad().size());
            assertEquals(budget==11?3:2,Collections.frequency(plan.guards(),0));
            assertEquals(budget-6,plan.memberFees().get(0));
            var two=plan.placed(cfg,4,(g,i)->i!=1);
            assertEquals(List.of(-1,-1,0,0),two.guards());
            assertEquals(4,two.mechanicPoints());
            assertEquals(10,two.usedBudget());
            var none=plan.placed(cfg,4,(g,i)->false);
            assertEquals(0,none.mechanicPoints());
            assertEquals(6,none.usedBudget());
            assertEquals(0,Collections.frequency(none.guards(),0));
        }
    }

    @Test void noTargetOrNoRangeRefundsGuardAndUpdatesActualReport() {
        String id="monastery_mech_iv";
        long seed=gate(id).defaultSeed();
        var cfg=config(id);
        var p=draw(id,seed,0);
        var report=new WdaBuildReport(UUID.randomUUID(),"test:monastery",seed,0);
        var alone=p.placed(cfg,3,(a,b)->true);
        assertFalse(alone.byMechanic().containsKey("guard"));
        assertEquals(13,alone.usedBudget());
        var far=p.placed(cfg,4,(a,b)->false);
        assertFalse(far.byMechanic().containsKey("guard"));
        assertEquals(6,far.mechanicPoints());
        assertEquals(14,far.usedBudget());
        report.encounter(cfg,p,0,8,far);
        var data=report.snapshot(1).getAsJsonObject("encounterBudget");
        assertEquals(18,data.get("plannedPoints").getAsInt());
        assertEquals(14,data.get("usedPoints").getAsInt());
        assertEquals(6,data.get("placedMechanicPoints").getAsInt());
        assertEquals(0,data.get("guardedMembers").getAsInt());
        report.encounter(cfg,p,0,8,4);
        data=report.snapshot(1).getAsJsonObject("encounterBudget");
        assertEquals(18,data.get("usedPoints").getAsInt());
        assertEquals(10,data.get("placedMechanicPoints").getAsInt());
        assertEquals(1,data.get("guardedMembers").getAsInt());
    }

    @Test void everyPrefixPaysOnlyRetainedAndActuallyBoundMembersIncludingRollback() {
        int guarded=0,charged=0;
        for(var id:List.of("camp_iv","camp_v","monastery_iii","monastery_iv","monastery_v",
                "pub_ii","pub_iii","pub_iv","pub_v","monastery_mech_iv","monastery_guard_pair_iv","monastery_guard_trio_iv")) {
            var cfg=config(id);
            for(int seed=1;seed<=80;seed++) {
                int kept=seed%3;
                var plan=draw(id,seed,kept);
                var report=new WdaBuildReport(UUID.randomUUID(),"test:squad",seed,0);
                for(int n=0;n<=plan.squad().size();n++) {
                    var p=plan.placed(cfg,n,(a,b)->Math.abs(a-b)<=2);
                    int fees=0,cost=kept*cfg.retainedCost();
                    for(int i=0;i<n;i++) {
                        var ids=p.squadMechanics().get(i);
                        int fee=ids.stream().mapToInt(m->p.registry().def(m).cost()).sum();
                        if(ids.size()==2)fee+=p.registry().synergyCost(ids.get(0),ids.get(1));
                        if(Collections.frequency(p.guards(),i)==3)fee+=1;
                        assertEquals(fee,p.memberFees().get(i));
                        fees+=fee;
                        cost+=cfg.role(p.squadRoles().get(i)).cost();
                        int g=p.guards().get(i);
                        assertTrue(p.registry().nativeCount(p.squad().get(i))+ids.size()+(g<0?0:1)<=2);
                        if(g>=0) {
                            guarded++;
                            assertNotEquals(i,g);
                            assertTrue(Math.abs(i-g)<=2);
                            assertTrue(p.squadMechanics().get(g).contains("guard"));
                            assertTrue(Collections.frequency(p.guards(),g)<=3);
                            assertFalse(ids.contains("guard") || ids.contains("frenzy"));
                        }
                        if(ids.contains("guard"))assertTrue(p.guards().contains(i));
                    }
                    report.encounter(cfg,plan,kept,10,p);
                    var data=report.snapshot(1).getAsJsonObject("encounterBudget");
                    assertEquals(fees,data.get("placedMechanicPoints").getAsInt());
                    assertEquals(cost+fees,data.get("usedPoints").getAsInt());
                    assertTrue(cost+fees<=cfg.budget());
                    if(fees>0)charged++;
                }
            }
        }
        assertTrue(guarded>0 && charged>0);
    }

    @Test void missingLocalWeightInheritsRegistryAndExplicitWeightAffectsDraws() {
        String id="camp_mech_iii";
        var cfg=config(id);
        var shared=gate(id).choice().snapshot();
        var spec=gate(id).choice().content();
        var json=DungeonSpecJson.write(spec);
        var row=json.getAsJsonObject("encounter_budget").getAsJsonObject("3");
        row.remove("mechanic_none_weight");
        var inherited=DungeonSpecJson.readSnapshot(spec.id(),json);
        var back=DungeonSpecJson.readSnapshot(spec.id(),DungeonSpecJson.write(inherited)).encounterBudget().get(3);
        assertNull(back.mechanicNoneWeight());
        assertEquals(shared.noneWeight(),back.noneWeight(shared));
        assertEquals(6,cfg.noneWeight(shared));
        row.addProperty("mechanic_none_weight",Integer.MAX_VALUE);
        var rare=DungeonSpecJson.readSnapshot(spec.id(),json).encounterBudget().get(3);
        assertEquals(0,EncounterBudget.select(rare,gate(id).defaultSeed(),0,10,
                EncounterBudget.environmentKey(spec),shared).mechanicPoints());
        assertEquals(4,draw(id,gate(id).defaultSeed(),0).mechanicPoints());
    }

    @Test void savedRegistrySurvivesConfigChangesAndLegacyChoicePinsOnce() {
        var f=gate("monastery_mech_iv");
        var record=f.record(new PortalRecord.Site("minecraft:overworld",0,70,0),f.defaultSeed());
        var json=f.choice().snapshot().snapshot();
        json.getAsJsonObject("mechanics").getAsJsonObject("guard").addProperty("cost",9);
        var revised=MechanicRegistry.read(json);
        var nbt=PortalNbt.write(record);
        var copy=PortalNbt.read(nbt);
        copy.pinMechanics(revised);
        assertEquals(4,copy.selection().snapshot().def("guard").cost());
        nbt.getCompound("Selection").remove("Mechanics");
        var old=PortalNbt.read(nbt);
        assertNull(old.selection().snapshot());
        old.pinMechanics(revised);
        old.pinMechanics(f.choice().snapshot());
        assertEquals(9,PortalNbt.read(PortalNbt.write(old)).selection().snapshot().def("guard").cost());
    }

    @Test void invalidIdsReversedPairsOverflowAndNativeDowngradesAreRejected() {
        var shared=gate("monastery_mech_iv").choice().snapshot();
        var duplicate=shared.snapshot();
        duplicate.getAsJsonArray("synergy_costs").add(com.google.gson.JsonParser.parseString(
                "{\"a\":\"frenzy\",\"b\":\"strong\",\"cost\":2}"));
        assertThrows(IllegalArgumentException.class,()->MechanicRegistry.read(duplicate));
        var extreme=shared.snapshot();
        extreme.getAsJsonObject("mechanics").getAsJsonObject("strong").addProperty("cost",Integer.MAX_VALUE);
        assertThrows(IllegalArgumentException.class,()->MechanicRegistry.read(extreme));
        var nativeJson=shared.snapshot();
        nativeJson.getAsJsonObject("native_abilities").addProperty("born_in_chaos_v1:door_knight",1);
        assertThrows(IllegalArgumentException.class,()->MechanicRegistry.read(nativeJson));
        nativeJson.remove("native_abilities");
        assertEquals(2,MechanicRegistry.read(nativeJson).nativeCount("born_in_chaos_v1:door_knight"));
        assertThrows(IllegalArgumentException.class,()->new MechanicRegistry.Def("unknown",1,1,Set.of("melee"),Set.of()));
        assertThrows(IllegalArgumentException.class,()->new MechanicRegistry.Def("strong",1,1,Set.of("ranged"),Set.of()));
        assertTrue(shared.conflicts("strong","strong"));
    }
}
