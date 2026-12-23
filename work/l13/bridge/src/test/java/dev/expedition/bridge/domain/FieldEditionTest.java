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
}
