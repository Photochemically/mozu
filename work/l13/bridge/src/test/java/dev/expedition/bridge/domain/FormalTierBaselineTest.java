package dev.expedition.bridge.domain;

import com.google.gson.JsonParser;
import dev.expedition.bridge.content.DungeonSpecJson;
import org.junit.jupiter.api.Test;
import java.io.File;
import java.io.InputStreamReader;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the 2026-11-29 Codex tier-weight baseline to the shipped catalog resources:
 * class probabilities split evenly across the maps of each class, converted to positive
 * integer per-map weights, with every map draftable at all five tiers. The production
 * settings stay disabled; this test forces an enabled catalog to exercise the full
 * per-map-per-tier validation.
 */
class FormalTierBaselineTest {
    private static final List<Integer> UNSTABLE = List.of(15,25,30,20,10);
    private static final Map<Integer,int[]> CLASS_PERCENT = Map.of(
            1,new int[]{55,30,12,3},2,new int[]{45,34,16,5},3,new int[]{35,35,22,8},
            4,new int[]{27,36,26,11},5,new int[]{20,35,30,15});
    private static final Map<String,Character> CLASS_OF = new LinkedHashMap<>();
    static {
        for(String id:List.of("merchant_campsite","illager_campsite","fishing_hut","wishing_well","small_prairie_house",
                "mushroom_house","giant_mushroom","illager_windmill","lighthouse","jungle_tree_house","small_blimp","native_chain_t","native_cage_monolithless"))
            CLASS_OF.put(id,'S');
        for(String id:List.of("bathhouse","abandoned_temple","greenwood_pub","mushroom_village","bandit_village","illager_fort",
                "bandit_towers","coliseum","monastery","mushroom_mines","scorched_mines","typhon","mechanical_nest"))
            CLASS_OF.put(id,'M');
        for(String id:List.of("infested_temple","plague_asylum","ceryneian_hind"))CLASS_OF.put(id,'L');
        for(String id:List.of("shiraz_palace","thornborn_towers"))CLASS_OF.put(id,'X');
    }
    /** Validated geometry/space/machinery candidates still waiting; must stay out of the weighted pool. */
    private static final Set<String> CANDIDATE_ONLY = Set.of(
            "aviary","heavenly_challenger","heavenly_conqueror","heavenly_rider","illager_corsair",
            "illager_galley","undead_pirate_ship","foundry","mining_system","keep_kayra");
    private static final Set<String> NPC_FILTERED = Set.of("merchant_campsite","greenwood_pub","mushroom_village","monastery");

    private record Loaded(boolean enabled,List<Integer> unstable,Map<String,DungeonSpec> entries) {}

    private Loaded load() throws Exception {
        var loader=getClass().getClassLoader();
        var urls=Collections.list(loader.getResources("data/expedition_bridge/expedition_dungeons"));
        assertFalse(urls.isEmpty(),"production catalog resources must be on the test classpath");
        boolean enabled=false;List<Integer> unstable=List.of();
        var entries=new LinkedHashMap<String,DungeonSpec>();
        for(URL url:urls) {
            var dir=new File(url.toURI());
            for(var file:Objects.requireNonNull(dir.listFiles((d,n)->n.endsWith(".json")))) {
                if(file.getName().equals("mechanics.json"))continue; // the mechanic registry is not a dungeon entry
                try(var reader=new InputStreamReader(file.toURI().toURL().openStream(),StandardCharsets.UTF_8)) {
                    var json=JsonParser.parseReader(reader).getAsJsonObject();
                    if(file.getName().equals("settings.json")) {
                        assertEquals(1,DungeonSpecJson.integer(json,"schema"));
                        assertFalse(json.has("external_site_batch"));
                        enabled=json.get("enabled").getAsBoolean();
                        var w=new ArrayList<Integer>();
                        for(var v:json.getAsJsonArray("unstable_tier_weights"))w.add(v.getAsBigDecimal().intValueExact());
                        unstable=w;
                    } else {
                        var id="expedition_bridge:"+file.getName().substring(0,file.getName().length()-5);
                        if(json.has("encounter_budget"))assertEquals(
                                CLASS_OF.get(id.substring("expedition_bridge:".length())).toString(),
                                json.get("encounter_size").getAsString(),id+" must use its formal size class");
                        entries.put(id,DungeonSpecJson.read(id,json));
                    }
                }
            }
        }
        return new Loaded(enabled,unstable,entries);
    }

    private static Set<String> bundledStarts(String file) throws Exception {
        var ids=new TreeSet<String>();
        try(var jar=new java.util.jar.JarFile(file)){
            for(var entry:jar.stream().filter(e->e.getName().matches("data/[^/]+/worldgen/structure_set/.+\\.json")).toList()){
                try(var reader=new InputStreamReader(jar.getInputStream(entry),StandardCharsets.UTF_8)){
                    for(var row:JsonParser.parseReader(reader).getAsJsonObject().getAsJsonArray("structures"))
                        assertTrue(ids.add(row.getAsJsonObject().get("structure").getAsString()));
                }
            }
        }
        return ids;
    }

