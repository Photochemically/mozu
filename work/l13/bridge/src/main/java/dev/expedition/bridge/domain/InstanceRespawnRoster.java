package dev.expedition.bridge.domain;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;
import java.util.*;

/**
 * Configuration-driven roster for natural respawns inside bridged expedition pockets and
 * in limbo. Only {@code MobSpawnType.NATURAL} spawns consult this roster; spawner, structure
 * and command spawns stay untouched by design.
 *
 * <p>Layers, applied in order by the placement guard:
 * <ol>
 *   <li>Filtering: an explicit tier roster (or a door override) is the allow-list. Missing
 *       scopes do not filter; an explicit empty roster disables natural spawns for that scope.</li>
 *   <li>Relative weights: {@code pocket_weights_by_tier} gives each allowed entity a weight;
 *       divide by the live biome draw weight before normalizing. No target means native pacing.</li>
 *   <li>Concurrency caps: {@code respawn_cap} bounds loaded living enemies inside one
 *       instance. Caps are per pocket, so two players never double the population.</li>
 * </ol>
 *
 * <p>{@code by_door} overrides apply per field (filter/weights/cap) for the exclusive ember and
 * echo doors and fall back to the plain tiers for anything not overridden. {@code by_content}
 * overrides are even more specific: a dungeon entry may declare its own per-tier weights,
 * filters or caps through the optional {@code respawn_roster} section of its catalog JSON
 * (2026-12-14 ecosystem extension). Content filters and individual caps take priority.
 * Explicit door weights beat a map's weight-only profile. A paired map filter and weights
 * stay together. Synthesize and validate each effective combination once at reload.</p>
 */
public final class InstanceRespawnRoster {
    public static final ResourceLocation MONOLITH = ResourceLocation.parse("dimdoors:monolith");
    /** Per-instance concurrency limits for loaded enemies inside one pocket. */
    public record Caps(int maxPerInstance,Map<Integer,Integer> perTier,Map<ResourceLocation,Integer> perEntity,int maxSummons) {
        public Caps(int maxPerInstance,Map<Integer,Integer> perTier,Map<ResourceLocation,Integer> perEntity) {
            this(maxPerInstance,perTier,perEntity,4);
        }
        public Caps {
            if(maxSummons<1)throw new IllegalArgumentException("Summon limit must be positive");
            if(maxPerInstance<1)throw new IllegalArgumentException("Respawn cap needs a positive instance limit");
            perTier=Map.copyOf(perTier);
            perEntity=Map.copyOf(perEntity);
            if(perTier.entrySet().stream().anyMatch(e->e.getKey()<0 || e.getKey()>5 || e.getValue()<1))
                throw new IllegalArgumentException("Invalid per-tier respawn cap");
            if(perEntity.values().stream().anyMatch(v->v<1))throw new IllegalArgumentException("Invalid per-entity respawn cap");
        }
        public int tierLimit(int tier){return perTier.getOrDefault(tier,maxPerInstance);}
        public int entityLimit(ResourceLocation type){return perEntity.getOrDefault(type,0);}
    }
    private final Map<Integer,Set<ResourceLocation>> pocketByTier;
    private final Map<Integer,Map<ResourceLocation,Integer>> pocketWeightsByTier;
    private final Caps caps;
    private final Map<String,DoorRoster> byDoor;
    private final Map<String,DoorRoster> byContent;
    private final Set<ResourceLocation> limbo;
    private final boolean limboConfigured;

    // Keep sparse JSON fields separate from the public, fully inherited caps. In particular
    // a map changing only max_summons must not reset a door's per-tier or entity limits.
    public record CapPatch(Integer max,Map<Integer,Integer> tiers,Map<ResourceLocation,Integer> types,Integer summons) {
        public CapPatch {tiers=Map.copyOf(tiers);types=Map.copyOf(types);}
        Caps apply(Caps base) {
            var perTier=new HashMap<>(base.perTier());
            perTier.putAll(tiers);
            var perEntity=new HashMap<>(base.perEntity());
            perEntity.putAll(types);
            return new Caps(max==null?base.maxPerInstance():max,perTier,perEntity,
                    summons==null?base.maxSummons():summons);
        }
    }

