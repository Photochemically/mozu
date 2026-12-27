package dev.expedition.bridge.diagnostics;

import com.google.gson.*;
import dev.expedition.bridge.domain.*;
import dev.expedition.bridge.storage.ExpeditionSavedData;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Collectors;
import static org.junit.jupiter.api.Assertions.*;

class AcceptanceFixturesTest {
    @Test void rooftopCasesCarryTheBuildingIdentityAndCannotSwitchTypeOrPosition() {
        var seen=EnumSet.noneOf(NaturalEntryPlan.Type.class);
        for(int x=-15;x<=15;x++){
            var candidate=dev.expedition.bridge.city.Skyline.candidate(123,x,0,x*16+7,7);
            if(!seen.add(candidate.type()))continue;
            var fixture=AcceptanceFixtures.rooftop(candidate.type());
            var pos=new PortalRecord.Site(SourceDimensions.OVERWORLD,candidate.x(),111,7);
            var portal=fixture.roofRecord(pos,candidate);
            assertEquals(candidate.id(),portal.id());assertEquals(candidate.type(),portal.door());
            assertNull(portal.destination());assertEquals(PortalRecord.Phase.NEW,portal.phase());
            assertEquals(candidate.type()==NaturalEntryPlan.Type.GOLD,portal.selection()==null);
            var data=new ExpeditionSavedData();data.add(portal);
            var loaded=ExpeditionSavedData.load(data.save(new CompoundTag()));
            assertEquals(candidate.type(),loaded.get(portal.id()).door());
            assertFalse(loaded.naturalAttempted(portal.id()));
            assertThrows(IllegalArgumentException.class,()->fixture.roofRecord(site,candidate));
            assertThrows(IllegalArgumentException.class,()->loaded.add(fixture.roofRecord(pos,candidate)));
        }
        assertEquals(Set.of(NaturalEntryPlan.Type.CRIMSON,NaturalEntryPlan.Type.GOLD,NaturalEntryPlan.Type.UNSTABLE),seen);
        assertThrows(IllegalArgumentException.class,()->AcceptanceFixtures.rooftop(NaturalEntryPlan.Type.CHERRY));
    }
    private final PortalRecord.Site site=new PortalRecord.Site("minecraft:overworld",4,70,4);
    private static PortalRecord.Site sample(NaturalEntryPlan.Type door,int x) {
        return new PortalRecord.Site(switch(door){
            case EMBER -> SourceDimensions.NETHER;
            case ECHO -> SourceDimensions.END;
            default -> SourceDimensions.OVERWORLD;
        },x,70,4);
    }
    private static AcceptanceFixtures.Fixture pub(String tier) {
        return AcceptanceFixtures.all().stream().filter(f->f.id().equals("pub_"+tier)).findFirst().orElseThrow();
    }

    private static EncounterBudget.Plan plan(AcceptanceFixtures.Fixture f,long seed,int retained,int slots) {
        var choice=f.choice();
        var spec=choice.content();
        return EncounterBudget.select(spec.encounterBudget().get(choice.tier()),seed,retained,slots,
                EncounterBudget.environmentKey(spec),choice.snapshot());
    }

    @Test void pubMeleeIsBoundedAndCanRefundEveryUnsafePosition() {
        var gate=pub("ii");
        var cfg=gate.choice().content().encounterBudget().get(2);
        assertFalse(EncounterPolicy.replacesDroppedEntities(gate.choice().content(),2));
        for(int kept=0;kept<=6;kept++)for(int slots:new int[]{0,1,13,17,18,40}) {
            var plan=plan(gate,gate.defaultSeed(),kept,slots);
            assertEquals(Collections.nCopies(Math.min(slots,Math.max(0,5-kept)),"minecraft:zombie"),plan.squad());
            assertEquals(0,plan.mechanicPoints());
            assertEquals(Math.min(kept,5),plan.placed(cfg,0,(i,j)->false).usedBudget());
        }
    }

    @Test void pubBossPaysItsCostAfterVariableRetainedThreats() {
        var gate=pub("v");
        int limit=gate.choice().content().encounterBudget().get(5).budget()-12;
        assertEquals(20,limit);
        for(int retained=0;retained<=limit;retained++) {
            var p=plan(gate,gate.defaultSeed(),retained,17);
            assertEquals(BossEncounter.CALLER,p.squad().get(0));
            assertEquals(1,p.byRole().get("boss"));
            assertTrue(p.usedBudget()>=retained+12 && p.usedBudget()<=32);
        }
        assertFalse(plan(gate,gate.defaultSeed(),limit+1,17).byRole().containsKey("boss"));
        assertTrue(plan(gate,gate.defaultSeed(),0,0).squad().isEmpty());
    }