    private DungeonCatalog releaseCatalog() throws Exception {
        var base=load();
        try(var reader=new InputStreamReader(Objects.requireNonNull(getClass().getResourceAsStream(
                "/data/expedition_bridge/expedition_dungeons/settings.json")),StandardCharsets.UTF_8)){
            return new DungeonCatalog(true,base.entries().values(),base.unstable(),InstanceRespawnRoster.defaults(),
                    dev.expedition.bridge.content.ExclusivePools.read(JsonParser.parseReader(reader).getAsJsonObject()),
                    FieldEditionTest.MECHANICS,ExternalSiteBatch.VERSION_11,FieldEdition.VERSION);
        }
    }

    @Test void fullCatalogPersistsAllFiveTiersAndSpecialRoomBudgets() throws Exception {
        var pool=releaseCatalog();
        var stock=new HashSet<String>();
        int choices=0;
        for(var spec:pool.entries()){
            int previous=0;
            for(int tier=1;tier<=5;tier++){
                var choice=DungeonCatalog.Choice.fresh(tier,spec,FieldEdition.supports(spec)?FieldEdition.VERSION:"",pool.mechanics());
                var portal=new PortalRecord(UUID.randomUUID(),PortalKind.EXPLORATION,tier,
                        new PortalRecord.Site(SourceDimensions.OVERWORLD,11,70,-45),Long.MAX_VALUE-choices);
                portal.selectContent(choice);
                var restored=dev.expedition.bridge.storage.PortalNbt.read(dev.expedition.bridge.storage.PortalNbt.write(portal));
                assertEquals(choice.content(),restored.selection().content(),spec.target());
                assertEquals(choice.tier(),restored.effectiveTier());
                assertEquals(choice.encounter(),restored.selection().encounter(),spec.target());
                assertEquals(choice.dense(),restored.selection().dense());
                assertEquals(choice.field(),restored.selection().field());
                if(ReleaseSites.needsStock(spec.target())){
                    stock.add(spec.target());
                    int units=TierCatalog.units(spec.target(),tier,1);
                    assertTrue(units>previous,spec.target());
                    previous=units;
                }
                choices++;
            }
        }
        assertEquals(255,choices);assertEquals(7,stock.size());
    }

    @Test void everyOriginalAndEachSpecialAccountIsRequiredBeforeFullActivation() throws Exception {
        var pool=releaseCatalog();
        var starts=new HashSet<String>();
        ReleaseSites.validate(pool,true,0,512,512,starts::add,TierCatalog::supports);
        assertEquals(74,starts.size());
        assertTrue(starts.contains("born_in_chaos_v1:farm"));
        for(String missing:starts)
            assertThrows(IllegalStateException.class,()->ReleaseSites.validate(pool,true,0,512,512,
                    id->!missing.equals(id),TierCatalog::supports),missing);
        for(var entry:pool.entries())if(ReleaseSites.needsStock(entry.target()))
            assertThrows(IllegalStateException.class,()->ReleaseSites.validate(pool,true,0,512,512,
                    starts::contains,id->!id.equals(entry.target())));
        assertThrows(IllegalStateException.class,()->ReleaseSites.validate(pool,false,0,512,512,starts::contains,TierCatalog::supports));
        for(int[] shape:List.of(new int[]{-64,512,512},new int[]{0,256,256},new int[]{0,512,256}))
            assertThrows(IllegalStateException.class,()->ReleaseSites.validate(pool,true,shape[0],shape[1],shape[2],
                    starts::contains,TierCatalog::supports));
        assertThrows(IllegalStateException.class,()->ReleaseSites.validate(DungeonCatalog.disabled(),true,0,512,512,
                starts::contains,TierCatalog::supports));
    }