    public record DoorRoster(Map<Integer,Set<ResourceLocation>> filter,Map<Integer,Map<ResourceLocation,Integer>> weights,
                             Caps caps,CapPatch patch) {
        public DoorRoster(Map<Integer,Set<ResourceLocation>> filter,Map<Integer,Map<ResourceLocation,Integer>> weights,Caps caps) {
            this(filter,weights,caps,caps==null?null:new CapPatch(caps.maxPerInstance(),caps.perTier(),caps.perEntity(),caps.maxSummons()));
        }
    }

    /** Immutable runtime policy, shared by admission, census and the watch's start snapshot. */
    public record Effective(Set<ResourceLocation> filter,Map<ResourceLocation,Integer> weights,Caps caps,
                            String filterSource,String weightSource,String totalCapSource,String summonCapSource,
                            Map<ResourceLocation,String> typeCapSources) {
        public boolean usesContent() {
            return "content".equals(filterSource)||"content".equals(weightSource)||"content".equals(totalCapSource)
                    ||"content".equals(summonCapSource)||typeCapSources.containsValue("content");
        }
        public void describe(JsonObject result,String content) {
            result.addProperty("contentId",content);
            result.addProperty("contentOverride",usesContent()?content:null);
            result.addProperty("filterSource",filterSource);
            result.addProperty("weightSource",weightSource);
            result.addProperty("totalCapSource",totalCapSource);
            result.addProperty("summonCapSource",summonCapSource);
            var sources=new JsonObject();
            typeCapSources.forEach((type,source)->sources.addProperty(type.toString(),source));
            result.add("typeCapSources",sources);
        }
    }
    private final Map<String,Map<String,List<Effective>>> resolved;

    public InstanceRespawnRoster(Map<Integer,Set<ResourceLocation>> pocketByTier,Set<ResourceLocation> limbo) {
        this(pocketByTier,Map.of(),new Caps(16,Map.of(),Map.of()),Map.of(),limbo,true);
    }

    public InstanceRespawnRoster(Map<Integer,Set<ResourceLocation>> pocketByTier,Map<Integer,Map<ResourceLocation,Integer>> weights,
                                 Caps caps,Map<String,DoorRoster> byDoor,Set<ResourceLocation> limbo,boolean limboConfigured) {
        this(pocketByTier,weights,caps,byDoor,Map.of(),limbo,limboConfigured);
    }

    public InstanceRespawnRoster(Map<Integer,Set<ResourceLocation>> pocketByTier,Map<Integer,Map<ResourceLocation,Integer>> weights,
                                 Caps caps,Map<String,DoorRoster> byDoor,Map<String,DoorRoster> byContent,
                                 Set<ResourceLocation> limbo,boolean limboConfigured) {
        var copied=new HashMap<Integer,Set<ResourceLocation>>();
        pocketByTier.forEach((tier,ids)->copied.put(tier,Set.copyOf(ids)));
        this.pocketByTier=Map.copyOf(copied);
        this.pocketWeightsByTier=copyWeights(weights);
        this.caps=Objects.requireNonNull(caps);
        this.byDoor=copyDoors(byDoor);
        this.byContent=copyDoors(byContent);
        this.limboConfigured=limboConfigured;
        this.limbo=Set.copyOf(Objects.requireNonNull(limbo));
        resolved=compile();
    }

    public static InstanceRespawnRoster defaults() {
        return new InstanceRespawnRoster(Map.of(),Map.of(),new Caps(16,Map.of(),Map.of()),Map.of(),Set.of(MONOLITH),false);
    }

    private static final DoorRoster EMPTY=new DoorRoster(Map.of(),Map.of(),null);

