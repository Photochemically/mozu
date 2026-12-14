package dev.expedition.bridge.domain;

import com.google.gson.JsonObject;
import java.util.*;

/**
 * Data-driven combat-mechanic registry (DUNGEON_MONSTER_ECOSYSTEM.md#combat-mechanics).
 * Loaded from {@code expedition_bridge:mechanics}. One shared registry serves every budget:
 * mechanics carry point cost, draw weight, allowed combat roles, conflicts and optional
 * synergy surcharges, plus a none-weight that keeps zero-mechanic mobs common. The native
 * ability table counts the inherent special abilities of reviewed mod mobs so that a
 * mob never exceeds the per-mob mechanic cap by stacking native and assigned abilities.
 * Budgets stay usable without the file: {@link #EMPTY} assigns no mechanics.
 */
public final class MechanicRegistry {
    // Data packs can raise a reviewed native count but never erase an inherent ability.
    private static final Map<String,Integer> NATIVE_FLOOR=Map.ofEntries(
            Map.entry("born_in_chaos_v1:skeleton_thrasher",1),Map.entry("born_in_chaos_v1:zombie_bruiser",1),
            Map.entry("born_in_chaos_v1:door_knight",2),Map.entry("born_in_chaos_v1:fallen_chaos_knight",2),
            Map.entry("born_in_chaos_v1:supreme_bonescaller",2),
            Map.entry("born_in_chaos_v1:siamese_skeletons",1),Map.entry("born_in_chaos_v1:phantom_creeper",1),
            Map.entry("mutantmonsters:mutant_zombie",2),Map.entry("mutantmonsters:mutant_skeleton",2),
            Map.entry("born_in_chaos_v1:nightmare_stalker",1),Map.entry("born_in_chaos_v1:restless_spirit",1),
            Map.entry("mutantmonsters:mutant_enderman",2),
            Map.entry("born_in_chaos_v1:skeleton_demoman",1),Map.entry("born_in_chaos_v1:firelight",1),
            Map.entry("mutantmonsters:mutant_creeper",2));
    private static final Set<String> SUPPORTED=Set.of("guard","frenzy","armor","tough","tough_rare","strong",
            "symbiosis","adaptation");
    private static final Set<String> STATS=Set.of("armor","tough","tough_rare","strong");
    public static final int MAX_ACTIVE=2;
    public static final int MAX_GUARDED_UNITS=3;
    public static final int THIRD_LINK_COST=1;

    /** Adaptation parameter defaults; data packs may override through the registry file. */
    public static final double ADAPTATION_CAP_DEFAULT=0.35;
    public static final double ADAPTATION_STEP_DEFAULT=0.05;
    public static final int ADAPTATION_DECAY_SECONDS_DEFAULT=30;

    /** One mechanic definition: cost, draw weight, allowed roles and explicit conflicts. */
    public record Def(String id,int cost,int weight,Set<String> roles,Set<String> conflicts) {
        public Def {
            if(id==null || !SUPPORTED.contains(id))throw new IllegalArgumentException("Invalid mechanic id: "+id);
            if(cost<1 || weight<1)throw new IllegalArgumentException("Mechanic cost/weight need positive values: "+id);
            roles=Set.copyOf(roles);
            if(roles.isEmpty() || roles.stream().anyMatch(r->!EncounterBudget.ROLES.contains(r)))
                throw new IllegalArgumentException("Mechanic "+id+" needs non-empty reviewed roles");
            if(roles.contains("boss") || ((id.equals("guard") || id.equals("strong")) && !roles.equals(Set.of("elite"))))
                throw new IllegalArgumentException("Unsupported mechanic role for "+id);
            conflicts=Set.copyOf(conflicts);
            if(conflicts.contains(id))throw new IllegalArgumentException("Mechanic "+id+" conflicts with itself");
        }
        public boolean allowedFor(String role){return roles.contains(role);}
    }

    /** Extra points charged when both mechanics of the pair end up on the same mob. */
    public record Synergy(String a,String b,int cost) {
        public Synergy {
            if(a==null || b==null || a.equals(b))throw new IllegalArgumentException("Synergy needs two different mechanics");
            if(cost<1)throw new IllegalArgumentException("Synergy cost must be positive");
        }
        int extraFor(String candidate,String partner) {
            return (a.equals(candidate) && b.equals(partner)) || (b.equals(candidate) && a.equals(partner)) ? cost : 0;
        }
    }

    public static final int DEFAULT_NONE_WEIGHT = 5;
    public static final MechanicRegistry EMPTY = new MechanicRegistry(Map.of(),Map.of(),List.of(),DEFAULT_NONE_WEIGHT,
            ADAPTATION_CAP_DEFAULT,ADAPTATION_STEP_DEFAULT,ADAPTATION_DECAY_SECONDS_DEFAULT);