    @Test void elevenCoversTheRealStartsAndRetainsOnlyTheIntendedFarm() throws Exception {
        var bic=System.getenv("MOZU_BIC_JAR");
        var apo=System.getenv("MOZU_APO_JAR");
        var ie=System.getenv("MOZU_IE_JAR");
        org.junit.jupiter.api.Assumptions.assumeTrue(bic!=null && apo!=null && ie!=null);
        var base=load();
        var pool=new DungeonCatalog(true,base.entries().values(),base.unstable(),InstanceRespawnRoster.defaults(),
                Map.of(),FieldEditionTest.MECHANICS,ExternalSiteBatch.VERSION_11,FieldEdition.VERSION);
        var wda=bundledStarts("libs/DungeonsArise-1.20.x-2.1.58-release.jar");
        assertEquals(37,wda.size());
        for(String id:wda){
            assertTrue(pool.includesWda(id),id);
            assertTrue(NaturalGenerationRules.consumeValidDraw(true,SourceDimensions.OVERWORLD,"dungeons_arise",
                    id.substring(id.indexOf(':')+1),pool));
            assertEquals(1,pool.entries().stream().filter(s->s.target().equals(id)).count());
        }
        var all=bundledStarts(bic);
        assertEquals(31,all.size());
        all.addAll(bundledStarts(apo));
        assertEquals(35,all.size());
        int graves=0;
        var groups=EnumSet.noneOf(TowerRoutes.class);
        for(var id:all){
            var key=id.split(":");
            var route=TowerRoutes.find(SourceDimensions.OVERWORLD,id);
            if(FieldTemplates.grave(SourceDimensions.OVERWORLD,key[0],key[1])){
                graves++;assertNull(route);continue;
            }
            if(id.equals("born_in_chaos_v1:farm")){assertNull(route);continue;}
            assertNotNull(route,id);groups.add(route);
            assertEquals(1,pool.entries().stream().filter(s->s.target().equals(route.destination.target())).count());
        }
        var registered=new HashSet<>(wda);registered.addAll(all);
        assertEquals(72,registered.size());
        try(var jar=new java.util.jar.JarFile("libs/DungeonsArise-1.20.x-2.1.58-release.jar")){
            for(String name:List.of("small_prairie_house","giant_mushroom")){
                assertNotNull(jar.getEntry("data/dungeons_arise/worldgen/structure/"+name+".json"));
                assertTrue(registered.add("dungeons_arise:"+name));
            }
        }
        ReleaseSites.validate(releaseCatalog(),true,0,512,512,registered::contains,TierCatalog::supports);
        assertEquals(19,graves);
        assertEquals(EnumSet.allOf(TowerRoutes.class),groups);
        try(var jar=new java.util.jar.JarFile(ie)){
            String prefix="data/immersiveengineering/structures/";
            var houses=jar.stream().map(java.util.jar.JarEntry::getName)
                    .filter(s->s.startsWith(prefix+"village/houses/") && s.endsWith(".nbt")).toList();
            assertEquals(25,houses.size());
            for(String house:houses)assertTrue(dev.expedition.bridge.worldgen.CareerPiece.matches(
                    "immersiveengineering",house.substring(prefix.length(),house.length()-4)),house);
        }
        for(int seed=0;seed<512;seed++){
            var cherry=pool.select(PortalKind.EXPLORATION,1,seed);
            assertTrue(cherry.hasHouse() && FieldEdition.CHERRY.contains(cherry.content().target()));
        }
    }