    private static void checkLayer(String name,DoorRoster layer) {
        for(int tier:layer.filter().keySet())checkTier(tier);
        layer.weights().forEach((tier,table)->{
            checkTier(tier);
            if(table.values().stream().anyMatch(v->v<1))
                throw new IllegalArgumentException(name+" tier "+tier+" needs positive weights");
            if(layer.filter().containsKey(tier)&&!layer.filter().get(tier).equals(table.keySet()))
                throw new IllegalArgumentException(name+" tier "+tier+" weights must match the roster entity set");
        });
    }
    private static void checkTier(int tier) {
        if(tier<0 || tier>5)throw new IllegalArgumentException("Roster tier outside 0..5: "+tier);
    }

    private Map<String,Map<String,List<Effective>>> compile() {
        checkLayer("Global",new DoorRoster(pocketByTier,pocketWeightsByTier,null));
        byDoor.forEach((key,r)->{
            if(!Set.of("ember","echo").contains(key))throw new IllegalArgumentException("Unknown respawn door override: "+key);
            checkLayer(key,r);
        });
        byContent.forEach((key,r)->{
            if(key.isBlank())throw new IllegalArgumentException("Content roster needs a dungeon entry id");
            checkLayer(key,r);
        });
        // Include ordinary doors even when an exclusive door has a narrower filter. Old saved
        // selections may survive a change to the exclusive pools, so cover both door types too.
        var doors=new HashMap<>(byDoor); doors.put("",EMPTY);
        var maps=new HashMap<>(byContent); maps.put("",EMPTY);
        var result=new HashMap<String,Map<String,List<Effective>>>();
        doors.forEach((door,d)->{
            var forDoor=new HashMap<String,List<Effective>>();
            maps.forEach((id,m)->{
                var levels=new ArrayList<Effective>(6);
                for(int tier=0;tier<=5;tier++)levels.add(resolve(tier,d,m,door+"/"+id));
                forDoor.put(id,List.copyOf(levels));
            });
            result.put(door,Map.copyOf(forDoor));
        });
        return Map.copyOf(result);
    }

    private static String source(boolean map,boolean door) {return map?"content":door?"door":"global";}

    private Effective resolve(int tier,DoorRoster d,DoorRoster m,String scope) {
        boolean mf=m.filter().containsKey(tier),df=d.filter().containsKey(tier);
        var filter=mf?m.filter().get(tier):df?d.filter().get(tier):pocketByTier.get(tier);
        boolean dw=d.weights().containsKey(tier),mw=m.weights().containsKey(tier)&&(!dw||mf);
        var weights=mw?m.weights().get(tier):dw?d.weights().get(tier):pocketWeightsByTier.get(tier);
        // An explicit empty allow-list disables the tier even when the lower layer was weighted.
        if(filter!=null && filter.isEmpty() && !mw && (mf || (df && !dw)))weights=Map.of();
        if(weights!=null && !weights.keySet().equals(filter))
            throw new IllegalArgumentException(scope+" tier "+tier+" weights must match the effective filter set");
        var doorCaps=d.patch()==null?caps:d.patch().apply(caps);
        var effective=m.patch()==null?doorCaps:m.patch().apply(doorCaps);
        var mp=m.patch();var dp=d.patch();
        boolean tierCap=effective.perTier().containsKey(tier);
        var typeSources=new HashMap<ResourceLocation,String>();
        for(var id:effective.perEntity().keySet())
            typeSources.put(id,source(mp!=null && mp.types().containsKey(id),dp!=null && dp.types().containsKey(id)));
        return new Effective(filter,weights,effective,filter==null?"none":source(mf,df),
                weights==null||weights.isEmpty()?"none":source(mw,dw),
                source(mp!=null && (tierCap?mp.tiers().containsKey(tier):mp.max()!=null),
                        dp!=null && (tierCap?dp.tiers().containsKey(tier):dp.max()!=null)),
                source(mp!=null && mp.summons()!=null,dp!=null && dp.summons()!=null),Map.copyOf(typeSources));
    }

    public Effective effective(int tier,String door,String content) {
        checkTier(tier);
        var entries=resolved.getOrDefault(door==null?"":door,resolved.get(""));
        return entries.getOrDefault(content==null?"":content,entries.get("")).get(tier);
    }