    @Test void pubGuardSeedPlansALinkEvenWithVariableThreatDeductions() {
        var gate=pub("iv");
        assertEquals(20261106L,gate.defaultSeed());
        var cfg=gate.choice().content().encounterBudget().get(4);
        for(int kept=0;kept<=4;kept++)for(int slots:new int[]{13,17,18}) {
            var p=plan(gate,gate.defaultSeed(),kept,slots);
            assertEquals("elite",p.squadRoles().get(0));
            assertTrue(p.guards().contains(0));
            assertTrue(p.placed(cfg,p.squad().size(),(g,i)->true).guards().contains(0));
            assertFalse(p.placed(cfg,p.squad().size(),(g,i)->false).byMechanic().containsKey("guard"));
        }
    }

    @Test void nineTypesPinOnlyTestSelectionsWithoutAllocationsOrNaturalStateAndSurviveReload() {
        assertEquals(Set.of(NaturalEntryPlan.Type.values()),AcceptanceFixtures.all().stream().map(AcceptanceFixtures.Fixture::door).collect(Collectors.toSet()));
        var data=new ExpeditionSavedData();int x=4;
        for(var f:AcceptanceFixtures.all()) {
            var record=f.record(sample(f.door(),x),AcceptanceFixtures.DEFAULT_SEED);x+=16;
            assertNull(record.destination());assertEquals(PortalRecord.Phase.NEW,record.phase());assertTrue(record.visits().snapshot().isEmpty());
            if(record.kind()==PortalKind.GOLD)assertNull(record.selection());
            else {assertEquals(f.choice(),record.selection());
                if(Set.of("camp_i","camp_ii","camp_iii","camp_iv","camp_v").contains(f.id()))
                    assertEquals("expedition_bridge:merchant_campsite",record.selection().content().id(),
                            "comparison gates pin the current production catalog entry");
                else if(Set.of("monastery_ii","monastery_iii","monastery_iv","monastery_v").contains(f.id()))
                    assertEquals("expedition_bridge:monastery",record.selection().content().id(),
                            "the reuse gate pins the current production monastery entry");
                else if(Set.of("pub_ii","pub_iii","pub_iv","pub_v").contains(f.id()))
                    assertEquals("expedition_bridge:greenwood_pub",record.selection().content().id(),
                            "the tavern gates pin the current production pub entry");
                else if(Set.of("display_bath_ii","display_bath_v").contains(f.id()))
                    assertEquals("expedition_bridge:bathhouse",record.selection().content().id());
                else if(Set.of("material_nest_ii","material_nest_iv").contains(f.id()))
                    assertEquals("expedition_bridge:mechanical_nest",record.selection().content().id());
                else if(Set.of("hind_iv","hind_v","material_palace_ii","palace_iv","palace_v").contains(f.id()))
                    assertEquals("expedition_bridge:"+(f.id().startsWith("hind")?"ceryneian_hind":"shiraz_palace"),record.selection().content().id());
                else if(Set.of("infested_iv","infested_v").contains(f.id()))
                    assertEquals("expedition_bridge:infested_temple",record.selection().content().id());
                else if(Set.of("plague_ii","plague_iii","plague_iv","plague_v").contains(f.id()))
                    assertEquals("expedition_bridge:plague_asylum",record.selection().content().id());
                else if(Set.of("thornborn_iv","thornborn_v").contains(f.id()))
                    assertEquals("expedition_bridge:thornborn_towers",record.selection().content().id());
                else if(Set.of("loot_house_i","loot_fort_ii","loot_towers_iii").contains(f.id()))
                    assertEquals("expedition_bridge:"+Map.of("loot_house_i","mushroom_house","loot_fort_ii","illager_fort",
                            "loot_towers_iii","bandit_towers").get(f.id()),record.selection().content().id());
                else if(f.door().exclusive())assertEquals("expedition_bridge:"+(f.door()==NaturalEntryPlan.Type.EMBER?"illager_fort":"bandit_towers"),record.selection().content().id());
                else assertTrue(record.selection().content().id().startsWith("expedition_bridge:acceptance/"));}
            data.add(record);
        }
        var restored=ExpeditionSavedData.load(data.save(new CompoundTag()));
        assertEquals(AcceptanceFixtures.all().size(),restored.records().size());assertNull(restored.naturalPolicy());assertTrue(restored.travel().operations().isEmpty());
        for(var p:data.records()) {
            var copy=restored.get(p.id());assertEquals(p.door(),copy.door());assertEquals(p.selection(),copy.selection());assertEquals(p.entrance(),copy.entrance());
            assertEquals(PortalRecord.Phase.NEW,copy.phase());assertNull(copy.destination());assertFalse(restored.naturalAttempted(p.id()));
        }
        assertFalse(DungeonCatalog.disabled().enabled());assertTrue(DungeonCatalog.disabled().entries().isEmpty());
    }
    @Test void repeatedProvisioningHasStableIdentityAndCannotReplaceSavedRecords() {
        for(var f:AcceptanceFixtures.all()) {
            var site=sample(f.door(),4);
            var p=f.record(site,42);var data=new ExpeditionSavedData();data.add(p);
            p.quarantine("simulated interrupted placement");
            var restored=ExpeditionSavedData.load(data.save(new CompoundTag()));var retry=f.record(site,42);
            assertEquals(p.id(),retry.id());assertThrows(IllegalArgumentException.class,()->restored.add(retry));
            assertEquals(PortalRecord.Phase.FAILED,restored.get(retry.id()).phase());
            assertNotEquals(p.id(),f.record(site,43).id());
            assertNotEquals(p.id(),f.record(sample(f.door(),12),42).id());
            assertThrows(IllegalArgumentException.class,()->f.record(new PortalRecord.Site("dimdoors:dungeon_pockets",4,70,4),42));
        }
    }
    @Test void representativeCasesHaveOriginalResourceEvidenceAndKeepRewardRoomSeparate() throws Exception {
        var audit=JsonParser.parseString(Files.readString(Path.of("../audit/content-catalog-audit.json"))).getAsJsonObject();
        for(var f:AcceptanceFixtures.all()) {
            if(f.choice()==null)continue;
            var spec=f.choice().content();assertNotEquals("dimdoors:dungeon/upwards_t_treasure",spec.target());
            if(spec.provider()==DungeonSpec.Provider.APOTHEOSIS) {
                var pilot=ApoTowerPilot.forTarget(spec.target());
                assertNotNull(pilot);
                assertEquals(pilot.spec(),spec); // Pinned NBT, processor and loot checked by ApoTowerPilotTest.
                assertEquals(NaturalEntryPlan.Type.WARPED,f.door());
                continue;
            }
            if(spec.provider()==DungeonSpec.Provider.BIC) {
                var external=JsonParser.parseString(Files.readString(Path.of("../audit/bic-structures.json"))).getAsJsonObject();
                var references=external.getAsJsonArray("structures").asList().stream().map(JsonElement::getAsJsonObject)
                        .filter(item->spec.target().equals(item.get("id").getAsString())).toList();
                assertEquals(1,references.size(),spec.target());
                var pilot=BicPilot.forTarget(spec.target());
                assertNotNull(pilot);
                assertEquals(pilot.template,references.get(0).get("template").getAsString());
                var templates=external.getAsJsonArray("templates").asList().stream().map(JsonElement::getAsJsonObject)
                        .filter(item->pilot.template.equals(item.get("id").getAsString())).toList();
                assertEquals(1,templates.size());
                var loot=templates.get(0).getAsJsonObject("loot");
                if(pilot==BicPilot.HOUNDS || pilot==BicPilot.PUMPKIN) assertEquals(0,loot.size());
                else if(pilot==BicPilot.FIREWELL) assertEquals(1,loot.get("minecraft:chests/firewell_d").getAsInt());
                else if(pilot==BicPilot.CARAVAN) assertEquals(2,loot.get("minecraft:chests/shater").getAsInt());
                else if(pilot==BicPilot.DARK_TOWER) {
                    assertEquals(4,loot.size());
                    assertEquals(2,loot.get("minecraft:chests/basic_chest").getAsInt());
                    for(int i=1;i<=3;i++)assertEquals(i==1?3:2,loot.get("minecraft:chests/chest_level_"+i).getAsInt());
                } else {
                    assertEquals(4,loot.get("minecraft:chests/basic_chest").getAsInt());
                    assertEquals(1,loot.get("minecraft:chests/chest_level_1").getAsInt());
                }
                assertEquals(pilot.spec(),spec);
                continue;
            }
            String group=spec.provider()==DungeonSpec.Provider.WDA?"structures":"native";
            var matches=new ArrayList<JsonObject>();for(var entry:audit.getAsJsonArray(group)) {
                var item=entry.getAsJsonObject();if(spec.target().equals(item.get("id").getAsString()))matches.add(item);
            }
            assertEquals(1,matches.size(),spec.target());var item=matches.get(0);
            if(spec.provider()==DungeonSpec.Provider.WDA) {
                // Compare the raw resource graph to the exact known gaps, including the two
                // mechanical nest aliases and approved spawner substitute. Extra gaps must fail.
                var expected=WdaKnownResourceGaps.missing(spec.target(),id->false,id->false).stream()
                        .map(r->(r.pool()?"pool:":"template:")+r.id()).toList();
                var missing=new ArrayList<String>();
                item.getAsJsonObject("graph").getAsJsonArray("missing").forEach(e->missing.add(e.getAsString()));
                assertEquals(expected,missing,spec.target());
                assertTrue(item.getAsJsonObject("graph").getAsJsonArray("unsupported").isEmpty());
                if(spec.target().endsWith(":keep_kayra")) {
                    assertEquals(250,item.getAsJsonArray("maxSingleTemplateDimensions").get(1).getAsInt());
                    assertEquals(512,f.minimumPocketHeight());assertEquals(4,spec.exits());
                }
            } else {
                assertTrue(item.get("directSchematicGenerator").getAsBoolean());assertEquals("default",item.get("resourcePack").getAsString());
                assertFalse(item.getAsJsonArray("originalRifts").isEmpty());assertEquals(0,spec.exits());
            }
        }
        var unstable=AcceptanceFixtures.all().stream().filter(f->f.door()==NaturalEntryPlan.Type.UNSTABLE).findFirst().orElseThrow();
        assertEquals(3,unstable.choice().tier());assertTrue(unstable.door().block.endsWith("minecraft_bamboo_door"));
    }
    @Test void merchantCampComparisonGatesShareStructureSeedAndThisRoundsConfig() {
        var tierI=AcceptanceFixtures.all().stream().filter(f->f.id().equals("camp_i")).findFirst().orElseThrow();
        var tierII=AcceptanceFixtures.all().stream().filter(f->f.id().equals("camp_ii")).findFirst().orElseThrow();
        var tierIII=AcceptanceFixtures.all().stream().filter(f->f.id().equals("camp_iii")).findFirst().orElseThrow();
        assertEquals(NaturalEntryPlan.Type.CHERRY,tierI.door());assertEquals(NaturalEntryPlan.Type.OAK,tierII.door());
        assertEquals(NaturalEntryPlan.Type.DARK_OAK,tierIII.door());
        assertEquals(1,tierI.choice().tier());assertEquals(2,tierII.choice().tier());assertEquals(3,tierIII.choice().tier());
        assertEquals(tierI.choice().content(),tierII.choice().content(),"all camp gates pin the same production entry");
        assertEquals(tierII.choice().content(),tierIII.choice().content());
        // Same structure seed through the default; the same structure graph must generate in all three.
        var p1=tierI.record(new PortalRecord.Site("minecraft:overworld",100,70,100),AcceptanceFixtures.DEFAULT_SEED);
        var p2=tierII.record(new PortalRecord.Site("minecraft:overworld",200,70,200),AcceptanceFixtures.DEFAULT_SEED);
        var p3=tierIII.record(new PortalRecord.Site("minecraft:overworld",300,70,300),AcceptanceFixtures.DEFAULT_SEED);
        assertEquals(p1.seed(),p2.seed());assertEquals(p2.seed(),p3.seed());
        assertEquals(p1.selection().content().target(),p2.selection().content().target());
        assertEquals(p2.selection().content().target(),p3.selection().content().target());
        // Tier I keeps the original NPCs; tier II filters and replaces with the audited melee roster;
        // tier III keeps the same filter and adds the audited ranged companion to the mix.
        var spec=tierII.choice().content();
        assertTrue(spec.encounters().get(1)==null || spec.encounters().get(1).isEmpty(),"tier I has no encounter override");
        assertEquals(List.of(EncounterPolicy.HOSTILE_ONLY,EncounterPolicy.HOSTILE_REPLACE),spec.encounters().get(2));
        assertEquals(List.of("minecraft:zombie"),spec.encounterReplacements().get(2));
        assertEquals(List.of(EncounterPolicy.HOSTILE_ONLY,EncounterPolicy.HOSTILE_REPLACE),spec.encounters().get(3));
        assertEquals(List.of("minecraft:zombie","minecraft:skeleton"),spec.encounterReplacements().get(3));
        assertTrue(EncounterPolicy.reviewedReplacement("minecraft:zombie"));
        assertTrue(EncounterPolicy.reviewedReplacement("minecraft:skeleton"),"the audited ranged companion is open for the III-tier mix");
        assertFalse(EncounterPolicy.reviewedReplacement("minecraft:cow"),"friendly mobs are never reviewed replacements");
        for(int tier=4;tier<=5;tier++)
            assertEquals(List.of(EncounterPolicy.HOSTILE_ONLY),spec.encounters().get(tier),"tiers IV/V use budget replacements, never plain 1:1 rosters");
    }

