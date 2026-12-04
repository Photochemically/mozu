package dev.expedition.bridge.domain;

import java.util.*;

/**
 * Per-map-per-tier encounter point budget and role pool (B3 follow-up, FORMAL_TIERS.md).
 * The budget governs the replacement squad at tiers that drop friendly/neutral template NPCs:
 * one budget may compose different hostile squads, entries carry point cost, draw weight and a
 * combat role, and melee/ranged/elite roles have independent quantity caps. Existing hostile
 * template mobs are folded into the budget first, safe-position shortfalls under-fill, and the
 * same seed always selects the same squad. Plain 1:1 rosters (encounter_replacements) and
 * budgets are mutually exclusive at a tier, and only reviewed replacement types may appear in
 * a role so no unaudited mob can ever reach generation through this path.
 */
public final class EncounterBudget {
    /** Fixed combat roles; unknown names are rejected at configuration time. */
    public static final Set<String> ROLES = Set.of("melee","ranged","elite");

    /** One role of the pool: cost, draw weight, quantity cap and the reviewed entity choices. */
    public record Role(String name,int cost,int weight,int cap,List<String> entities) {
        public Role {
            if(name==null || !ROLES.contains(name))throw new IllegalArgumentException("Unknown encounter role: "+name);
            if(cost<1 || weight<1 || cap<1)throw new IllegalArgumentException("Role cost/weight/cap need positive values: "+name);
            entities=List.copyOf(entities);
            if(entities.isEmpty() || entities.stream().anyMatch(e->e==null || !EncounterPolicy.reviewedReplacement(e)))
                throw new IllegalArgumentException("Role entities must be non-empty reviewed replacements: "+name);
        }
        /** Deterministic per-draw entity choice inside the role. */
        public String pick(long seed,int draw) {
            long h=seed ^ (draw*0x9E3779B97F4A7C15L);
            return entities.get(Math.floorMod(h,entities.size()));
        }
    }

    /** Budget for one tier: total points plus the named role pool. */
    public record Config(int budget,Map<String,Role> roles) {
        public Config {
            if(budget<1)throw new IllegalArgumentException("Encounter budget needs a positive point budget");
            roles=Map.copyOf(roles);
            if(roles.isEmpty())throw new IllegalArgumentException("Encounter budget needs at least one role");
            if(!ROLES.containsAll(roles.keySet()))throw new IllegalArgumentException("Encounter budget contains an unknown role");
        }
        public Role role(String name){return roles.get(name);}
    }

    /** Selected squad: points used, threats folded in and the deterministic mob list in placement order. */
    public record Plan(int budget,int usedBudget,int pointsDeducted,List<String> squad,Map<String,Integer> byRole) {}

    private EncounterBudget(){}

    /** Budget config for the tier, or null when the tier keeps the plain roster behavior. */
    public static Config configFor(DungeonSpec spec,int tier){return spec.encounterBudget().getOrDefault(tier,null);}

    /**
     * Deterministic squad composition within the point budget. Kept hostile template mobs each
     * consume the melee-role cost before any draw (existing threats are folded into the budget;
     * the cheapest role is the fallback when melee is absent). Draws are weighted among roles that still
     * have cap room and an affordable cost; the loop under-fills when the budget runs out,
     * every affordable role is capped, or the position count is reached. Same seed, same
     * deduction input and same position count always yield the same squad.
     */
    public static Plan select(Config cfg,long seed,int keptHostileThreats,int positionCount) {
        if(keptHostileThreats<0)throw new IllegalArgumentException("Negative hostile threat count");
        if(positionCount<0)throw new IllegalArgumentException("Negative position count");
        var melee=cfg.role("melee");
        int threatCost=melee!=null ? melee.cost() : cfg.roles().values().stream().mapToInt(Role::cost).min().orElseThrow();
        int deducted=(int)Math.min(cfg.budget(),(long)keptHostileThreats*threatCost);
        int remaining=cfg.budget()-deducted;
        var squad=new ArrayList<String>();
        var counts=new TreeMap<String,Integer>();
        int draw=0;
        while(squad.size()<positionCount && remaining>0) {
            var affordable=new ArrayList<Role>();
            long totalWeight=0;
            var names=new TreeSet<>(cfg.roles().keySet()); // deterministic role order regardless of map ordering
            for(var name:names) {
                var role=cfg.roles().get(name);
                if(role.cost()<=remaining && counts.getOrDefault(name,0)<role.cap()) {
                    affordable.add(role);totalWeight+=role.weight();
                }
            }
            if(affordable.isEmpty())break; // under-fill: budget too small or every role capped
            long h=seed ^ (draw*0x9E3779B97F4A7C15L) ^ 0x5DEECE66DL;
            long pick=Math.floorMod(h,totalWeight);
            Role chosen=null;
            for(var role:affordable) {
                if(pick<role.weight()){chosen=role;break;}
                pick-=role.weight();
            }
            squad.add(chosen.pick(seed,draw));
            counts.merge(chosen.name(),1,Integer::sum);
            remaining-=chosen.cost();
            draw++;
        }
        return new Plan(cfg.budget(),cfg.budget()-remaining,deducted,List.copyOf(squad),Map.copyOf(counts));
    }
}