    private static Map<Integer,Map<ResourceLocation,Integer>> copyWeights(Map<Integer,Map<ResourceLocation,Integer>> weights) {
        var out=new HashMap<Integer,Map<ResourceLocation,Integer>>();
        weights.forEach((tier,w)->out.put(tier,Map.copyOf(w)));
        return Map.copyOf(out);
    }

    private static Map<String,DoorRoster> copyDoors(Map<String,DoorRoster> byDoor) {
        var out=new HashMap<String,DoorRoster>();
        byDoor.forEach((door,r)->{
            var filters=new HashMap<Integer,Set<ResourceLocation>>();
            r.filter().forEach((tier,ids)->filters.put(tier,Set.copyOf(ids)));
            out.put(door,new DoorRoster(Map.copyOf(filters),copyWeights(r.weights()),r.caps(),r.patch()));
        });
        return Map.copyOf(out);
    }

    /** Filter check for a plain tier (no door or content override). */
    public boolean allowsPocketRespawn(int tier,ResourceLocation type) {
        return allowsPocketRespawn(tier,null,null,type);
    }

    /** Filter check with door overrides: the door filter replaces the plain one when present. */
    public boolean allowsPocketRespawn(int tier,String door,ResourceLocation type) {
        return allowsPocketRespawn(tier,door,null,type);
    }

    /** Filter check with content and door overrides: content → door → global tier. */
    public boolean allowsPocketRespawn(int tier,String door,String content,ResourceLocation type) {
        var filter=scopedFilter(tier,door,content);
        return filter!=null && filter.contains(type);
    }

    public boolean filtersPocket(int tier) { return filtersPocket(tier,null,null); }
    public boolean filtersPocket(int tier,String door) { return filtersPocket(tier,door,null); }
    public boolean filtersPocket(int tier,String door,String content) { return scopedFilter(tier,door,content)!=null; }

    /** Zero when no explicit target is configured. */
    public int targetWeight(int tier,String door,ResourceLocation type) {
        return targetWeight(tier,door,null,type);
    }

    public int targetWeight(int tier,String door,String content,ResourceLocation type) {
        var weights=scopedWeights(tier,door,content);
        return weights==null || !allowsPocketRespawn(tier,door,content,type)?0:weights.getOrDefault(type,0);
    }

    public int respawnWeight(int tier,String door,ResourceLocation type) {
        return respawnWeight(tier,door,null,type);
    }

    public int respawnWeight(int tier,String door,String content,ResourceLocation type) {
        var weights=scopedWeights(tier,door,content);
        if(weights==null)return 1;
        return weights.getOrDefault(type,1);
    }

    /** Maximum configured target for a simulation with uniform proposals. */
    public int maxRespawnWeight(int tier,String door) {
        return maxRespawnWeight(tier,door,null);
    }

    public int maxRespawnWeight(int tier,String door,String content) {
        var weights=scopedWeights(tier,door,content);
        if(weights==null || weights.isEmpty())return 1;
        return weights.values().stream().mapToInt(Integer::intValue).max().orElse(1);
    }

    /** Vanilla already picked by biome weight. Correct the proposal distribution once.
     * Absent candidates cannot spawn and must not slow down candidates that do exist. */
    public Map<ResourceLocation,Double> admissionRates(int tier,String door,Map<ResourceLocation,Integer> biome) {
        return admissionRates(tier,door,null,biome);
    }

    public Map<ResourceLocation,Double> admissionRates(int tier,String door,String content,Map<ResourceLocation,Integer> biome) {
        var weights=scopedWeights(tier,door,content);
        if(weights==null || weights.isEmpty())return Map.of();
        var rates=new HashMap<ResourceLocation,Double>();
        double peak=0;
        for(var type:countedTypes(tier,door,content)) {
            int ticket=biome.getOrDefault(type,0);
            if(ticket<=0)continue;
            double relative=(double)weights.get(type)/ticket;
            peak=Math.max(peak,relative);
            rates.put(type,relative);
        }
        final double divisor=peak;
        rates.replaceAll((id,rate)->rate/divisor);
        return Map.copyOf(rates);
    }

