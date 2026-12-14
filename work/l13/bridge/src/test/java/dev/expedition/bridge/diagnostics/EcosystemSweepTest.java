package dev.expedition.bridge.diagnostics;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.expedition.bridge.content.DungeonSpecJson;
import dev.expedition.bridge.domain.*;
import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * 2026-12-14 ecosystem extension: quantified offline sweep over every production dungeon entry.
 *
 * <p>Layers are kept strictly separate (DUNGEON_MONSTER_ECOSYSTEM.md, FORMAL_TIERS.md):
 * <ul>
 *   <li><b>planning</b>: deterministic {@link EncounterBudget#select} results for the configured
 *       tiers across seeds 1..2000 — squad sizes, point usage, role mix, mechanic rates,
 *       guardian links, under-fills and refundable pairings;</li>
 *   <li><b>template static analysis</b>: the committed template inventory
 *       ({@code ../audit/ecosystem-template-inventory-20261214.json}) — per-template entity
 *       totals, droppable NPC slots and hostile threats, plus spawner types;</li>
 *   <li><b>runtime generation</b>: out of scope here; only the isolated field batches can
 *       confirm real placement, assembly composition and natural respawn behavior.</li>
 * </ul>
 * The sweep writes {@code build/reports/ecosystem-sweep-20261214.json} and pins invariants:
 * no over-budget squads, affordable bosses with available slots, deterministic re-rolls
 * and no major drop in mean points between comparable budget tiers. No placement is simulated.
 */
class EcosystemSweepTest {
    private static final int SEEDS = 2000;
    /** Planning scenario replacement slots per production entry (see the sweep report notes). */
    private static final Map<String,Integer> SCENARIO_POSITIONS = Map.of(
            "expedition_bridge:ceryneian_hind", 12,
            "expedition_bridge:shiraz_palace", 16,
            "expedition_bridge:infested_temple", 16,
            "expedition_bridge:plague_asylum", 16,
            "expedition_bridge:thornborn_towers", 16,
            "expedition_bridge:merchant_campsite", 10,   // camp_ii isolated field batch: 10 filtered NPCs
            "expedition_bridge:monastery", 8,             // ProductionBudgetGatesTest slot baseline
            "expedition_bridge:greenwood_pub", 18);       // 17 main-hall + 1 side-room villagers
    /** Held constant for comparison, never inferred from a sum of optional templates. */
    private static final Map<String,Integer> SCENARIO_RETAINED = Map.of(
            "expedition_bridge:greenwood_pub", 2);        // illustrative only, see pubScenarios

    private record Loaded(Map<String,DungeonSpec> entries,MechanicRegistry registry) {}

    private static Loaded load() throws Exception {
        var loader=EcosystemSweepTest.class.getClassLoader();
        var urls=Collections.list(loader.getResources("data/expedition_bridge/expedition_dungeons"));
        assertFalse(urls.isEmpty());
        var entries=new TreeMap<String,DungeonSpec>();
        JsonObject mechanics=null;
        for(URL url:urls) {
            var dir=new File(url.toURI());
            for(var file:Objects.requireNonNull(dir.listFiles((d,n)->n.endsWith(".json")))) {
                try(var reader=new InputStreamReader(file.toURI().toURL().openStream(),StandardCharsets.UTF_8)) {
                    var json=JsonParser.parseReader(reader).getAsJsonObject();
                    if(file.getName().equals("settings.json")||file.getName().equals("mechanics.json")) {
                        if(file.getName().equals("mechanics.json"))mechanics=json;
                        continue;
                    }
                    var id="expedition_bridge:"+file.getName().substring(0,file.getName().length()-5);
                    entries.put(id,DungeonSpecJson.read(id,json));
                }
            }
        }
        return new Loaded(entries,mechanics==null?MechanicRegistry.EMPTY:MechanicRegistry.read(mechanics));
    }

    private static JsonObject inventory() throws Exception {
        var path=Path.of(System.getProperty("user.dir","."),"..","audit","ecosystem-template-inventory-20261214.json").normalize();
        assertTrue(Files.exists(path),"missing committed template inventory at "+path);
        return JsonParser.parseString(Files.readString(path,StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private record Stat(int min,int max,double mean) {}
    private record TierStat(Stat squad,Stat used,double fillPct,int deducted,Map<String,Double> roles,Map<String,Long> mobileEntities,
                            Map<String,Double> mechanics,double memberMechanicPct,double guards,double links,
                            double unspentPct,int overBudget) {}

    private static TierStat sweep(EncounterBudget.Config cfg,int retained,int positions,String environment) {
        int squadMin=Integer.MAX_VALUE,squadMax=0,usedMin=Integer.MAX_VALUE,usedMax=0,over=0,under=0;
        long squadSum=0,usedSum=0;
        var roles=new TreeMap<String,Long>();
        var mobileEntities=new TreeMap<String,Long>();
        var mechanics=new TreeMap<String,Long>();
        long withMechanic=0,members=0,guards=0,links=0;
        for(long seed=1;seed<=SEEDS;seed++) {
            var plan=EncounterBudget.select(cfg,seed,retained,positions,environment,EcosystemSweepTest.loadRegistry().orElse(null));
            assertTrue(plan.usedBudget()<=cfg.budget(),"over-budget squad for "+cfg);
            if(plan.usedBudget()>cfg.budget())over++;
            int size=plan.squad().size();
            if(plan.usedBudget()<cfg.budget())under++;
            assertTrue(size<=positions);
            plan.byRole().forEach((role,count)->assertTrue(count<=cfg.role(role).cap()));
            if(cfg.role("boss")!=null && positions>0 && cfg.budget()-plan.pointsDeducted()>=cfg.role("boss").cost()) {
                assertEquals(BossEncounter.CALLER,plan.squad().get(0));
                assertEquals(1,plan.byRole().get("boss"));
                assertTrue(plan.squadMechanics().get(0).isEmpty());
                assertEquals(-1,plan.guards().get(0));
                assertTrue(size<=(cfg.sizeBonus()==6?12:cfg.sizeBonus()==10?15:7));
            }
            squadMin=Math.min(squadMin,size);squadMax=Math.max(squadMax,size);squadSum+=size;
            usedMin=Math.min(usedMin,plan.usedBudget());usedMax=Math.max(usedMax,plan.usedBudget());usedSum+=plan.usedBudget();
            plan.byRole().forEach((role,count)->roles.merge(role,(long)count,Long::sum));
            plan.byMechanic().forEach((mechanic,count)->mechanics.merge(mechanic,(long)count,Long::sum));
            for(int i=0;i<size;i++) {
                if(plan.squadRoles().get(i).equals("mobile"))mobileEntities.merge(plan.squad().get(i),1L,Long::sum);
                members++;
                int slots=plan.squadMechanics().get(i).size()+plan.registry().nativeCount(plan.squad().get(i));
                if(plan.guards().get(i)>=0)slots++;
                assertTrue(slots<=MechanicRegistry.MAX_ACTIVE);
                if(!plan.squadMechanics().get(i).isEmpty())withMechanic++;
                if(plan.squadMechanics().get(i).contains("guard"))guards++;
            }
            for(int g:plan.guards())if(g>=0)links++;
        }
        var roleMeans=new TreeMap<String,Double>();
        roles.forEach((role,count)->roleMeans.put(role,count/(double)SEEDS));
        var mechanicMeans=new TreeMap<String,Double>();
        mechanics.forEach((mechanic,count)->mechanicMeans.put(mechanic,count/(double)SEEDS));
        return new TierStat(new Stat(squadMin,squadMax,squadSum/(double)SEEDS),
                new Stat(usedMin,usedMax,usedSum/(double)SEEDS),usedSum/(double)(SEEDS*(long)cfg.budget())*100,
                (int)Math.min(cfg.budget(),(long)retained*cfg.retainedCost()),roleMeans,mobileEntities,mechanicMeans,
                members==0?0:withMechanic/(double)members*100,guards/(double)SEEDS,links/(double)SEEDS,
                under/(double)SEEDS*100,over);
    }

    /** Registry held per invocation; the static sweep reports it through the helper below. */
    private static final ThreadLocal<MechanicRegistry> REGISTRY = new ThreadLocal<>();
    private static java.util.Optional<MechanicRegistry> loadRegistry() { return java.util.Optional.ofNullable(REGISTRY.get()); }

    @Test void productionEcosystemSweepStaysInsideEveryBudgetAndWritesTheReport() throws Exception {
        var loaded=load();
        REGISTRY.set(loaded.registry());
        try {
            var inv=inventory();
            var structures=inv.getAsJsonObject("structures");
            var report=new LinkedHashMap<String,Object>();
            report.put("date","2026-12-14");
            report.put("schema",2);
            report.put("scope","Offline planning sweep over every production dungeon entry (seeds 1.."
                    +SEEDS+"), template static inventory and candidate symbiosis/adaptation analysis. No world generated, no runtime results.");
            report.put("boundaries",Map.of("worldGenerated",false,"runtimeTested",false,"installed",false,
                    "productionPoolEnabled",false));
            var notes=new ArrayList<String>();
            notes.add("Planning scenarios only: camp 10, monastery 8, pub 18, hind 12, palace/infested/plague/thornborn 16 candidate positions. Positions are neither unique nor guaranteed safe.");
            notes.add("Pub baseline uses two simulated retained enemies. Optional rooms can change this. See pubScenarios for thresholds. Spawners are separate.");
            notes.add("Only adjacent non-boss budgets are compared for mean point drops greater than one. No gameplay difficulty verdict.");
            notes.add("budget is the opening ceiling after reserving wave costs. Reinforcement admission depends on actual player kills and safe positions.");
            notes.add("Planning stats are pure planning; actual placement may under-fill on unsafe footing and guard/symbiosis refunds depend on real distances.");
            report.put("notes",notes);

            var planning=new TreeMap<String,Object>();
            var nativeProfiles=new TreeMap<String,Object>();
            var tierShapes=new TreeMap<String,Map<Integer,Shape>>();
            var comparisons=new TreeMap<String,Map<String,String>>();
            var flags=new ArrayList<String>();
            for(var entry:loaded.entries().entrySet()) {
                String id=entry.getKey();
                var spec=entry.getValue();
                String name=id.substring("expedition_bridge:".length());
                var folder=spec.target().substring(spec.target().indexOf(':')+1);
                var inventoryNode=structures.has(folder)?structures.getAsJsonObject(folder):new JsonObject();
                if(spec.provider()==DungeonSpec.Provider.WDA)assertTrue(structures.has(folder),spec.target());
                // Template static profile: totals, droppable slots, hostile threats, spawner types.
                var profile=new LinkedHashMap<String,Object>();
                profile.put("droppableSlots",jsonObjectOrEmpty(inventoryNode,"droppableSlots"));
                profile.put("hostileTemplateTotals",jsonObjectOrEmpty(inventoryNode,"hostileThreats"));
                profile.put("spawnerTypes",inventoryNode.has("spawnerTypes")?inventoryNode.get("spawnerTypes"):new com.google.gson.JsonArray());
                nativeProfiles.put(name,profile);
                var byTier=new TreeMap<String,Object>();
                var shape=new TreeMap<Integer,Shape>();
                for(int tier=1;tier<=5;tier++) {
                    var cfg=EncounterBudget.configFor(spec,tier);
                    if(cfg==null)continue;
                    int positions=SCENARIO_POSITIONS.getOrDefault(id,0);
                    assertTrue(positions>0,"Missing placement scenario for "+id);
                    int retained=SCENARIO_RETAINED.getOrDefault(id,0);
                    String environment=EncounterBudget.environmentKey(spec);
                    var stat=sweep(cfg,retained,positions,environment);
                    assertEquals(0,stat.overBudget(),id+" tier "+tier+" exceeded its budget in the sweep");
                    if(tier>=3)assertTrue(stat.fillPct()>90,id+" tier "+tier+" spends too little of its budget");
                    if(tier==5)assertTrue(stat.squad().mean()>=4,id+" needs more than a lone boss on average");
                    if(cfg.sizeBonus()>=6 && tier>=4) {
                        int ordinary=cfg.sizeBonus()==6?8:11;
                        int minimum=ordinary+2+(tier==5?1:0);
                        assertTrue(stat.squad().min()>=minimum && stat.squad().max()<=minimum+1);
                        assertEquals(2.0,stat.roles().get("elite"));
                    }
                    if(Set.of("infested_temple","plague_asylum","thornborn_towers").contains(folder)) {
                        int mobile=folder.equals("infested_temple")?2:1;
                        assertEquals(mobile,Collections.frequency(cfg.openingRoles(),"mobile"));
                        assertTrue(stat.roles().get("mobile")>=mobile);
                        if(folder.equals("thornborn_towers"))assertTrue(stat.roles().get("ranged")>=4);
                        if(folder.equals("plague_asylum")) {
                            long cave=stat.mobileEntities().get("minecraft:cave_spider");
                            long spider=stat.mobileEntities().get("minecraft:spider");
                            assertTrue(cave>1.7*spider && cave<2.3*spider,"asylum tickets must favor cave spiders 2:1");
                        }
                    }
                    var row=buildTierRow(stat,positions,retained,cfg.budget());
                    row.put("battlePoints",cfg.battlePoints());
                    row.put("sizeBonus",cfg.sizeBonus());
                    row.put("reinforcementWaves",cfg.reinforcementWaves());
                    row.put("reservedPoints",cfg.reservePoints());
                    assertTrue(cfg.reinforcementWaves()<=EncounterScale.maxWaves(tier));
                    assertTrue(stat.used().max()+cfg.reservePoints()<=cfg.battlePoints());
                    byTier.put(String.valueOf(tier),row);
                    shape.put(tier,new Shape(round(stat.used().mean()),round(stat.memberMechanicPct()),cfg.role("boss")!=null));
                }
                var coverage=new TreeMap<String,String>();
                for(int tier=2;tier<=5;tier++) {
                    String step=(tier-1)+"->"+tier;
                    String status=compare(shape.get(tier-1),shape.get(tier));
                    coverage.put(step,status);
                    if("point_drop".equals(status))flags.add(name+" "+step);
                }
                comparisons.put(name,coverage);
                if(!byTier.isEmpty())planning.put(name,byTier);
                if(!shape.isEmpty())tierShapes.put(name,shape);
            }
            report.put("planning",planning);
            report.put("templateStatic",nativeProfiles);
            report.put("tierShapes",tierShapes);
            report.put("adjacentTierCoverage",comparisons);
            var totals=new TreeMap<String,Integer>();
            comparisons.values().forEach(row->row.values().forEach(status->totals.merge(status,1,Integer::sum)));
            assertEquals(4*comparisons.size(),totals.values().stream().mapToInt(Integer::intValue).sum());
            report.put("adjacentCoverageCounts",totals);
            report.put("comparableMeanPointDrops",flags);
            report.put("pubScenarios",pubScenarios());
            report.put("candidates",candidates(loaded.entries()));
            var gson=new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
            Files.createDirectories(Path.of("build/reports"));
            Files.writeString(Path.of("build/reports/ecosystem-sweep-20261214.json"),
                    gson.toJson(report),StandardCharsets.UTF_8);
            assertTrue(flags.isEmpty(),()->"Mean points dropped by more than one: "+flags);
            // Invariants pinned across the whole sweep.
            for(var entry:loaded.entries().entrySet())for(int tier=1;tier<=5;tier++) {
                var cfg=EncounterBudget.configFor(entry.getValue(),tier);
                if(cfg==null)continue;
                assertTrue(cfg.mechanics().stream().noneMatch(m->m.equals("symbiosis")||m.equals("adaptation")),
                        entry.getKey()+" keeps symbiosis/adaptation out of production until field verification");
                int kept=SCENARIO_RETAINED.getOrDefault(entry.getKey(),0);
                int slots=SCENARIO_POSITIONS.get(entry.getKey());
                String env=EncounterBudget.environmentKey(entry.getValue());
                assertEquals(EncounterBudget.select(cfg,42,kept,slots,env,loaded.registry()),
                        EncounterBudget.select(cfg,42,kept,slots,env,loaded.registry()),entry.getKey()+" tier "+tier+" re-rolls");
            }
        } finally {
            REGISTRY.remove();
        }
    }

    /** Offline candidate analysis for symbiosis and adaptation, kept out of production configs. */
    private static Map<String,Object> candidates(Map<String,DungeonSpec> entries) {
        var out=new TreeMap<String,Object>();
        var pub=entries.get("expedition_bridge:greenwood_pub");
        var monastery=entries.get("expedition_bridge:monastery");
        for(var sample:List.of(Map.entry("pub_iii",pub.encounterBudget().get(3)),
                Map.entry("monastery_iii",monastery.encounterBudget().get(3)))) {
            var name=sample.getKey();
            var base=sample.getValue();
            for(var mechanics:List.of(List.of("armor","tough","symbiosis"),List.of("armor","tough","adaptation"),
                    List.of("armor","tough","symbiosis","adaptation"))) {
                var cfg=new EncounterBudget.Config(base.budget(),base.roles(),base.retainedCost(),base.leadRole(),
                        mechanics,base.mechanicNoneWeight());
                int retained=name.startsWith("pub")?2:0;
                int positions=name.startsWith("pub")?18:8;
                int pairs=0,singles=0,members=0,withMech=0,over=0;
                var mechanicDraws=new TreeMap<String,Integer>();
                for(long seed=1;seed<=SEEDS;seed++) {
                    var plan=EncounterBudget.select(cfg,seed,retained,positions,
                            EncounterBudget.environmentKey(name.startsWith("pub")?pub:monastery),REGISTRY.get());
                    if(plan.usedBudget()>cfg.budget())over++;
                    for(int i=0;i<plan.squad().size();i++) {
                        members++;
                        if(plan.squadMechanics().get(i).contains("symbiosis")) {
                            singles++;
                            int partner=plan.symbionts().get(i);
                            assertTrue(partner>=0 && partner!=i);
                            assertEquals(i,plan.symbionts().get(partner));
                            if(i<partner)pairs++;
                        }
                        if(!plan.squadMechanics().get(i).isEmpty())withMech++;
                        for(var m:plan.squadMechanics().get(i))mechanicDraws.merge(m,1,Integer::sum);
                    }
                }
                assertEquals(singles,pairs*2);
                assertEquals(0,over);
                out.put(name+"+"+String.join("+",mechanics),Map.of(
                        "pairedEndpoints",singles,"plannedPairs",pairs,
                        "symbiosisSlotsPerSquad",round(singles/(double)SEEDS),
                        "plannedPairsPerSquad",pairs/(double)SEEDS,
                        "memberMechanicPct",round(members==0?0:withMech/(double)members*100),
                        "overBudget",over,"mechanicDrawsPerSquad",roundCountMap(mechanicDraws)));
            }
        }
        return out;
    }

    private record Shape(double usedMean,double mechanicPct,boolean bossTier) {}
    private static String compare(Shape lower,Shape higher) {
        if(lower==null || higher==null)return "missing_budget";
        if(lower.bossTier() || higher.bossTier())return "boss_transition";
        return lower.usedMean()>higher.usedMean()+1 ? "point_drop":"compared_points";
    }

    @Test void originalPubCandidateCountsPairsOnceEvenAfterTuningProduction() throws Exception {
        var loaded=load();
        var spec=loaded.entries().get("expedition_bridge:greenwood_pub");
        var control=new EncounterBudget.Config(14,spec.encounterBudget().get(3).roles(),1,null,
                List.of("armor","tough","symbiosis"),6);
        int endpoints=0,pairs=0;
        for(int seed=1;seed<=SEEDS;seed++) {
            var p=EncounterBudget.select(control,seed,2,18,EncounterBudget.environmentKey(spec),loaded.registry());
            for(int i=0;i<p.symbionts().size();i++) {
                if(p.symbionts().get(i)>=0)endpoints++;
                if(i<p.symbionts().get(i))pairs++;
            }
        }
        assertEquals(318,endpoints);
        assertEquals(159,pairs);
    }

    @Test void coverageDistinguishesIncomparableTiersFromActualDrops() {
        var lower=new Shape(10,30,false);
        assertEquals("missing_budget",compare(null,lower));
        assertEquals("boss_transition",compare(lower,new Shape(5,0,true)));
        assertEquals("point_drop",compare(lower,new Shape(8,40,false)));
        assertEquals("compared_points",compare(lower,new Shape(10,50,false)));
    }

    private static Map<String,Object> pubScenarios() {
        var rows=new TreeMap<String,Object>();
        for(var gate:AcceptanceFixtures.all())if(gate.id().startsWith("pub_")) {
            var spec=gate.choice().content();
            var cfg=spec.encounterBudget().get(gate.choice().tier());
            var cases=new TreeMap<Integer,Object>();
            for(int kept=0;kept<=5;kept++) {
                var p=EncounterBudget.select(cfg,gate.defaultSeed(),kept,17,EncounterBudget.environmentKey(spec),
                        gate.choice().snapshot());
                cases.put(kept,Map.of("points",p.usedBudget(),"roles",p.byRole(),"mechanics",p.byMechanic(),
                        "remaining",cfg.budget()-p.usedBudget()));
            }
            rows.put(gate.id(),Map.of("seed",gate.defaultSeed(),"slots",17,"byRetainedThreats",cases));
        }
        return rows;
    }

    @Test void templateInventoryMatchesAllCatalogSpawnersIncludingPub() throws Exception {
        var structures=inventory().getAsJsonObject("structures");
        var catalog=JsonParser.parseString(Files.readString(Path.of("../audit/content-catalog-audit.json")))
                .getAsJsonObject().getAsJsonArray("structures");
        var ids=new HashSet<String>();
        for(var raw:catalog) {
            var entry=raw.getAsJsonObject();
            var id=entry.get("id").getAsString();
            if(!id.startsWith("dungeons_arise:"))continue;
            var node=structures.getAsJsonObject(id.substring("dungeons_arise:".length()));
            assertNotNull(node,id);
            assertEquals(entry.get("spawnerTypes"),node.get("spawnerTypes"),id);
            if(!node.getAsJsonArray("spawnerTypes").isEmpty())ids.add(id);
        }
        assertEquals(27,ids.size());
        assertTrue(ids.contains("dungeons_arise:greenwood_pub"));
        assertEquals(17,load().entries().values().stream().filter(spec->ids.contains(spec.target())).count());
    }

    private static Map<String,Double> roundMap(Map<String,? extends Number> in) {
        var out=new TreeMap<String,Double>();
        in.forEach((k,v)->out.put(k,round(v.doubleValue())));
        return out;
    }

    private static Map<String,Object> roundCountMap(Map<String,Integer> in) {
        var out=new TreeMap<String,Object>();
        in.forEach((k,v)->out.put(k,round(v/(double)SEEDS)));
        return out;
    }

    /** One tier row; LinkedHashMap because the row exceeds the ten-pair Map.of limit. */
    private static Map<String,Object> buildTierRow(TierStat stat,int positions,int retained,int budget) {
        var row=new LinkedHashMap<String,Object>();
        row.put("budget",budget);
        row.put("positions",positions);
        row.put("retained",retained);
        row.put("squad",Map.of("min",stat.squad().min(),"max",stat.squad().max(),"mean",round(stat.squad().mean())));
        row.put("usedPoints",Map.of("min",stat.used().min(),"max",stat.used().max(),"mean",round(stat.used().mean())));
        row.put("budgetFillPct",round(stat.fillPct()));
        row.put("deducted",stat.deducted());
        row.put("roles",roundMap(stat.roles()));
        if(!stat.mobileEntities().isEmpty())row.put("mobileEntityTotals",stat.mobileEntities());
        row.put("mechanics",roundMap(stat.mechanics()));
        row.put("membersWithMechanicPct",round(stat.memberMechanicPct()));
        row.put("guardiansPerSquad",round(stat.guards()));
        row.put("guardLinksPerSquad",round(stat.links()));
        row.put("plansWithUnspentPointsPct",round(stat.unspentPct()));
        row.put("plannedSlotUsePct",round(100.0*stat.squad().mean()/positions));
        row.put("placementLoss","unmeasured");
        row.put("overBudget",stat.overBudget());
        return row;
    }

    private static double round(double v){return Math.round(v*100.0)/100.0;}

    private static Object jsonObjectOrEmpty(JsonObject node,String key) {
        if(node==null || !node.has(key))return Map.of();
        var out=new TreeMap<String,Integer>();
        node.getAsJsonObject(key).entrySet().forEach(e->out.put(e.getKey(),e.getValue().getAsInt()));
        return out;
    }
}