    @Test void monasteryReusesTheAuditedReplacementRulesAtTierTwo() {
        var gate=AcceptanceFixtures.all().stream().filter(f->f.id().equals("monastery_ii")).findFirst().orElseThrow();
        assertEquals(NaturalEntryPlan.Type.OAK,gate.door());assertEquals(2,gate.choice().tier());
        var spec=gate.choice().content();
        assertEquals("expedition_bridge:monastery",spec.id());
        assertEquals("dungeons_arise:monastery",spec.target());
        assertTrue(spec.encounters().get(1)==null || spec.encounters().get(1).isEmpty(),"tier I keeps the original monastery NPCs");
        assertEquals(List.of(EncounterPolicy.HOSTILE_ONLY,EncounterPolicy.HOSTILE_REPLACE),spec.encounters().get(2));
        assertEquals(List.of("minecraft:zombie"),spec.encounterReplacements().get(2));
        for(int tier=3;tier<=5;tier++)
            assertEquals(List.of(EncounterPolicy.HOSTILE_ONLY),spec.encounters().get(tier),"the budget replaces filtered slots without enabling plain 1:1 replacement");
        assertFalse(EncounterPolicy.keepsTemplateEntity(spec,2,"minecraft:villager"),"villagers are filtered at tier II");
        assertFalse(EncounterPolicy.keepsTemplateEntity(spec,2,"minecraft:iron_golem"),"neutral golems are filtered at tier II");
        assertTrue(EncounterPolicy.keepsTemplateEntity(spec,2,"minecraft:zombie"));
        // Same generic pipeline as the camp: pinned roster + deterministic pick + whole-batch footing check.
        assertTrue(EncounterPolicy.replacesDroppedEntities(spec,2));
        assertEquals(List.of("minecraft:zombie"),EncounterPolicy.replacementRoster(spec,2));
        assertTrue(EncounterPolicy.reviewedReplacement(EncounterPolicy.replacementRoster(spec,2).get(0)));
        var record=gate.record(new PortalRecord.Site("minecraft:overworld",400,70,400),AcceptanceFixtures.DEFAULT_SEED);
        assertEquals(AcceptanceFixtures.DEFAULT_SEED,record.seed());
    }