    public static boolean passesRate(double rate,ResourceLocation type,int x,int y,int z) {
        if(rate>=1)return true;
        long h=(long)x*0x9E3779B97F4A7C15L ^ (long)z*0xC2B2AE3D27D4EB4FL
                ^ (long)y*0x165667B19E3779F9L ^ (long)type.hashCode()*0x27D4EB2F165667C5L;
        h=(h^(h>>>30))*0xBF58476D1CE4E5B9L;
        h=(h^(h>>>27))*0x94D049BB133111EBL;
        return ((h^(h>>>31))>>>11)*0x1.0p-53<rate;
    }

    /** Uniform proposal distribution, used by isolated simulations. */
    public boolean passesWeight(int tier,String door,ResourceLocation type,int x,int y,int z) {
        return passesRate((double)respawnWeight(tier,door,type)/maxRespawnWeight(tier,door),type,x,y,z);
    }

    public Caps capsFor(String door) {
        return capsFor(door,null);
    }

    public Caps capsFor(String door,String content) {
        return effective(0,door,content).caps();
    }

    /** Eligible natural candidates. Other enemies can still occupy concurrent slots. */
    public Set<ResourceLocation> countedTypes(int tier,String door) {
        return countedTypes(tier,door,null);
    }

    public Set<ResourceLocation> countedTypes(int tier,String door,String content) {
        var filter=scopedFilter(tier,door,content);
        return filter==null ? Set.of() : filter;
    }

    public boolean allowsLimboRespawn(ResourceLocation type) {
        return limbo.contains(type);
    }

    public boolean filtersLimbo() { return limboConfigured; }

    public Map<Integer,Set<ResourceLocation>> pocketByTier() { return pocketByTier; }
    public Map<Integer,Map<ResourceLocation,Integer>> pocketWeightsByTier() { return pocketWeightsByTier; }
    public Caps caps() { return caps; }
    public Map<String,DoorRoster> byDoor() { return byDoor; }
    public Map<String,DoorRoster> byContent() { return byContent; }
    public Set<ResourceLocation> limbo() { return limbo; }

    private Set<ResourceLocation> scopedFilter(int tier,String door,String content) {
        return effective(tier,door,content).filter();
    }

    private Map<ResourceLocation,Integer> scopedWeights(int tier,String door,String content) {
        return effective(tier,door,content).weights();
    }

    /**
     * Attaches per-content overrides parsed from the dungeon entry JSONs. Used by the catalog
     * loader after settings-level parsing: entries may declare an optional {@code respawn_roster}
     * section with the same shape as the door overrides. Content ids that do not match a loaded
     * entry are still validated structurally but simply never consulted.
     */
    public InstanceRespawnRoster withContent(Map<String,DoorRoster> overrides) {
        if(overrides==null || overrides.isEmpty())return this;
        var merged=new HashMap<>(byContent);
        merged.putAll(overrides);
        return new InstanceRespawnRoster(pocketByTier,pocketWeightsByTier,caps,byDoor,merged,limbo,limboConfigured);
    }

