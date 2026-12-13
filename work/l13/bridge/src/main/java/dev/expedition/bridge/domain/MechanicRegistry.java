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
    /** One mechanic definition: cost, draw weight, allowed roles and explicit conflicts. */
    public record Def(String id,int cost,int weight,Set<String> roles,Set<String> conflicts) {
        public Def {
            if(id==null || !id.matches("[a-z0-9_]+"))throw new IllegalArgumentException("Invalid mechanic id: "+id);
            if(cost<1 || weight<1)throw new IllegalArgumentException("Mechanic cost/weight need positive values: "+id);
            roles=Set.copyOf(roles);
            if(roles.isEmpty() || roles.stream().anyMatch(r->!EncounterBudget.ROLES.contains(r)))
                throw new IllegalArgumentException("Mechanic "+id+" needs non-empty reviewed roles");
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
        boolean involves(String id){return a.equals(id)||b.equals(id);}
        int extraFor(String candidate,String partner){return involves(candidate) && involves(partner) ? cost : 0;}
    }

    public static final int DEFAULT_NONE_WEIGHT = 5;
    public static final MechanicRegistry EMPTY = new MechanicRegistry(Map.of(),Map.of(),List.of(),DEFAULT_NONE_WEIGHT);

    private final Map<String,Def> defs;
    private final Map<String,Integer> nativeAbilities;
    private final List<Synergy> synergies;
    private final int noneWeight;

    public MechanicRegistry(Map<String,Def> defs,Map<String,Integer> nativeAbilities,List<Synergy> synergies,int noneWeight) {
        if(noneWeight<1)throw new IllegalArgumentException("Mechanic none-weight must be positive");
        this.defs=Map.copyOf(defs);
        this.nativeAbilities=Map.copyOf(nativeAbilities);
        this.synergies=List.copyOf(synergies);
        this.noneWeight=noneWeight;
        for(var synergy:synergies) {
            if(!defs.containsKey(synergy.a()) || !defs.containsKey(synergy.b()))
                throw new IllegalArgumentException("Synergy references an unknown mechanic: "+synergy.a()+" + "+synergy.b());
        }
    }

    public Def def(String id){return defs.get(id);}
    public Set<String> ids(){return defs.keySet();}
    public Set<String> nativeIds(){return nativeAbilities.keySet();}
    /** Inherent special abilities of a reviewed mod mob, already priced into its base cost. */
    public int nativeCount(String entityId){return nativeAbilities.getOrDefault(entityId,0);}
    /** Extra points when both mechanics are assigned to the same mob. */
    public int synergyCost(String candidate,String partner) {
        int total=0;
        for(var synergy:synergies)total+=synergy.extraFor(candidate,partner);
        return total;
    }
    /** Weight of the "no mechanic" outcome in each mechanic draw. */
    public int noneWeight(){return noneWeight;}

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
        var registry=new MechanicRegistry(defs,nativeAbilities,synergies,noneWeight);
        // Conflicts must point at existing mechanics, in both directions.
        for(var def:defs.values())for(var conflict:def.conflicts())
            if(!defs.containsKey(conflict))throw new IllegalArgumentException("Mechanic "+def.id()+" conflicts with unknown "+conflict);
        return registry;
    }
}