    @Test void firstExternalBatchPreservesEveryClassShareAndDoesNotDuplicateTickets() throws Exception {
        verifyBatch(false,34,210);
    }
    @Test void trappedBatchPreservesClassSharesAndHasNoDuplicateTickets() throws Exception {
        verifyBatch(true,37,126);
    }
    @Test void moundBatchKeepsTheOriginalSizeShares() throws Exception {
        verifyBatch(true,38,798);
    }
    @Test void fleetBatchKeepsSizeSharesAndBothHullStartsShareOneTicket() throws Exception {
        verifyBatch(true,42,342);
        verifyBatch(true,43,342);
        verifyBatch(true,44,342);
        verifyBatch(true,45,228);
        verifyBatch(true,46,1140);
        verifyBatch(true,49,1140);
        verifyBatch(true,50,7980);
        verifyBatch(true,51,7980);
    }
    private void verifyBatch(boolean traps,int total,int scale) throws Exception {
        var base=load();
        var initial=new ArrayList<>(base.entries().values());
        var dir=java.nio.file.Path.of("src/main/resources/data/expedition_bridge/expedition_dungeons");
        var registry=MechanicRegistry.read(JsonParser.parseString(java.nio.file.Files.readString(dir.resolve("mechanics.json"))).getAsJsonObject());
        var themes=dev.expedition.bridge.content.ExclusivePools.read(JsonParser.parseString(
                java.nio.file.Files.readString(dir.resolve("settings.json"))).getAsJsonObject());
        String version=total==50?ExternalSiteBatch.VERSION_10:total==49?ExternalSiteBatch.VERSION_9:total==46?ExternalSiteBatch.VERSION_8:total==45?ExternalSiteBatch.VERSION_7:total==44?ExternalSiteBatch.VERSION_6:total==43?ExternalSiteBatch.VERSION_5:total==42?ExternalSiteBatch.VERSION_4:total==38?ExternalSiteBatch.VERSION_3:traps?ExternalSiteBatch.VERSION_2:ExternalSiteBatch.VERSION;
        if(total==51)version=ExternalSiteBatch.VERSION_11;
        var pool=new DungeonCatalog(true,initial,base.unstable(),InstanceRespawnRoster.defaults(),themes,registry,version);
        assertEquals(total==51,pool.routesPumpkin());
        assertEquals(traps,pool.routesTrappedTowers());
        assertEquals(total>=38,pool.routesHounds());
        assertEquals(total>=42,pool.routesFleet());
        assertEquals(total>=43,pool.routesDark());
        assertEquals(total>=44,pool.includesWda(FoundryBudget.START));
        assertEquals(total>=46,pool.includesWda(AviarySite.TARGET));
        assertEquals(total>=50,pool.includesWda(KayraSite.TARGET));
        assertEquals(total>=50,NaturalGenerationRules.consumeValidDraw(true,SourceDimensions.OVERWORLD,"dungeons_arise","keep_kayra",pool));
        for(var ship:SkySite.values())assertEquals(total>=49,pool.includesWda(ship.target));
        assertFalse(NaturalGenerationRules.consumeValidDraw(true,SourceDimensions.END,"dungeons_arise","aviary",pool));
        assertEquals(total>=45,pool.includesWda(MiningSite.TARGET));
        assertEquals(total>=45,NaturalGenerationRules.consumeValidDraw(true,SourceDimensions.OVERWORLD,"dungeons_arise","mining_system",pool));
        assertEquals(total>=44,NaturalGenerationRules.consumeValidDraw(true,SourceDimensions.OVERWORLD,"dungeons_arise","foundry",pool));
        for(var site:FleetSite.values())if(site!=FleetSite.LOOKOUT)assertEquals(total>=42,pool.includesWda(site.target));
        assertThrows(IllegalArgumentException.class,()->new DungeonCatalog(true,initial,base.unstable(),
                InstanceRespawnRoster.defaults(),themes,registry,"external_sites_v0"));
        assertTrue(pool.routesExternalSites());
        assertEquals(total,pool.entries().size());
        assertEquals(total,pool.entries().stream().map(DungeonSpec::target).distinct().count());
        assertEquals(Math.min(43,total)-31+(total==51?1:0),pool.entries().stream().filter(ExternalSiteBatch::candidate).count());
        assertFalse(new DungeonCatalog(false,initial,base.unstable(),InstanceRespawnRoster.defaults(),themes,registry,true).routesExternalSites());
        Collections.reverse(initial);
        var again=new DungeonCatalog(true,initial,base.unstable(),InstanceRespawnRoster.defaults(),themes,registry,version);
        assertEquals(pool.entries(),again.entries());
        for(int tier=1;tier<=5;tier++) {
            int[] totals=new int[4];
            for(var spec:pool.entries()) {
                var sky=SkySite.find(spec.target());
                char cls=sky!=null?(sky==SkySite.CHALLENGER?'X':'L'):KayraSite.selected(spec)||AviarySite.selected(spec)||FoundrySite.selected(spec)||MiningSite.selected(spec)?'X':ExternalSiteBatch.candidate(spec)?(ExternalLoot.caravan(spec.target())||DarkSite.selected(spec)||FleetSite.selected(spec)!=null?'M':'S'):
                        CLASS_OF.get(spec.id().substring("expedition_bridge:".length()));
                totals["SMLX".indexOf(cls)]+=spec.tierWeight(tier);
                assertTrue(spec.tierWeight(tier)>0);
            }
            assertEquals(scale*100,Arrays.stream(totals).sum());
            for(int i=0;i<4;i++)assertEquals(CLASS_PERCENT.get(tier)[i]*scale,totals[i]);
            var drawn=new HashSet<String>();
            for(int seed=0;seed<4096;seed++) {
                var choice=pool.select(PortalKind.EXPLORATION,tier,seed);
                drawn.add(choice.content().id());
                if(ExternalSiteBatch.candidate(choice.content()))
                    assertEquals(tier>=4,choice.snapshot()!=null);
                if(seed<50)assertEquals(choice,again.select(PortalKind.EXPLORATION,tier,seed));
            }
            assertEquals(total,drawn.size());
        }
        assertThrows(IllegalArgumentException.class,()->ExternalSiteBatch.expand(initial.subList(1,31)));
        assertThrows(IllegalArgumentException.class,()->ExternalSiteBatch.expand(pool.entries()));
        for(var route:TowerRoutes.values())if(!ExternalSiteBatch.includes(route))
            assertThrows(IllegalArgumentException.class,()->ExternalSiteBatch.spec(route));
    }