    /**
     * Parses an optional {@code respawn_roster} settings section. A missing section yields
     * the defaults. Malformed tiers, entity IDs or unknown tokens are rejected, never
     * silently dropped. Tier 0 addresses unowned dungeon pockets (native DD pockets and
     * gold reward rooms without a bridged identity); tiers 1..5 are exploration tiers.
     */
    public static InstanceRespawnRoster read(JsonObject root) {
        if(root==null || !root.has("respawn_roster"))return defaults();
        var section=root.getAsJsonObject("respawn_roster");
        var pocketByTier=new HashMap<Integer,Set<ResourceLocation>>();
        if(section.has("pocket_by_tier")) {
            var tiers=section.getAsJsonObject("pocket_by_tier");
            for(var entry:tiers.entrySet())pocketByTier.put(readTier(entry.getKey()),readIds(entry.getValue(),"pocket_by_tier."+entry.getKey()));
        }
        var weights=new HashMap<Integer,Map<ResourceLocation,Integer>>();
        if(section.has("pocket_weights_by_tier")) {
            var tiers=section.getAsJsonObject("pocket_weights_by_tier");
            for(var entry:tiers.entrySet()) {
                int tier=readTier(entry.getKey());
                if(!entry.getValue().isJsonObject())throw new IllegalArgumentException("Tier weights must be an object: pocket_weights_by_tier."+entry.getKey());
                var w=new LinkedHashMap<ResourceLocation,Integer>();
                for(var item:entry.getValue().getAsJsonObject().entrySet()) {
                    var id=ResourceLocation.tryParse(item.getKey());
                    if(id==null)throw new IllegalArgumentException("Malformed weight entity ID in pocket_weights_by_tier."+tier+": "+item.getKey());
                    if(!item.getValue().isJsonPrimitive())throw new IllegalArgumentException("Weight must be an integer: "+item.getKey());
                    int value=positive(item.getValue());
                    if(value<1)throw new IllegalArgumentException("Roster weights need positive values: "+item.getKey());
                    w.put(id,value);
                }
                weights.put(tier,w);
            }
        }
        var base=new Caps(16,Map.of(),Map.of());
        var caps=section.has("respawn_cap")?readPatch(section).apply(base):base;
        var byDoor=new HashMap<String,DoorRoster>();
        if(section.has("by_door")) {
            if(!section.get("by_door").isJsonObject())throw new IllegalArgumentException("by_door must be an object");
            var doors=section.getAsJsonObject("by_door");
            for(var entry:doors.entrySet()) {
                if(!entry.getValue().isJsonObject())throw new IllegalArgumentException("Door roster must be an object: "+entry.getKey());
                var door=entry.getValue().getAsJsonObject();
                var filter=new HashMap<Integer,Set<ResourceLocation>>();
                if(door.has("pocket_by_tier")) {
                    for(var tierEntry:door.getAsJsonObject("pocket_by_tier").entrySet())
                        filter.put(readTier(tierEntry.getKey()),readIds(tierEntry.getValue(),"by_door."+entry.getKey()+".pocket_by_tier."+tierEntry.getKey()));
                }
                var doorWeights=new HashMap<Integer,Map<ResourceLocation,Integer>>();
                if(door.has("pocket_weights_by_tier")) {
                    for(var tierEntry:door.getAsJsonObject("pocket_weights_by_tier").entrySet()) {
                        int tier=readTier(tierEntry.getKey());
                        if(!tierEntry.getValue().isJsonObject())throw new IllegalArgumentException("Door tier weights must be an object");
                        var w=new LinkedHashMap<ResourceLocation,Integer>();
                        for(var item:tierEntry.getValue().getAsJsonObject().entrySet()) {
                            var id=ResourceLocation.tryParse(item.getKey());
                            if(id==null || !item.getValue().isJsonPrimitive())
                                throw new IllegalArgumentException("Invalid door weight entry: "+item.getKey());
                            w.put(id,positive(item.getValue()));
                        }
                        doorWeights.put(tier,w);
                    }
                }
                var patch=door.has("respawn_cap")?readPatch(door):null;
                byDoor.put(entry.getKey(),new DoorRoster(filter,doorWeights,patch==null?null:patch.apply(caps),patch));
            }
        }
        var limbo=section.has("limbo")?readIds(section.get("limbo"),"limbo"):Set.of(MONOLITH);
        return new InstanceRespawnRoster(pocketByTier,weights,caps,byDoor,limbo,section.has("limbo"));
    }

    private static int positive(JsonElement value) {
        if(!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber())
            throw new IllegalArgumentException("Expected positive integer");
        try {
            int n=value.getAsBigDecimal().intValueExact();
            if(n>0)return n;
        } catch(ArithmeticException invalid) {
            throw new IllegalArgumentException("Invalid integral limit or weight",invalid);
        }
        throw new IllegalArgumentException("Expected positive integer");
    }