    @Test void campBudgetGatePinsTheBudgetSampleWithoutTouchingProductionRosters() {
        var gate=AcceptanceFixtures.all().stream().filter(f->f.id().equals("camp_budget")).findFirst().orElseThrow();
        assertEquals(NaturalEntryPlan.Type.DARK_OAK,gate.door());assertEquals(3,gate.choice().tier());
        var spec=gate.choice().content();
        assertTrue(spec.id().startsWith("expedition_bridge:acceptance/"),
                "the budget sample is an engineering case, not a production entry");
        assertEquals("dungeons_arise:merchant_campsite",spec.target());
        assertEquals(List.of(EncounterPolicy.HOSTILE_ONLY),spec.encounters().get(3));
        assertTrue(spec.encounterReplacements().isEmpty(),"the budget path carries no plain roster");
        assertFalse(EncounterPolicy.replacesDroppedEntities(spec,3));
        var cfg=EncounterBudget.configFor(spec,3);
        assertEquals(AcceptanceFixtures.CAMP_BUDGET_SAMPLE,cfg);
        assertEquals(10,cfg.budget());
        assertEquals(Set.of("melee","ranged"),cfg.roles().keySet());
        assertEquals(1,cfg.role("melee").cost());assertEquals(6,cfg.role("melee").cap());
        assertEquals(2,cfg.role("ranged").cost());assertEquals(2,cfg.role("ranged").cap());
        // Same structure seed as the camp comparison gates: the same graph generates.
        var record=gate.record(new PortalRecord.Site("minecraft:overworld",500,70,500),AcceptanceFixtures.DEFAULT_SEED);
        assertEquals(AcceptanceFixtures.DEFAULT_SEED,record.seed());
        var camp=AcceptanceFixtures.all().stream().filter(f->f.id().equals("camp_iii")).findFirst().orElseThrow();
        assertEquals(record.selection().content().target(),camp.choice().content().target());
        // camp_iii keeps the plain runtime-validated roster and no budget at tier III;
        // the production entry formalizes budgets at IV (elite) and V (boss) only.
        assertNull(camp.choice().content().encounterBudget().get(3),
                "tier III keeps the plain runtime-validated roster for the camp_iii regression gate");
        assertNotNull(camp.choice().content().encounterBudget().get(4),"production camp IV carries the elite budget");
        assertNotNull(camp.choice().content().encounterBudget().get(5),"production camp V carries the boss budget");
        assertTrue(EncounterPolicy.replacesDroppedEntities(camp.choice().content(),3));
    }