    @Test void productionCatalogLoadsAndValidatesAsAnEnabledPool() throws Exception {
        var loaded=load();
        assertFalse(loaded.enabled(),"formal pool stays disabled until runtime acceptance");
        assertEquals(UNSTABLE,loaded.unstable(),"bamboo unstable door baseline is I..V = 15/25/30/20/10");
        assertEquals(CLASS_OF.size(),loaded.entries().size(),"catalog contains every map in the audited baseline");
        assertEquals(CLASS_OF.keySet(),new TreeSet<>(loaded.entries().keySet().stream()
                .map(id->id.substring("expedition_bridge:".length())).toList()),
                "entry set must match the class table exactly");
        for(var id:CANDIDATE_ONLY)
            assertFalse(loaded.entries().containsKey("expedition_bridge:"+id),id+" must stay a candidate, not a weighted pool entry");
        // Forcing enabled exercises the per-map five-tier positive-weight validation without touching runtime state.
        var catalog=new DungeonCatalog(true,loaded.entries().values(),loaded.unstable());
        assertEquals(Set.of(DungeonSpec.Provider.WDA,DungeonSpec.Provider.NATIVE),
                catalog.entries().stream().map(DungeonSpec::provider).collect(java.util.stream.Collectors.toSet()));
        assertEquals(loaded.entries().size(),catalog.entries().size());
        for(var spec:catalog.entries()) {
            for(int tier=1;tier<=5;tier++)assertTrue(spec.tierWeight(tier)>0,spec.id()+" must be draftable at tier "+tier);
        }
    }

    @Test void perMapWeightsReproduceTheClassProbabilitiesExactly() throws Exception {
        var loaded=load();
        for(int tier=1;tier<=5;tier++) {
            int[] pct=CLASS_PERCENT.get(tier);
            final int t=tier;
            long[] classTotal=new long[4];long grand=0;
            for(var spec:loaded.entries().values()) {
                char cls=CLASS_OF.get(spec.id().substring("expedition_bridge:".length()));
                classTotal["SMLX".indexOf(cls)]+=spec.tierWeight(tier);grand+=spec.tierWeight(tier);
            }
            for(int i=0;i<4;i++)
                assertEquals((long)pct[i]*grand,classTotal[i]*100,
                        "tier "+tier+" class "+(char)('S'+i)+" share must match the Codex baseline");
            // Within a class every map carries the identical even split.
            for(char cls:"SMLX".toCharArray()) {
                var values=loaded.entries().values().stream()
                        .filter(s->CLASS_OF.get(s.id().substring("expedition_bridge:".length()))==cls)
                        .map(s->s.tierWeight(t)).distinct().toList();
                assertEquals(1,values.size(),"tier "+tier+" class "+cls+" must be split evenly");
            }
        }
    }

    @Test void encounterOverridesAreLimitedToTheFourNpcBuildings() throws Exception {
        var loaded=load();
        for(var spec:loaded.entries().values()) {
            var name=spec.id().substring("expedition_bridge:".length());
            var overrides=spec.encounters();
            if(Set.of("ceryneian_hind","shiraz_palace","infested_temple","plague_asylum","thornborn_towers").contains(name)) {
                assertEquals(Set.of(4,5),overrides.keySet());
                assertEquals(Set.of(4,5),spec.encounterBudget().keySet());
                assertTrue(spec.encounterReplacements().isEmpty());
                for(int tier:List.of(4,5))assertEquals(List.of("hostile_only"),overrides.get(tier));
            } else if(!NPC_FILTERED.contains(name)) {
                assertTrue(overrides.isEmpty(),name+" keeps its original encounters");
                assertTrue(spec.encounterReplacements().isEmpty(),name+" must not replace encounters");
            } else {
                assertEquals(Set.of(2,3,4,5),overrides.keySet(),name+" uses hostile_only at II..V only");
                for(int tier=2;tier<=5;tier++) {
                    var tokens=overrides.get(tier);
                    boolean replaces=(name.equals("merchant_campsite") && (tier==2||tier==3))
                            || (name.equals("monastery") && tier==2);
                    if(replaces)
                        assertEquals(List.of(EncounterPolicy.HOSTILE_ONLY,EncounterPolicy.HOSTILE_REPLACE),tokens,
                                name+" tier "+tier+" filters and replaces dropped NPCs");
                    else assertEquals(List.of(EncounterPolicy.HOSTILE_ONLY),tokens,name+" tier "+tier);
                }
                if(name.equals("merchant_campsite")) {
                    assertEquals(Map.of(2,List.of("minecraft:zombie"),
                                    3,List.of("minecraft:zombie","minecraft:skeleton")),spec.encounterReplacements(),
                            "camp tier II uses plain melee zombies; tier III adds the audited ranged mix");
                } else if(name.equals("monastery")) {
                    assertEquals(Map.of(2,List.of("minecraft:zombie")),spec.encounterReplacements(),
                            "monastery tier II reuses the runtime-verified zombie replacement roster");
                } else assertTrue(spec.encounterReplacements().isEmpty(),name+" has no replacement roster yet");
                // Production budgets: camp IV/V, monastery III/IV/V and pub II/III/IV/V;
                // mushroom village stays drop-only (its turtle slots sit inside pond water).
                var budgets=spec.encounterBudget();
                if(name.equals("merchant_campsite"))
                    assertEquals(Set.of(4,5),budgets.keySet(),"camp keeps the runtime-verified I..III rosters, budgets start at IV");
                else if(name.equals("greenwood_pub"))
                    assertEquals(Set.of(2,3,4,5),budgets.keySet(),"pub uses safe partial placement even at II");
                else if(name.equals("monastery"))
                    assertEquals(Set.of(3,4,5),budgets.keySet(),name+" budgets cover mixed III, elite IV and boss V");
                else if(Set.of("ceryneian_hind","shiraz_palace","infested_temple","plague_asylum","thornborn_towers").contains(name))
                    assertEquals(Set.of(4,5),budgets.keySet(),name+" large-map budgets start at elite IV and boss V");
                else assertTrue(budgets.isEmpty(),name+" has no production point budget yet");
                budgets.values().forEach(EncounterPolicy::validateBudget);
            }
        }
    }