    private static CapPatch readPatch(JsonObject section) {
        var cap=section.getAsJsonObject("respawn_cap");
        Integer max=cap.has("max_per_instance")?positive(cap.get("max_per_instance")):null;
        Integer summons=cap.has("max_summons")?positive(cap.get("max_summons")):null;
        var perTier=new HashMap<Integer,Integer>();
        if(cap.has("per_tier"))for(var entry:cap.getAsJsonObject("per_tier").entrySet())
            perTier.put(readTier(entry.getKey()),positive(entry.getValue()));
        var perEntity=new LinkedHashMap<ResourceLocation,Integer>();
        if(cap.has("per_entity"))for(var entry:cap.getAsJsonObject("per_entity").entrySet()) {
            var id=ResourceLocation.tryParse(entry.getKey());
            if(id==null)throw new IllegalArgumentException("Invalid per-entity cap entry: "+entry.getKey());
            perEntity.put(id,positive(entry.getValue()));
        }
        return new CapPatch(max,perTier,perEntity,summons);
    }

    private static int readTier(String key) {
        int tier;
        try { tier=Integer.parseInt(key); }
        catch(NumberFormatException e) { throw new IllegalArgumentException("Invalid roster tier: "+key); }
        if(tier<0 || tier>5)throw new IllegalArgumentException("Roster tier outside 0..5: "+key);
        return tier;
    }

    private static Set<ResourceLocation> readIds(JsonElement element,String path) {
        if(!element.isJsonArray())throw new IllegalArgumentException("Roster entries must be an array: "+path);
        var out=new LinkedHashSet<ResourceLocation>();
        for(var item:element.getAsJsonArray()) {
            if(!item.isJsonPrimitive() || !item.getAsJsonPrimitive().isString())
                throw new IllegalArgumentException("Roster entry must be an entity ID string: "+path);
            var id=ResourceLocation.tryParse(item.getAsString());
            if(id==null)throw new IllegalArgumentException("Malformed roster entity ID in "+path+": "+item.getAsString());
            out.add(id);
        }
        return out;
    }

    /**
     * Parses the optional {@code respawn_roster} section of one dungeon entry JSON (2026-12-14
     * ecosystem extension). The shape matches the door overrides: optional per-tier filter,
     * optional per-tier weights and an optional cap block. A missing section yields null and
     * the entry keeps the door/global behavior. Malformed tiers, ids or weights are rejected.
     */
    public static DoorRoster readContentRoster(JsonObject entry,Caps base) {
        if(entry==null || !entry.has("respawn_roster"))return null;
        var section=entry.getAsJsonObject("respawn_roster");
        var filter=new HashMap<Integer,Set<ResourceLocation>>();
        if(section.has("pocket_by_tier")) {
            for(var tierEntry:section.getAsJsonObject("pocket_by_tier").entrySet())
                filter.put(readTier(tierEntry.getKey()),readIds(tierEntry.getValue(),"respawn_roster.pocket_by_tier."+tierEntry.getKey()));
        }
        var weights=new HashMap<Integer,Map<ResourceLocation,Integer>>();
        if(section.has("pocket_weights_by_tier")) {
            for(var tierEntry:section.getAsJsonObject("pocket_weights_by_tier").entrySet()) {
                int tier=readTier(tierEntry.getKey());
                if(!tierEntry.getValue().isJsonObject())throw new IllegalArgumentException("Content tier weights must be an object: "+tier);
                var w=new LinkedHashMap<ResourceLocation,Integer>();
                for(var item:tierEntry.getValue().getAsJsonObject().entrySet()) {
                    var id=ResourceLocation.tryParse(item.getKey());
                    if(id==null || !item.getValue().isJsonPrimitive())
                        throw new IllegalArgumentException("Invalid content weight entry: "+item.getKey());
                    w.put(id,positive(item.getValue()));
                }
                weights.put(tier,w);
            }
        }
        var patch=section.has("respawn_cap")?readPatch(section):null;
        return new DoorRoster(filter,weights,patch==null?null:patch.apply(base),patch);
    }
}