    private final Map<String,Def> defs;
    private final Map<String,Integer> nativeAbilities;
    private final List<Synergy> synergies;
    private final int noneWeight;
    private final double adaptationCap;
    private final double adaptationStep;
    private final int adaptationDecaySeconds;

    public MechanicRegistry(Map<String,Def> defs,Map<String,Integer> nativeAbilities,List<Synergy> synergies,int noneWeight) {
        this(defs,nativeAbilities,synergies,noneWeight,
                ADAPTATION_CAP_DEFAULT,ADAPTATION_STEP_DEFAULT,ADAPTATION_DECAY_SECONDS_DEFAULT);
    }

    public MechanicRegistry(Map<String,Def> defs,Map<String,Integer> nativeAbilities,List<Synergy> synergies,int noneWeight,
                            double adaptationCap,double adaptationStep,int adaptationDecaySeconds) {
        if(noneWeight<1)throw new IllegalArgumentException("Mechanic none-weight must be positive");
        if(!(adaptationCap>0 && adaptationCap<1) || !(adaptationStep>0 && adaptationStep<=adaptationCap)
                || adaptationDecaySeconds<1)
            throw new IllegalArgumentException("Invalid adaptation parameters: cap "+adaptationCap
                    +", step "+adaptationStep+", decay "+adaptationDecaySeconds+"s");
        this.defs=Map.copyOf(defs);
        this.nativeAbilities=Map.copyOf(nativeAbilities);
        this.synergies=List.copyOf(synergies);
        this.noneWeight=noneWeight;
        this.adaptationCap=adaptationCap;
        this.adaptationStep=adaptationStep;
        this.adaptationDecaySeconds=adaptationDecaySeconds;
        defs.forEach((id,def)->{
            if(!id.equals(def.id()) || !defs.keySet().containsAll(def.conflicts()))
                throw new IllegalArgumentException("Invalid mechanic key or conflict: "+id);
        });
        nativeAbilities.forEach((id,count)->{
            if(count<1 || count>MAX_ACTIVE || count<NATIVE_FLOOR.getOrDefault(id,0))
                throw new IllegalArgumentException("Invalid native count for "+id);
        });
        var pairs=new HashSet<Set<String>>();
        for(var synergy:synergies) {
            if(!pairs.add(Set.of(synergy.a(),synergy.b())))
                throw new IllegalArgumentException("Duplicate synergy pair");
            if(!defs.containsKey(synergy.a()) || !defs.containsKey(synergy.b()))
                throw new IllegalArgumentException("Synergy references an unknown mechanic: "+synergy.a()+" + "+synergy.b());
            if((long)defs.get(synergy.a()).cost()+defs.get(synergy.b()).cost()+synergy.cost()>Integer.MAX_VALUE)
                throw new IllegalArgumentException("Mechanic price overflow");
        }
    }

    public Def def(String id){return defs.get(id);}
    public Set<String> ids(){return defs.keySet();}
    public Set<String> nativeIds(){return nativeAbilities.keySet();}
    /** Inherent special abilities of a reviewed mod mob, already priced into its base cost. */
    public int nativeCount(String entityId){return nativeAbilities.getOrDefault(entityId,NATIVE_FLOOR.getOrDefault(entityId,0));}
    /** Extra points when both mechanics are assigned to the same mob. */
    public int synergyCost(String candidate,String partner) {
        int total=0;
        for(var synergy:synergies)total+=synergy.extraFor(candidate,partner);
        return total;
    }
    public boolean conflicts(String a,String b) {
        return a.equals(b) || STATS.contains(a) && STATS.contains(b)
                || a.equals("guard") && (b.equals("frenzy") || b.equals("symbiosis"))
                || b.equals("guard") && (a.equals("frenzy") || a.equals("symbiosis"))
                || defs.get(a).conflicts().contains(b) || defs.get(b).conflicts().contains(a);
    }

    /** Full marginal price including the only possible earlier slot. */
    long price(String id,List<String> assigned) {
        var def=Objects.requireNonNull(defs.get(id));
        if(assigned.size()>=MAX_ACTIVE || (!assigned.isEmpty() && conflicts(id,assigned.get(0))))
            return Long.MAX_VALUE;
        return (long)def.cost()+(assigned.isEmpty()?0:synergyCost(id,assigned.get(0)));
    }