    @Test void productionBudgetsFollowTheTierIdentityAndStayDeterministic() throws Exception {
        var loaded=load();
        var camp=loaded.entries().get("expedition_bridge:merchant_campsite");
        var monastery=loaded.entries().get("expedition_bridge:monastery");
        var pub=loaded.entries().get("expedition_bridge:greenwood_pub");
        // IV introduces elites without exceeding the caps; V reserves one staged caller before spending points on escorts.
        for(long seed=1;seed<=40;seed++) {
            var iv=EncounterBudget.select(camp.encounterBudget().get(4),seed,0,10);
            assertFalse(iv.squad().isEmpty());
            assertTrue(iv.usedBudget()<=24);
            assertTrue(iv.byRole().getOrDefault("melee",0)<=4);
            assertTrue(iv.byRole().getOrDefault("ranged",0)<=2);
            assertTrue(iv.byRole().getOrDefault("elite",0)<=2);
            var v=EncounterBudget.select(camp.encounterBudget().get(5),seed,0,10);
            assertEquals(BossEncounter.CALLER,v.squad().get(0));
            assertEquals(1,v.byRole().get("boss"));
            assertTrue(v.squad().size()>1 && v.squad().size()<=7);
        }
        for(long seed=1;seed<=40;seed++) {
            var iii=EncounterBudget.select(monastery.encounterBudget().get(3),seed,0,20);
            assertFalse(iii.squad().isEmpty());
            assertTrue(iii.byRole().getOrDefault("melee",0)<=6);
            assertTrue(iii.byRole().getOrDefault("ranged",0)<=4);
            assertTrue(iii.byRole().getOrDefault("mobile",0)<=2);
            var iv=EncounterBudget.select(monastery.encounterBudget().get(4),seed,0,20);
            assertFalse(iv.squad().isEmpty());
            assertTrue(iv.byRole().getOrDefault("melee",0)<=5);
            assertTrue(iv.byRole().getOrDefault("ranged",0)<=3);
            assertTrue(iv.byRole().getOrDefault("elite",0)<=2);
            var v=EncounterBudget.select(monastery.encounterBudget().get(5),seed,0,20);
            assertEquals(BossEncounter.CALLER,v.squad().get(0));
            assertEquals(1,v.byRole().get("boss"));
            assertTrue(v.squad().size()>1 && v.squad().size()<=7);
        }
        // 2026-12-14 pub budgets: two retained threats are a scenario, not a fixed assembly,
        // III is a mixed interior squad, IV leads with a bruiser elite, V stages one boss.
        for(long seed=1;seed<=40;seed++) {
            var iii=EncounterBudget.select(pub.encounterBudget().get(3),seed,2,18);
            assertFalse(iii.squad().isEmpty());
            assertEquals(2,iii.pointsDeducted());
            assertTrue(iii.usedBudget()<=20);
            assertTrue(iii.byRole().getOrDefault("melee",0)<=7);
            assertTrue(iii.byRole().getOrDefault("ranged",0)<=4);
            assertTrue(iii.byRole().getOrDefault("mobile",0)<=2);
            var iv=EncounterBudget.select(pub.encounterBudget().get(4),seed,2,18);
            assertFalse(iv.squad().isEmpty());
            assertEquals("elite",iv.squadRoles().get(0),"pub IV leads with the reviewed bruiser elite");
            assertTrue(iv.usedBudget()<=26);
            assertTrue(iv.byRole().getOrDefault("melee",0)<=5);
            assertTrue(iv.byRole().getOrDefault("ranged",0)<=4);
            assertTrue(iv.byRole().getOrDefault("elite",0)<=2);
            var v=EncounterBudget.select(pub.encounterBudget().get(5),seed,2,18);
            assertEquals(BossEncounter.CALLER,v.squad().get(0));
            assertEquals(1,v.byRole().get("boss"));
            assertTrue(v.squad().size()>1 && v.squad().size()<=7);
        }
        // Same seed and inputs never re-roll the production squads.
        var a=EncounterBudget.select(camp.encounterBudget().get(4),20261104L,0,10);
        assertEquals(a,EncounterBudget.select(camp.encounterBudget().get(4),20261104L,0,10));
        var b=EncounterBudget.select(monastery.encounterBudget().get(3),20261104L,0,20);
        assertEquals(b,EncounterBudget.select(monastery.encounterBudget().get(3),20261104L,0,20));
        var c=EncounterBudget.select(pub.encounterBudget().get(4),20261104L,2,18);
        assertEquals(c,EncounterBudget.select(pub.encounterBudget().get(4),20261104L,2,18));
    }

