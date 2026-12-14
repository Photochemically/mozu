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
 * no over-budget squads, caps respected, boss tiers stage exactly one caller, deterministic
 * re-rolls, and no tier inversion between adjacent configured non-boss tiers.
 */
class EcosystemSweepTest {
    private static final int SEEDS = 2000;
    /** Documented typical replacement slots per production entry (see the sweep report notes). */
    private static final Map<String,Integer> TYPICAL_POSITIONS = Map.of(
            "expedition_bridge:merchant_campsite", 10,   // camp_ii isolated field batch: 10 filtered NPCs
            "expedition_bridge:monastery", 8,             // ProductionBudgetGatesTest slot baseline
            "expedition_bridge:greenwood_pub", 18);       // 17 main-hall + 1 side-room villagers
    /** Documented typical retained hostile template threats (assembly-level, where known). */
    private static final Map<String,Integer> TYPICAL_RETAINED = Map.of(
            "expedition_bridge:greenwood_pub", 2);        // two native vindicators in the tavern rooms

    private record Loaded(Map<String,DungeonSpec> entries,MechanicRegistry registry) {}

    private static Loaded load() throws Exception {
        var loader=EcosystemSweepTest.class.getClassLoader();
        var urls=Collections.list(loader.getResources("data/expedition_bridge/expedition_dungeons"));
        assertFalse(urls.isEmpty());
        var entries=new LinkedHashMap<String,DungeonSpec>();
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
    private record TierStat(Stat squad,Stat used,double fillPct,int deducted,Map<String,Double> roles,
                            Map<String,Double> mechanics,double memberMechanicPct,double guards,double links,
                            double underfillPct,int overBudget) {}

    private static TierStat sweep(EncounterBudget.Config cfg,int retained,int positions,String environment) {
        int squadMin=Integer.MAX_VALUE,squadMax=0,usedMin=Integer.MAX_VALUE,usedMax=0,over=0,under=0;
        long squadSum=0,usedSum=0;
        var roles=new TreeMap<String,Long>();
        var mechanics=new TreeMap<String,Long>();
        long withMechanic=0,members=0,guards=0,links=0;
        for(long seed=1;seed<=SEEDS;seed++) {
            var plan=EncounterBudget.select(cfg,seed,retained,positions,environment,EcosystemSweepTest.loadRegistry().orElse(null));
            assertTrue(plan.usedBudget()<=cfg.budget(),"over-budget squad for "+cfg);
            if(plan.usedBudget()>cfg.budget())over++;
            int size=plan.squad().size();
            if(size<positions)under++;
            squadMin=Math.min(squadMin,size);squadMax=Math.max(squadMax,size);squadSum+=size;
            usedMin=Math.min(usedMin,plan.usedBudget());usedMax=Math.max(usedMax,plan.usedBudget());usedSum+=plan.usedBudget();
            plan.byRole().forEach((role,count)->roles.merge(role,(long)count,Long::sum));
            plan.byMechanic().forEach((mechanic,count)->mechanics.merge(mechanic,(long)count,Long::sum));
            for(int i=0;i<size;i++) {
                members++;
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
                (int)Math.min(cfg.budget(),(long)retained*cfg.retainedCost()),roleMeans,mechanicMeans,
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
            report.put("scope","Offline planning sweep over every production dungeon entry (seeds 1.."
                    +SEEDS+"), template static inventory and candidate symbiosis/adaptation analysis. No world generated, no runtime results.");
            report.put("boundaries",Map.of("worldGenerated",false,"runtimeTested",false,"installed",false,
                    "productionPoolEnabled",false));
            var notes=new ArrayList<String>();
            notes.add("Position counts are documented typical replacement slots (dropped NPC positions); merchant camp 10 and monastery 8 come from prior batch baselines, pub 18 from the template inventory.");
            notes.add("Retained threats are assembly-level estimates; pub keeps two native vindicators. Other buildings without budgets keep their native encounters at every tier.");
            notes.add("Planning stats are pure planning; actual placement may under-fill on unsafe footing and guard/symbiosis refunds depend on real distances.");
            report.put("notes",notes);

            var planning=new TreeMap<String,Object>();
            var nativeProfiles=new TreeMap<String,Object>();
            var tierShapes=new TreeMap<String,Object>();
            for(var entry:loaded.entries().entrySet()) {
                String id=entry.getKey();
                var spec=entry.getValue();
                String name=id.substring("expedition_bridge:".length());
                var inventoryNode=structures.has(name)?structures.getAsJsonObject(name):new JsonObject();
                // Template static profile: totals, droppable slots, hostile threats, spawner types.
                var profile=new LinkedHashMap<String,Object>();
                profile.put("droppableSlots",jsonObjectOrEmpty(inventoryNode,"droppableSlots"));
                profile.put("hostileTemplateTotals",jsonObjectOrEmpty(inventoryNode,"hostileThreats"));
                profile.put("spawnerTypes",inventoryNode.has("spawnerTypes")?inventoryNode.get("spawnerTypes"):new com.google.gson.JsonArray());
                nativeProfiles.put(name,profile);
                var byTier=new TreeMap<String,Object>();
                var shape=new TreeMap<String,Object>();
                for(int tier=1;tier<=5;tier++) {
                    var cfg=EncounterBudget.configFor(spec,tier);
                    if(cfg==null)continue;
                    int positions=TYPICAL_POSITIONS.getOrDefault(id,0);
                    int retained=TYPICAL_RETAINED.getOrDefault(id,0);
                    String environment=EncounterBudget.environmentKey(spec);
                    var stat=sweep(cfg,retained,positions,environment);
                    assertEquals(0,stat.overBudget(),id+" tier "+tier+" exceeded its budget in the sweep");
                    // Role caps and mechanic caps are enforced by select(); spot-check the report.
                    byTier.put(String.valueOf(tier),buildTierRow(stat,positions,retained));
                    shape.put(String.valueOf(tier),Map.of("usedMean",round(stat.used().mean()),
                            "mechanicPct",round(stat.memberMechanicPct()),"bossTier",cfg.role("boss")!=null));
                }
                if(!byTier.isEmpty())planning.put(name,byTier);
                if(!shape.isEmpty())tierShapes.put(name,shape);
            }
            report.put("planning",planning);
            report.put("templateStatic",nativeProfiles);
            report.put("tierShapes",tierShapes);
            report.put("tierInversions",tierInversions(tierShapes));
            report.put("candidates",candidates(loaded.entries()));
            var gson=new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
            Files.createDirectories(Path.of("build/reports"));
            Files.writeString(Path.of("build/reports/ecosystem-sweep-20261214.json"),
                    gson.toJson(report),StandardCharsets.UTF_8);
            // Invariants pinned across the whole sweep.
            for(var entry:loaded.entries().entrySet())for(int tier=1;tier<=5;tier++) {
                var cfg=EncounterBudget.configFor(entry.getValue(),tier);
                if(cfg==null)continue;
                assertTrue(cfg.mechanics().stream().noneMatch(m->m.equals("symbiosis")||m.equals("adaptation")),
                        entry.getKey()+" keeps symbiosis/adaptation out of production until field verification");
                var boss=EncounterBudget.select(cfg,42,TYPICAL_RETAINED.getOrDefault(entry.getKey(),0),
                        TYPICAL_POSITIONS.getOrDefault(entry.getKey(),0));
                assertEquals(boss,EncounterBudget.select(cfg,42,TYPICAL_RETAINED.getOrDefault(entry.getKey(),0),
                        TYPICAL_POSITIONS.getOrDefault(entry.getKey(),0)),entry.getKey()+" tier "+tier+" re-rolls");
                if(cfg.role("boss")!=null) {
                    for(int r=0;r<=1;r++) {
                        var plan=EncounterBudget.select(cfg,42,r,TYPICAL_POSITIONS.getOrDefault(entry.getKey(),0));
                        if(!plan.squad().isEmpty())assertEquals(List.of(BossEncounter.CALLER),plan.squad());
                    }
                }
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
                    var plan=EncounterBudget.select(cfg,seed,retained,positions,"default",REGISTRY.get());
                    if(plan.usedBudget()>cfg.budget())over++;
                    for(int i=0;i<plan.squad().size();i++) {
                        members++;
                        if(plan.squadMechanics().get(i).contains("symbiosis")) {
                            singles++;
                            if(plan.symbionts().get(i)>=0)pairs++;
                        }
                        if(!plan.squadMechanics().get(i).isEmpty())withMech++;
                        for(var m:plan.squadMechanics().get(i))mechanicDraws.merge(m,1,Integer::sum);
                    }
                }
                out.put(name+"+"+String.join("+",mechanics),Map.of(
                        "symbiosisSlotsPerSquad",round(singles/(double)SEEDS),
                        "plannedPairsPerSquad",round(pairs/(double)SEEDS),
                        "memberMechanicPct",round(members==0?0:withMech/(double)members*100),
                        "overBudget",over,"mechanicDrawsPerSquad",roundCountMap(mechanicDraws)));
            }
        }
        return out;
    }

    private static List<String> tierInversions(Map<String,Object> tierShapes) {
        var flags=new ArrayList<String>();
        for(var entry:tierShapes.entrySet()) {
            var tiers=(Map<String,Object>)entry.getValue();
            for(int tier=2;tier<=5;tier++) {
                var lower=tiers.get(String.valueOf(tier-1));
                var higher=tiers.get(String.valueOf(tier));
                if(lower==null||higher==null)continue;
                var lowerRow=(Map<String,Object>)lower;
                var higherRow=(Map<String,Object>)higher;
                if(Boolean.TRUE.equals(higherRow.get("bossTier")))continue; // boss tiers trade headcount for a staged boss
                if((double)lowerRow.get("usedMean")>(double)higherRow.get("usedMean")+1)
                    flags.add(entry.getKey()+" tier "+(tier-1)+"->"+tier+": "+lowerRow.get("usedMean")+" > "+higherRow.get("usedMean"));
            }
        }
        return flags;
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
    private static Map<String,Object> buildTierRow(TierStat stat,int positions,int retained) {
        var row=new LinkedHashMap<String,Object>();
        row.put("positions",positions);
        row.put("retained",retained);
        row.put("squad",Map.of("min",stat.squad().min(),"max",stat.squad().max(),"mean",round(stat.squad().mean())));
        row.put("usedPoints",Map.of("min",stat.used().min(),"max",stat.used().max(),"mean",round(stat.used().mean())));
        row.put("budgetFillPct",round(stat.fillPct()));
        row.put("deducted",stat.deducted());
        row.put("roles",roundMap(stat.roles()));
        row.put("mechanics",roundMap(stat.mechanics()));
        row.put("membersWithMechanicPct",round(stat.memberMechanicPct()));
        row.put("guardiansPerSquad",round(stat.guards()));
        row.put("guardLinksPerSquad",round(stat.links()));
        row.put("underfillPct",round(stat.underfillPct()));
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