    public JsonObject snapshot() {
        var json=new JsonObject();
        json.addProperty("schema",1);
        json.addProperty("none_weight",noneWeight);
        var definitions=new JsonObject();
        var gson=new com.google.gson.Gson();
        new TreeMap<>(defs).forEach((id,d)->{
            var row=new JsonObject();
            row.addProperty("cost",d.cost());
            row.addProperty("weight",d.weight());
            row.add("roles",gson.toJsonTree(new TreeSet<>(d.roles())));
            row.add("conflicts",gson.toJsonTree(new TreeSet<>(d.conflicts())));
            definitions.add(id,row);
        });
        json.add("mechanics",definitions);
        json.add("native_abilities",gson.toJsonTree(new TreeMap<>(nativeAbilities)));
        json.add("synergy_costs",gson.toJsonTree(synergies));
        json.addProperty("adaptation_cap",adaptationCap);
        json.addProperty("adaptation_step",adaptationStep);
        json.addProperty("adaptation_decay_seconds",adaptationDecaySeconds);
        return json;
    }

    @Override public boolean equals(Object o) {
        return o instanceof MechanicRegistry m && defs.equals(m.defs) && nativeAbilities.equals(m.nativeAbilities)
                && synergies.equals(m.synergies) && noneWeight==m.noneWeight
                && Double.compare(adaptationCap,m.adaptationCap)==0 && Double.compare(adaptationStep,m.adaptationStep)==0
                && adaptationDecaySeconds==m.adaptationDecaySeconds;
    }
    @Override public int hashCode(){return Objects.hash(defs,nativeAbilities,synergies,noneWeight,adaptationCap,adaptationStep,adaptationDecaySeconds);}

    /** Weight of the "no mechanic" outcome in each mechanic draw. */
    public int noneWeight(){return noneWeight;}

    /** Adaptation resistance cap per damage category; bounded well below 1, never immunity. */
    public double adaptationCap(){return adaptationCap;}
    /** Resistance gained per effective hit of a category. */
    public double adaptationStep(){return adaptationStep;}
    /** Full-cap decay duration in seconds; per-tick decay is derived from it. */
    public int adaptationDecaySeconds(){return adaptationDecaySeconds;}

    public static MechanicRegistry read(JsonObject json) {
        if(json.get("schema").getAsBigDecimal().intValueExact()!=1)
            throw new IllegalArgumentException("Unsupported mechanic registry schema");
        int noneWeight=json.has("none_weight") ? json.get("none_weight").getAsBigDecimal().intValueExact() : DEFAULT_NONE_WEIGHT;
        var defs=new LinkedHashMap<String,Def>();
        if(json.has("mechanics")) {
            var root=json.getAsJsonObject("mechanics");
            for(var id:root.keySet()) {
                var d=root.getAsJsonObject(id);
                var roles=new LinkedHashSet<String>();
                for(var role:d.getAsJsonArray("roles"))roles.add(role.getAsString());
                var conflicts=new LinkedHashSet<String>();
                if(d.has("conflicts"))for(var conflict:d.getAsJsonArray("conflicts"))conflicts.add(conflict.getAsString());
                defs.put(id,new Def(id,d.get("cost").getAsBigDecimal().intValueExact(),
                        d.get("weight").getAsBigDecimal().intValueExact(),roles,conflicts));
            }
        }
        var nativeAbilities=new LinkedHashMap<String,Integer>();
        if(json.has("native_abilities")) {
            var root=json.getAsJsonObject("native_abilities");
            for(var id:root.keySet()) {
                int count=root.get(id).getAsBigDecimal().intValueExact();
                if(count<1)throw new IllegalArgumentException("Native ability counts need positive values: "+id);
                nativeAbilities.put(id,count);
            }
        }
        var synergies=new ArrayList<Synergy>();
        if(json.has("synergy_costs")) {
            for(var entry:json.getAsJsonArray("synergy_costs")) {
                var pair=entry.getAsJsonObject();
                synergies.add(new Synergy(pair.get("a").getAsString(),pair.get("b").getAsString(),
                        pair.get("cost").getAsBigDecimal().intValueExact()));
            }
        }
        double cap=json.has("adaptation_cap") ? json.get("adaptation_cap").getAsDouble() : ADAPTATION_CAP_DEFAULT;
        double step=json.has("adaptation_step") ? json.get("adaptation_step").getAsDouble() : ADAPTATION_STEP_DEFAULT;
        int decay=json.has("adaptation_decay_seconds") ? json.get("adaptation_decay_seconds").getAsBigDecimal().intValueExact()
                : ADAPTATION_DECAY_SECONDS_DEFAULT;
        return new MechanicRegistry(defs,nativeAbilities,synergies,noneWeight,cap,step,decay);
    }
}