    @Test void productionMechanicPoolsReferenceTheSharedRegistryAndRespectTheTierIdentity() throws Exception {
        var registry=MechanicRegistry.read(JsonParser.parseString(java.nio.file.Files.readString(
                java.nio.file.Path.of("src/main/resources/data/expedition_bridge/expedition_dungeons/mechanics.json"))).getAsJsonObject());
        var loaded=load();
        var camp=loaded.entries().get("expedition_bridge:merchant_campsite");
        var monastery=loaded.entries().get("expedition_bridge:monastery");
        var pub=loaded.entries().get("expedition_bridge:greenwood_pub");
        assertEquals(List.of("armor","tough","frenzy"),camp.encounterBudget().get(4).mechanics(),
                "camp IV introduces easily readable stat and frenzy mechanics");
        assertEquals(List.of("armor","tough"),monastery.encounterBudget().get(3).mechanics(),
                "monastery III starts with the two readable stat mechanics");
        assertEquals(List.of("armor","tough","frenzy","guard"),monastery.encounterBudget().get(4).mechanics(),
                "monastery IV adds the first coordination pair (guard + frenzy)");
        assertEquals(List.of("armor","tough"),pub.encounterBudget().get(3).mechanics(),
                "pub III starts with the two readable stat mechanics like the monastery");
        assertEquals(List.of("armor","tough","frenzy","guard"),pub.encounterBudget().get(4).mechanics(),
                "pub IV adds coordination mechanics for the interior bouncer squad");
        for(var spec:List.of(camp,monastery,pub)) {
            var v=spec.encounterBudget().get(5);
            assertEquals("boss",v.leadRole());
            assertEquals(List.of("armor","tough","frenzy","strong"),v.mechanics());
            assertEquals(1,v.role("boss").cap());
        }
        for(var spec:loaded.entries().values())
            for(var budget:spec.encounterBudget().values()) {
                for(var id:budget.mechanics())assertNotNull(registry.def(id),spec.id()+" references unknown mechanic "+id);
                if(!budget.mechanics().isEmpty()) {
                    // A heavier plain draw keeps ordinary members common; the large-map entries
                    // deliberately raise it to five so the sparse mobile supplement still shows up.
                    int floor=budget.role("elite")==null?4:3;
                    assertTrue(budget.mechanicNoneWeight()>=floor && budget.mechanicNoneWeight()<=5,
                            spec.id()+" keeps a plain draw in the pool");
                }
            }
        // Production mechanic draws stay deterministic and capped with the real registry.
        for(long seed=1;seed<=60;seed++) {
            for(var budget:List.of(camp.encounterBudget().get(4),monastery.encounterBudget().get(3),monastery.encounterBudget().get(4),
                    pub.encounterBudget().get(3),pub.encounterBudget().get(4))) {
                var plan=EncounterBudget.select(budget,seed,0,10,"default",registry);
                assertEquals(plan,EncounterBudget.select(budget,seed,0,10,"default",registry));
                for(int i=0;i<plan.squad().size();i++) {
                    int cap=(plan.squadRoles().get(i).equals("elite")?2:1)-registry.nativeCount(plan.squad().get(i));
                    assertTrue(plan.squadMechanics().get(i).size()<=cap);
                }
            }
        }
    }

