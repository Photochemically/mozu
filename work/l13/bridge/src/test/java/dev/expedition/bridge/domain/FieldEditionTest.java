package dev.expedition.bridge.domain;

import com.google.gson.*;
import dev.expedition.bridge.content.DungeonSpecJson;
import dev.expedition.bridge.storage.PortalNbt;
import dev.expedition.bridge.worldgen.CareerPiece;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class FieldEditionTest {
    static JsonObject json(String name){
        try(var stream=Objects.requireNonNull(FieldEditionTest.class.getResourceAsStream(
                "/data/expedition_bridge/expedition_dungeons/"+name+".json"))){
            return JsonParser.parseReader(new InputStreamReader(stream,StandardCharsets.UTF_8)).getAsJsonObject();
        }catch(IOException e){throw new UncheckedIOException(e);}
    }
    static final MechanicRegistry MECHANICS=MechanicRegistry.read(json("mechanics"));
    static final List<DungeonSpec> MAPS=List.of("merchant_campsite","monastery","small_prairie_house","greenwood_pub",
            "thornborn_towers","shiraz_palace","plague_asylum","infested_temple","ceryneian_hind").stream()
            .map(name->DungeonSpecJson.read("expedition_bridge:"+name,json(name))).toList();
    static DungeonCatalog catalog(String edition){
        return new DungeonCatalog(true,MAPS,List.of(1,0,0,0,0),InstanceRespawnRoster.defaults(),
                Map.of(),MECHANICS,null,edition);
    }
    @Test void cherryIsExclusiveByDoorNotTier(){
        var c=catalog(FieldEdition.VERSION);
        var jobs=new HashSet<String>();var maps=new HashSet<String>();var variants=new HashSet<String>();
        for(int seed=0;seed<4096;seed++){
            var chosen=c.select(PortalKind.EXPLORATION,1,seed);
            assertTrue(chosen.hasHouse());
            jobs.add(chosen.field());maps.add(chosen.content().target());variants.add(FieldTemplates.house(chosen.field(),seed).id());
            assertEquals(chosen,c.select(PortalKind.EXPLORATION,1,seed));
            assertFalse(c.select(PortalKind.UNSTABLE,0,seed).hasHouse());
            for(int t=2;t<=5;t++)assertFalse(c.select(PortalKind.EXPLORATION,t,seed).hasHouse());
        }
        assertEquals(Set.copyOf(FieldEdition.CHERRY),maps);
        assertEquals(Set.copyOf(FieldEdition.JOBS),jobs);
        assertEquals(25,variants.size());
        var counts=new TreeMap<String,Integer>();
        for(int i=0;i<100;i++)counts.merge(FieldEdition.cherryTarget(i),1,Integer::sum);
        assertEquals(List.of(70,20,10),FieldEdition.CHERRY.stream().map(counts::get).toList());
        assertThrows(IllegalArgumentException.class,()->catalog("grass_v2"));
        assertThrows(IllegalArgumentException.class,()->new DungeonCatalog.Choice(1,MAPS.get(3),null,"engineer"));
    }
    @Test void newEditionNeverLeaksToOldOrUnrelatedMaps(){
        var c=catalog(FieldEdition.VERSION);
        for(String name:List.of("merchant_campsite","monastery","greenwood_pub")){
            assertTrue(NaturalGenerationRules.consumeValidDraw(true,SourceDimensions.OVERWORLD,"dungeons_arise",name,c));
            assertFalse(NaturalGenerationRules.consumeValidDraw(false,SourceDimensions.OVERWORLD,"dungeons_arise",name,c));
            assertFalse(NaturalGenerationRules.consumeValidDraw(true,SourceDimensions.OVERWORLD,"dungeons_arise",name,catalog("")));
        }
        for(var s:FieldTemplates.ALL.values()){
            assertEquals(!s.house(),FieldTemplates.grave(SourceDimensions.OVERWORLD,"born_in_chaos_v1",s.id()));
            assertFalse(FieldTemplates.grave("minecraft:the_end","born_in_chaos_v1",s.id()));
            assertEquals(s.house(),CareerPiece.matches("immersiveengineering",s.path()));
            assertFalse(CareerPiece.matches("minecraft",s.path()));
        }
        assertFalse(FieldTemplates.grave(SourceDimensions.OVERWORLD,"born_in_chaos_v1","farm"));
        assertFalse(CareerPiece.matches("immersiveengineering","village/houses/another_house"));
        assertEquals(44,FieldTemplates.ALL.size());
    }
    @Test void fixedTargetsAndMechanicSpending(){
        var totals=Map.of(FieldGarrison.CAMP_II,10,FieldGarrison.MEDIUM_II,12,FieldGarrison.MEDIUM_III,34,
                FieldGarrison.CAMP_V,46,FieldGarrison.GIANT_III,60,FieldGarrison.GIANT_V,144,FieldGarrison.LARGE_IV,72);
        var heads=Map.of(FieldGarrison.CAMP_II,10,FieldGarrison.MEDIUM_II,12,FieldGarrison.MEDIUM_III,18,
                FieldGarrison.CAMP_V,12,FieldGarrison.GIANT_III,36,FieldGarrison.GIANT_V,60,FieldGarrison.LARGE_IV,32);
        int combos=0;
        for(var spec:MAPS)for(int t=2;t<=5;t++){
            var f=FieldGarrison.forMap(spec.target(),t);if(f==null)continue;
            combos++;
            var cfg=f.config(spec.target());
            EncounterScale.validatePool(t,cfg);
            assertEquals(totals.get(f),cfg.battlePoints());
            for(int seed=0;seed<256;seed++){
                int retained=seed%4==0?3:0;
                var p=EncounterBudget.select(cfg,seed,retained,90,"default",MECHANICS);
                assertEquals(heads.get(f)-retained,p.squad().size());
                assertEquals(f.ranks().subList(0,p.squad().size()),p.squadRoles());
                assertTrue(p.usedBudget()<=cfg.budget());
                assertEquals(t==5?1:0,Collections.frequency(p.squadRoles(),"boss"));
                for(int i=0;i<p.squad().size();i++){
                    int n=MECHANICS.nativeCount(p.squad().get(i))+p.squadMechanics().get(i).size()+(p.guards().get(i)>=0?1:0);
                    assertTrue(n<=2);
                }
            }
            assertTrue(EncounterBudget.select(cfg,5,0,0).squad().isEmpty());
        }
        assertEquals(13,combos);
    }
    @Test void fieldFixturesExerciseAllJobsAndPairsWithoutChangingExistingGates(){
        var cases=dev.expedition.bridge.diagnostics.AcceptanceFixtures.withSiteCases().stream()
                .filter(f->f.id().startsWith("field_")).toList();
        assertEquals(18,cases.size());
        for(var f:cases){
            var r=f.record(new PortalRecord.Site("minecraft:overworld",0,70,0),f.defaultSeed());
            assertEquals(f.choice().field(),PortalNbt.read(PortalNbt.write(r)).selection().field());
            if(f.choice().hasHouse()) {
                var unstable=new PortalRecord(UUID.randomUUID(), PortalKind.UNSTABLE,0,r.entrance(),1L);
                assertThrows(IllegalArgumentException.class,()->unstable.selectContent(f.choice()));
            }else assertNotNull(f.choice().encounter().garrison());
        }
    }
    @Test void selectionPersistsThroughReloadAndLegacyDoesNotUpgrade(){
        for(var edition:List.of("",FieldEdition.VERSION)){
            var catalog=catalog(edition);
            for(int t=1;t<=5;t++)for(int seed=0;seed<32;seed++){
                var chosen=catalog.select(PortalKind.EXPLORATION,t,seed);
                var record=new PortalRecord(UUID.randomUUID(),PortalKind.EXPLORATION,t,
                        new PortalRecord.Site("minecraft:overworld",3,70,4),seed);
                record.selectContent(chosen);
                var saved=PortalNbt.write(record);
                var restored=PortalNbt.read(saved);
                assertEquals(chosen.field(),restored.selection().field());
                assertEquals(chosen.encounter(),restored.encounterConfig());
                assertEquals(chosen.content(),restored.selection().content());
                assertEquals(edition.isEmpty(),!saved.getCompound("Selection").contains("FieldV1"));
            }
        }
    }

    @Test void onlyFreshSelectionsExpandAndOldUnbuiltGatesRetainTheirBudget(){
        int cases=0;
        for(var fixture:dev.expedition.bridge.diagnostics.AcceptanceFixtures.withSiteCases()){
            if(!fixture.id().startsWith("field_")&&!fixture.id().startsWith("kayra_"))continue;
            var selected=fixture.choice();
            var old=new DungeonCatalog.Choice(selected.tier(),selected.content(),null,selected.field()).pin(MECHANICS);
            var site=new PortalRecord.Site("minecraft:overworld",0,71,0);
            var saved=PortalNbt.write(fixture.record(site,fixture.defaultSeed()));
            var tag=saved.getCompound("Selection");
            assertEquals(selected.dense(),tag.contains("GarrisonEdition"));
            if(!selected.dense()){
                tag.putInt("GarrisonEdition",2);
                assertThrows(IllegalArgumentException.class,()->PortalNbt.read(saved));
                continue;
            }
            cases++;
            assertEquals(selected,PortalNbt.read(saved).selection());
            tag.putString("GarrisonEdition","2");
            assertThrows(IllegalArgumentException.class,()->PortalNbt.read(saved));
            tag.putInt("GarrisonEdition",3);
            assertThrows(IllegalArgumentException.class,()->PortalNbt.read(saved));
            tag.remove("GarrisonEdition");
            var resumed=PortalNbt.read(saved).selection();
            assertFalse(resumed.dense());
            assertEquals(old.encounter(),resumed.encounter());
            var cfg=selected.encounter();
            var baseline=old.encounter();
            var expected=switch(cfg.garrison()){
                case ASYLUM_IV_2 -> List.of(36,78);
                case LARGE_IV_2 -> List.of(40,82);
                case GIANT_III_2 -> List.of(44,70);
                case KEEP_IV_2 -> List.of(56,110);
                case GIANT_V_2 -> List.of(72,160);
                default -> throw new AssertionError();
            };
            assertEquals(expected,List.of(cfg.garrison().ranks().size(),cfg.battlePoints()));
            assertEquals(baseline.garrison().mechanics,cfg.garrison().mechanics);
            assertEquals(baseline.reservePoints(),cfg.reservePoints());
            EncounterScale.validatePool(selected.tier(),cfg);
            for(int seed=0;seed<96;seed++){
                int retained=seed%5,capacity=seed%2==0?100:19;
                var result=EncounterBudget.select(cfg,seed,retained,capacity,EncounterBudget.environmentKey(selected.content()),MECHANICS);
                assertEquals(Math.min(expected.get(0)-retained,capacity),result.squad().size());
                assertEquals(retained,result.pointsDeducted());
                assertTrue(result.mechanicPoints()<=cfg.garrison().mechanics);
                var survivors=java.util.stream.IntStream.range(0,result.squad().size()).filter(i->i%4!=0).boxed().toList();
                var finalPlan=result.placedSlots(cfg,survivors,(i,k)->true,(i,k)->true);
                assertTrue(finalPlan.mechanicPoints()<=result.mechanicPoints());
                assertTrue(finalPlan.usedBudget()<=result.usedBudget());
                assertTrue(result.usedBudget()<=cfg.budget());
                for(var role:List.of("boss","elite"))
                    assertEquals(Collections.frequency(baseline.garrison().ranks(),role),Collections.frequency(result.squadRoles(),role));
                for(int i=0;i<result.squad().size();i++)assertTrue(MECHANICS.nativeCount(result.squad().get(i))+
                        result.squadMechanics().get(i).size()+(result.guards().get(i)>=0?1:0)<=2);
            }
        }
        assertEquals(10,cases);
    }
}