    @Test void keepTestTerrainAlignsWithOriginalLowFloorWithoutCroppingTheTallTemplate() throws Exception {
        var fixture=AcceptanceFixtures.all().stream().filter(f->f.id().equals("crimson_keep")).findFirst().orElseThrow();
        assertFalse(dev.expedition.bridge.domain.ReleaseSites.requiresSettlement(fixture.choice().content()));
        assertTrue(dev.expedition.bridge.domain.ReleaseSites.requiresSettlement(dev.expedition.bridge.domain.KayraSite.spec()));
        var e=fixture.choice().content().environment();
        var evidence=JsonParser.parseString(Files.readString(Path.of("../audit/keep-kayra-ground-evidence.json"))).getAsJsonObject();
        int base=evidence.get("firstPieceMinY").getAsInt(),feet=evidence.get("localFeetY").getAsInt();
        assertEquals(base+feet,e.firstFreeY());assertEquals(65,e.firstFreeY());
        assertEquals(31,evidence.get("formerTestFirstFreeY").getAsInt()-e.firstFreeY());
        assertTrue(evidence.get("reachableConservativeInteriorCells").getAsInt()>50);
        assertEquals(165,evidence.getAsJsonArray("exampleLocalRoute").get(0).getAsJsonArray().get(0).getAsInt());
        var building=new BlockBounds(-81,base,-81,81,base+249,81);
        var island=new IslandPlan(building,e.firstFreeY(),e.padding(),e.rim(),e.foundationDepth(),e.surface());
        assertThrows(IllegalArgumentException.class,()->ReservationGeometry.plan(island.completeBounds(),16,0,256));
        var reservation=ReservationGeometry.plan(island.completeBounds(),16,0,512);
        assertEquals(314,reservation.padded().height());assertEquals(250,building.height());
        var moved=reservation.translatedContent(4096,8192);
        var shifted=island.move(moved.minX()-island.completeBounds().minX(),moved.minY()-island.completeBounds().minY(),moved.minZ()-island.completeBounds().minZ());
        assertEquals(feet,shifted.firstFreeY()-shifted.building().minY());
        assertTrue(shifted.completeBounds().contains(shifted.entryX(),shifted.firstFreeY()+1,shifted.entryZ()));
    }
    @Test void isolatedFixturesUseDimensionSpecificIdsAndKeepCherryInTheOverworld() {
        var nether=new PortalRecord.Site("minecraft:the_nether",site.x(),site.y(),site.z());
        var end=new PortalRecord.Site("minecraft:the_end",site.x(),site.y(),site.z());
        for(var fixture:AcceptanceFixtures.all()) {
            if(fixture.door().exclusive()) {
                assertThrows(IllegalArgumentException.class,()->fixture.record(site,42));
                var wrong=fixture.door()==NaturalEntryPlan.Type.EMBER?end:nether;
                assertThrows(IllegalArgumentException.class,()->fixture.record(wrong,42));
                assertEquals(fixture.door(),fixture.record(sample(fixture.door(),4),42).door());
            } else if(fixture.door()==NaturalEntryPlan.Type.CHERRY) {
                assertThrows(IllegalArgumentException.class,()->fixture.record(nether,42));
                assertThrows(IllegalArgumentException.class,()->fixture.record(end,42));
            } else {
                var a=fixture.record(nether,42);var b=fixture.record(end,42);
                assertNotEquals(fixture.record(site,42).id(),a.id());assertNotEquals(a.id(),b.id());
                assertEquals(nether,a.entrance());assertEquals(end,b.entrance());
            }
        }
    }
}