    /** 2026-12-14 ecosystem extension: per-entry respawn_roster overrides stay inside the
     * reviewed tier rosters and only reweight the effective filter set. */
    @Test void perContentRespawnRostersStayInsideTheReviewedTierRosters() throws Exception {
        var loader=getClass().getClassLoader();
        var urls=Collections.list(loader.getResources("data/expedition_bridge/expedition_dungeons"));
        assertFalse(urls.isEmpty());
        var dir=new File(urls.get(0).toURI());
        var settingsFile=new File(dir,"settings.json");
        var settings=JsonParser.parseReader(new InputStreamReader(settingsFile.toURI().toURL().openStream(),StandardCharsets.UTF_8)).getAsJsonObject();
        var roster=InstanceRespawnRoster.read(settings);
        var globalIds=new HashSet<net.minecraft.resources.ResourceLocation>();
        roster.pocketByTier().values().forEach(globalIds::addAll);
        assertFalse(globalIds.isEmpty());
        Set<String> expected=Set.of("bandit_towers","thornborn_towers","illager_fort","scorched_mines",
                "mushroom_mines","plague_asylum","coliseum","infested_temple","shiraz_palace");
        var found=new TreeSet<String>();
        for(URL url:urls) {
            var entryDir=new File(url.toURI());
            for(var file:Objects.requireNonNull(entryDir.listFiles((d,n)->n.endsWith(".json")&&!n.equals("settings.json")&&!n.equals("mechanics.json")))) {
                var json=JsonParser.parseReader(new InputStreamReader(file.toURI().toURL().openStream(),StandardCharsets.UTF_8)).getAsJsonObject();
                if(!json.has("respawn_roster"))continue;
                String name=file.getName().substring(0,file.getName().length()-5);
                found.add(name);
                var override=InstanceRespawnRoster.readContentRoster(json,roster.caps());
                assertNotNull(override);
                assertTrue(override.filter().isEmpty(),name+" content roster only reweights the global filter in this batch");
                for(var tier:override.weights().keySet()) {
                    var effective=roster.pocketByTier().get(tier);
                    assertNotNull(effective,name+" tier "+tier+" has no global filter to reweight");
                    assertEquals(effective,override.weights().get(tier).keySet(),
                            name+" tier "+tier+" must reweight the complete effective filter set");
                }
                override.weights().values().forEach(w->assertTrue(globalIds.containsAll(w.keySet())));
                var merged=roster.withContent(Map.of("expedition_bridge:"+name,override));
                for(var tier:override.weights().keySet()) {
                    int peak=override.weights().get(tier).values().stream().mapToInt(Integer::intValue).max().orElse(0);
                    assertEquals(peak,merged.maxRespawnWeight(tier,null,"expedition_bridge:"+name),name+" tier "+tier);
                }
            }
        }
        assertEquals(expected,found,"content rosters ship for the reviewed 2026-12-14 batch only");
    }

    @Test void environmentsMatchTheDocumentedModesAndDevBaseline() throws Exception {
        var loaded=load();
        for(var spec:loaded.entries().values()) {
            var name=spec.id().substring("expedition_bridge:".length());
            var e=spec.environment();
            if(spec.provider()==DungeonSpec.Provider.NATIVE) {
                assertNull(e);assertEquals(0,spec.exits());continue;
            }
            switch(name) {
                case "typhon" -> {
                    assertEquals(IslandPlan.Surface.WATER,e.surface());assertEquals(DungeonSpec.EntryMode.SHORE_DIVE,e.entryMode());
                    assertTrue(e.waterDepth()>=4&&e.waterDepth()<=64);assertFalse(e.boarding());
                }
                case "scorched_mines" -> {
                    assertEquals(IslandPlan.Surface.ROCK,e.surface());assertEquals(DungeonSpec.EntryMode.START_WELL,e.entryMode());
                }
                case "plague_asylum" -> {
                    assertEquals(IslandPlan.Surface.ROCK,e.surface());assertEquals(DungeonSpec.EntryMode.START_ROOM,e.entryMode());
                }
                case "mushroom_mines" -> assertEquals(DungeonSpec.EntryMode.START_MINE,e.entryMode());
                case "small_blimp" -> assertEquals(DungeonSpec.EntryMode.START_LADDER,e.entryMode());
                case "mechanical_nest" -> {
                    assertEquals(IslandPlan.Surface.VOID,e.surface());assertEquals(DungeonSpec.EntryMode.START_DECK,e.entryMode());
                }
                default -> {
                    assertEquals(IslandPlan.Surface.GRASS,e.surface(),name);
                    assertEquals(DungeonSpec.EntryMode.PERIMETER,e.entryMode(),name);
                }
            }
            assertEquals(96,e.firstFreeY(),name+" nominal planning surface");
            assertEquals(8,e.padding());assertEquals(6,e.rim());
            assertEquals("illager_windmill".equals(name)?24:16,e.foundationDepth(),name);
            int exits=spec.exits();
            char cls=CLASS_OF.get(name);
            assertTrue(exits>=1&&exits<=4);
            if(cls=='L'&&!name.equals("ceryneian_hind"))assertEquals(3,exits,name);
            if(cls=='X')assertEquals(4,exits,name);
            if(cls=='S')assertEquals(2,exits,name);
        }
        assertEquals(3,loaded.entries().get("expedition_bridge:illager_fort").exits(),"fort keeps three exits");
        assertEquals(2,loaded.entries().get("expedition_bridge:ceryneian_hind").exits(),"the fossil keeps two exits: one per exposed segment side");
    }
}
