package dev.expedition.bridge.domain;

import java.util.*;

/**
 * Per-map-per-tier encounter point budget and role pool (B3 follow-up, FORMAL_TIERS.md).
 * The budget governs the replacement squad at tiers that drop friendly/neutral template NPCs:
 * one budget may compose different hostile squads, entries carry point cost, draw weight and a
 * combat role, and roles have independent quantity caps. Existing hostile template mobs are
 * folded into the budget first, safe-position shortfalls under-fill, and the same seed always
 * selects the same squad. Plain 1:1 rosters (encounter_replacements) and budgets are mutually
 * exclusive at a tier.
 *
 * <p>B3 ecosystem batch (2026-12-12): roles now cover melee / ranged / mobile / control / elite /
 * boss. Boss roles are capped at one per instance and their entities carry a persistent encounter
 * tag so the bridge can record the final-death completion. Roles may declare environment
 * eligibility ({@code default}, {@code water}, {@code void}, {@code interior}); undeclared roles
 * are eligible everywhere. Budget mobs must pass {@link EncounterPolicy#reviewedRole},
 * which is broader than the strict 1:1 replacement roster but still mechanism-reviewed.</p>
 */
public final class EncounterBudget {
    /** Fixed combat roles; unknown names are rejected at configuration time. */
    public static final Set<String> ROLES = Set.of("melee","ranged","mobile","control","elite","boss");
    /** Environment keys a role may restrict itself to; undeclared roles are eligible everywhere. */
    public static final Set<String> ENVIRONMENTS = Set.of("default","water","void","interior");

    /** One role of the pool: cost, draw weight, quantity cap, environment eligibility and entity choices. */
    public record Role(String name,int cost,int weight,int cap,List<String> entities,Set<String> environments) {
        public Role(String name,int cost,int weight,int cap,List<String> entities) {
            this(name,cost,weight,cap,entities,Set.of());
        }
        public Role {
            if(name==null || !ROLES.contains(name))throw new IllegalArgumentException("Unknown encounter role: "+name);
            if(cost<1 || weight<1 || cap<1)throw new IllegalArgumentException("Role cost/weight/cap need positive values: "+name);
            if(name.equals("boss") && cap!=1)throw new IllegalArgumentException("Boss roles need exactly one member per instance");
            entities=List.copyOf(entities);
            if(entities.isEmpty() || entities.stream().anyMatch(e->e==null || !EncounterPolicy.knownSnapshotMob(e)))
                throw new IllegalArgumentException("Role entities must be non-empty known budget mobs: "+name);
            environments=Set.copyOf(environments);
            if(environments.stream().anyMatch(e->!ENVIRONMENTS.contains(e)))
                throw new IllegalArgumentException("Unknown environment restriction in role "+name);
        }
        /** Whether this role participates in the given environment. */
        public boolean eligibleFor(String environment) {
            return environments.isEmpty() || environments.contains(environment);
        }
        /** Each list entry is one ticket. Repeating an ID gives it proportionally more weight. */
        public String pick(long seed,int draw) {
            return entities.get(stream(seed,draw,0xD1B54A32D192ED03L).nextInt(entities.size()));
        }
    }

    /** budget is the opening ceiling after reserving all waves. Legacy entries have no reserve. */
    public record Config(int budget,Map<String,Role> roles,int retainedCost,String leadRole,
                         List<String> mechanics,Integer mechanicNoneWeight,int sizeBonus,int reinforcementWaves,
                         List<String> openingRoles,FieldGarrison garrison) {
        public Config(int budget,Map<String,Role> roles,int retainedCost,String leadRole,
                      List<String> mechanics,Integer mechanicNoneWeight,int sizeBonus,int reinforcementWaves,List<String> openingRoles) {
            this(budget,roles,retainedCost,leadRole,mechanics,mechanicNoneWeight,sizeBonus,reinforcementWaves,openingRoles,null);
        }
        public Config(int budget,Map<String,Role> roles,int retainedCost,String leadRole,
                      List<String> mechanics,Integer mechanicNoneWeight,int sizeBonus,int reinforcementWaves) {
            this(budget,roles,retainedCost,leadRole,mechanics,mechanicNoneWeight,sizeBonus,reinforcementWaves,List.of());
        }
        public Config(int budget,Map<String,Role> roles,int retainedCost,String leadRole,
                      List<String> mechanics,Integer mechanicNoneWeight) {
            this(budget,roles,retainedCost,leadRole,mechanics,mechanicNoneWeight,0,0);
        }
        public int reservePoints(){return EncounterScale.WAVE_COST*reinforcementWaves;}
        public int battlePoints(){return Math.addExact(budget,reservePoints());}
        public Config(int budget,Map<String,Role> roles) {
            this(budget,roles,defaultRetainedCost(roles),null,List.of(),null);
        }
        public Config(int budget,Map<String,Role> roles,int retainedCost,String leadRole) {
            this(budget,roles,retainedCost,leadRole,List.of(),null);
        }
        /** An ordinary template enemy should never be valued as a boss. */
        public static int defaultRetainedCost(Map<String,Role> roles) {
            if(roles.containsKey("melee"))return roles.get("melee").cost();
            return roles.values().stream().filter(r->!r.name().equals("boss")).mapToInt(Role::cost).min().orElse(1);
        }
        public Config {
            if(sizeBonus<0 || sizeBonus>=budget || reinforcementWaves<0 || reinforcementWaves>2)
                throw new IllegalArgumentException("Invalid encounter size bonus or reserve");
            Math.addExact(budget,EncounterScale.WAVE_COST*reinforcementWaves);
            if(budget<1)throw new IllegalArgumentException("Encounter budget needs a positive point budget");
            if(retainedCost<1)throw new IllegalArgumentException("Retained threat cost must be positive");
            roles=Map.copyOf(roles);
            if(leadRole!=null && (!roles.containsKey(leadRole) || roles.get(leadRole).cost()>budget))
                throw new IllegalArgumentException("Missing or unaffordable lead role: "+leadRole);
            if(roles.isEmpty())throw new IllegalArgumentException("Encounter budget needs at least one role");
            if(roles.entrySet().stream().anyMatch(e->!e.getKey().equals(e.getValue().name())))
                throw new IllegalArgumentException("Encounter role and pool key must match");
            if(!ROLES.containsAll(roles.keySet()))throw new IllegalArgumentException("Encounter budget contains an unknown role");
            openingRoles=List.copyOf(openingRoles);
            if(!openingRoles.isEmpty()) {
                boolean boss=roles.containsKey("boss");
                int base=sizeBonus==EncounterScale.L.bonus()?10:sizeBonus==EncounterScale.X.bonus()?13:0;
                if(base==0 || openingRoles.size()!=base+(boss?1:0) || !openingRoles.get(0).equals(leadRole)
                        || !openingRoles.get(0).equals(boss?"boss":"elite")
                        || Collections.frequency(openingRoles,"boss")!=(boss?1:0)
                        || Collections.frequency(openingRoles,"elite")!=2
                        || !openingRoles.containsAll(List.of("melee","ranged")))
                    throw new IllegalArgumentException("Invalid large opening ranks");
                long cost=0;
                for(var name:openingRoles) {
                    var role=roles.get(name);
                    if(role==null || !role.environments().isEmpty() || Collections.frequency(openingRoles,name)>role.cap())
                        throw new IllegalArgumentException("Unavailable opening role "+name);
                    cost+=role.cost();
                }
                if(cost>budget)throw new IllegalArgumentException("Unaffordable opening ranks");
            }
            mechanics=List.copyOf(mechanics);
            if(mechanics.stream().anyMatch(m->m==null || !m.matches("[a-z0-9_]+"))
                    || mechanics.size()!=new HashSet<>(mechanics).size())
                throw new IllegalArgumentException("Mechanic draw pool needs unique mechanic ids");
            if(mechanicNoneWeight!=null && mechanicNoneWeight<1)throw new IllegalArgumentException("Mechanic none-weight must be positive");
        }
        public int noneWeight(MechanicRegistry registry) {
            return mechanicNoneWeight==null ? registry.noneWeight() : mechanicNoneWeight;
        }
        public Role role(String name){return roles.get(name);}
    }

    /**
     * Selected squad: points used, threats folded in, the deterministic mob list, its role per
     * draw, the mechanic ids per squad member, the mechanic totals and the points spent on them.
     */
    public record Plan(int budget,int usedBudget,int pointsDeducted,List<String> squad,List<String> squadRoles,
                       Map<String,Integer> byRole,List<List<String>> squadMechanics,Map<String,Integer> byMechanic,
                       int mechanicPoints,List<Integer> memberFees,List<Integer> guards,List<Integer> symbionts,
                       MechanicRegistry registry) {
        public Plan placed(Config cfg,int size,java.util.function.BiPredicate<Integer,Integer> inRange) {
            return placed(cfg,size,inRange,inRange);
        }

        /** Ordinary placement commits a prefix. Sector placement can skip blocked ranks. A guardian without any legal nearby ally loses its
         * guard ability and cost; a symbiont without an in-range partner loses its mechanic and
         * cost. Never replace the failed draw with a new one. */
        public Plan placed(Config cfg,int size,java.util.function.BiPredicate<Integer,Integer> guardRange,
                           java.util.function.BiPredicate<Integer,Integer> symbiosisRange) {
            if(size<0 || size>squad.size())throw new IllegalArgumentException("Invalid placed count "+size);
            return placedSlots(cfg,java.util.stream.IntStream.range(0,size).boxed().toList(),guardRange,symbiosisRange);
        }

        /** Slots are in original draw order. Distance tests refer to the compacted live list. */
        public Plan placedSlots(Config cfg,List<Integer> slots,java.util.function.BiPredicate<Integer,Integer> guardRange,
                                java.util.function.BiPredicate<Integer,Integer> symbiosisRange) {
            int previous=-1;
            for(int i:slots) {
                if(i<=previous || i>=squad.size())throw new IllegalArgumentException("Invalid placed slot "+i);
                previous=i;
            }
            // Only a previously paid third link can be reused during settlement.
            int extras=0;
            int[] linked=new int[guards.size()];
            for(int g:guards)if(g>=0 && ++linked[g]==MechanicRegistry.MAX_GUARDED_UNITS)extras++;
            return settle(cfg,pointsDeducted,slots.stream().map(squad::get).toList(),
                    slots.stream().map(squadRoles::get).toList(),slots.stream().map(squadMechanics::get).toList(),registry,guardRange,symbiosisRange,extras);
        }
    }

    private static Plan settle(Config cfg,int deducted,List<String> squad,List<String> roles,
                               List<List<String>> assigned,MechanicRegistry registry,
                               java.util.function.BiPredicate<Integer,Integer> guardRange,
                               java.util.function.BiPredicate<Integer,Integer> symbiosisRange,int extras) {
        int size=squad.size();
        var links=new ArrayList<>(Collections.nCopies(size,-1));
        var eligible=new ArrayList<Integer>();
        var guardians=new ArrayList<Integer>();
        var symbionts=new ArrayList<Integer>();
        for(int i=0;i<size;i++) {
            var ids=assigned.get(i);
            if(ids.contains("guard"))guardians.add(i);
            else if(registry.nativeCount(squad.get(i))+ids.size()<MechanicRegistry.MAX_ACTIVE
                    && !roles.get(i).equals("boss"))eligible.add(i);
            if(ids.contains("symbiosis"))symbionts.add(i);
        }
        // Round-robin coverage. The third pass may only use points reserved during selection.
        var targets=new int[size];
        for(int pass=0;pass<MechanicRegistry.MAX_GUARDED_UNITS;pass++)for(int g:guardians) {
            if(targets[g]!=pass || (pass+1==MechanicRegistry.MAX_GUARDED_UNITS && extras==0))continue;
            for(int i:eligible) {
                if(links.get(i)>=0 || !guardRange.test(g,i))continue;
                if(!canReceiveGuard(registry,assigned.get(i)))continue;
                links.set(i,g);
                if(++targets[g]==MechanicRegistry.MAX_GUARDED_UNITS)extras--;
                break;
            }
        }
        // Symbiosis pairs are 1:1. Members pair in squad order with the first in-range partner;
        // an unpaired symbiont loses the mechanic and its cost, exactly like a lonely guardian.
        var partners=new int[size];
        java.util.Arrays.fill(partners,-1);
        for(int i=0;i<size;i++) {
            if(!symbionts.contains(i) || partners[i]>=0)continue;
            for(int j: symbionts) {
                if(j<=i || partners[j]>=0)continue;
                if(!symbiosisRange.test(i,j))continue;
                if(!canReceiveSymbiosis(registry,assigned.get(i)) || !canReceiveSymbiosis(registry,assigned.get(j)))continue;
                partners[i]=j;
                partners[j]=i;
                break;
            }
        }
        var finalIds=new ArrayList<List<String>>();
        var fees=new ArrayList<Integer>();
        var counts=new TreeMap<String,Integer>();
        var byMechanic=new TreeMap<String,Integer>();
        int total=deducted,mechanicPoints=0;
        for(int i=0;i<size;i++) {
            var ids=assigned.get(i);
            if(ids.contains("guard") && targets[i]==0)ids=ids.stream().filter(id->!id.equals("guard")).toList();
            if(ids.contains("symbiosis") && partners[i]<0)ids=ids.stream().filter(id->!id.equals("symbiosis")).toList();
            int fee=targets[i]==MechanicRegistry.MAX_GUARDED_UNITS?MechanicRegistry.THIRD_LINK_COST:0;
            for(int slot=0;slot<ids.size();slot++) {
                String id=ids.get(slot);
                fee=Math.addExact(fee,Math.toIntExact(registry.price(id,ids.subList(0,slot))));
                byMechanic.merge(id,1,Integer::sum);
            }
            finalIds.add(ids);
            fees.add(fee);
            counts.merge(roles.get(i),1,Integer::sum);
            mechanicPoints=Math.addExact(mechanicPoints,fee);
            total=Math.addExact(total,Math.addExact(cfg.role(roles.get(i)).cost(),fee));
        }
        if(total>cfg.budget())throw new IllegalStateException("Encounter exceeded shared budget");
        var partnerList=new ArrayList<Integer>(size);
        for(int p:partners)partnerList.add(p);
        return new Plan(cfg.budget(),total,deducted,List.copyOf(squad),List.copyOf(roles),Map.copyOf(counts),
                List.copyOf(finalIds),Map.copyOf(byMechanic),mechanicPoints,List.copyOf(fees),List.copyOf(links),
                List.copyOf(partnerList),registry);
    }

    private static boolean canReceiveGuard(MechanicRegistry registry,List<String> assigned) {
        return registry.def("guard")!=null && assigned.stream().noneMatch(id->registry.conflicts("guard",id));
    }

    private static boolean canReceiveSymbiosis(MechanicRegistry registry,List<String> assigned) {
        return registry.def("symbiosis")!=null && assigned.contains("symbiosis")
                && assigned.stream().noneMatch(id->!id.equals("symbiosis") && registry.conflicts("symbiosis",id));
    }

    private EncounterBudget(){}

    // Separate, mixed streams: sharing low seed bits across both modulo operations
    // makes half the candidates unreachable in two even-sized pools.
    private static SplittableRandom stream(long seed,int draw,long salt) {
        return new SplittableRandom((seed ^ salt) + 0x9E3779B97F4A7C15L * draw);
    }

    private static Role weightedRole(List<Role> affordable,long pick) {
        for(var role:affordable) {
            if(pick<role.weight())return role;
            pick-=role.weight();
        }
        throw new IllegalStateException("Weighted role draw outside the affordable pool");
    }

    /** Budget config for the tier, or null when the tier keeps the plain roster behavior. */
    public static Config configFor(DungeonSpec spec,int tier){return spec.encounterBudget().getOrDefault(tier,null);}

    /** Environment key for an island plan: water/void/interior surfaces restrict aquatic, aerial and indoor picks. */
    public static String environmentKey(DungeonSpec spec) {
        var e=spec.environment();
        if(e==null)return "default";
        if(e.surface()==IslandPlan.Surface.WATER)return "water";
        if(e.surface()==IslandPlan.Surface.VOID)return "void";
        if(e.entryMode().interior())return "interior";
        return "default";
    }

    /**
     * Deterministic squad composition within the point budget. Kept hostile template mobs each
     * consume the configured retained cost before any draw. An optional leader takes the
     * first slot only if eligible and affordable. Subsequent draws are weighted among roles that
     * are eligible for the environment, still have cap room and an affordable cost; the loop
     * under-fills when the budget runs out, every affordable role is capped, or the position
     * count is reached. Same seed, same deduction input, environment and position count always
     * yield the same squad.
     * <p>Mechanic assignment happens in the same stage and the same budget: after a member is
     * drawn, up to two mechanic slots (one for ordinary roles, two for elites, minus the mob's
     * counted native abilities) are filled by weighted draws that include a "none" outcome.
     * Every mechanic pays its registry cost, conflicts are respected and synergy surcharges are
     * charged when both partners land on the same mob. Same seed and registry yield the same
     * assignment.</p>
     */
    public static Plan select(Config cfg,long seed,int keptHostileThreats,int positionCount) {
        return select(cfg,seed,keptHostileThreats,positionCount,"default");
    }

    public static Plan select(Config cfg,long seed,int keptHostileThreats,int positionCount,String environment) {
        return select(cfg,seed,keptHostileThreats,positionCount,environment,MechanicRegistry.EMPTY);
    }

    public static Plan select(Config cfg,long seed,int keptHostileThreats,int positionCount,String environment,
                              MechanicRegistry registry) {
        EncounterPolicy.validateBudget(cfg);
        if(registry==null)registry=MechanicRegistry.EMPTY;
        if(keptHostileThreats<0)throw new IllegalArgumentException("Negative hostile threat count");
        if(positionCount<0)throw new IllegalArgumentException("Negative position count");
        if(environment==null || !ENVIRONMENTS.contains(environment))throw new IllegalArgumentException("Unknown environment "+environment);
        int deducted=(int)Math.min(cfg.budget(),(long)keptHostileThreats*cfg.retainedCost());
        int remaining=cfg.budget()-deducted;
        // Reserve the ordinary ranks before rolling any abilities. Keep one variable slot.
        // Retained hostiles consume points AND capacity. Safe starts and leader priority win.
        var ranks=EncounterScale.formation(cfg);
        int reserved=0,required=0;
        if(!ranks.isEmpty()) {
            positionCount=Math.min(positionCount,Math.max(0,ranks.size()+(cfg.garrison()==null?1:0)-keptHostileThreats));
            var needed=new HashMap<String,Integer>();
            for(String name:ranks) {
                Role role=cfg.role(name);
                if(required==positionCount || role==null || !role.eligibleFor(environment)
                        || needed.merge(name,1,Integer::sum)>role.cap() || role.cost()>remaining-reserved)break;
                required++;
                reserved+=role.cost();
            }
        }
        // A blocked position must not silently turn its body cost into more
        // abilities for the remaining members. Keep legacy rolls reproducible.
        if(cfg.garrison()!=null&&cfg.garrison().dense())
            remaining=Math.min(remaining,reserved+cfg.garrison().mechanics);
        var squad=new ArrayList<String>();
        var squadRoles=new ArrayList<String>();
        var squadMechanics=new ArrayList<List<String>>();
        var counts=new TreeMap<String,Integer>();
        int noneWeight=cfg.noneWeight(registry);
        int draw=0;
        int guardCount=0,linkCandidates=0,extras=0;
        while(squad.size()<positionCount && remaining>0) {
            var affordable=new ArrayList<Role>();
            long totalWeight=0;
            var names=new TreeSet<>(cfg.roles().keySet()); // deterministic role order regardless of map ordering
            for(var name:names) {
                var role=cfg.roles().get(name);
                if(role.eligibleFor(environment) && role.cost()<=remaining && counts.getOrDefault(name,0)<role.cap()) {
                    affordable.add(role);totalWeight+=role.weight();
                }
            }
            if(affordable.isEmpty())break; // under-fill: budget too small, environment excluded or every role capped
            Role chosen=draw<required ? cfg.role(ranks.get(draw))
                    : draw==0 && cfg.leadRole()!=null ? cfg.role(cfg.leadRole()) : null;
            if(draw<required)reserved-=chosen.cost();
            if(chosen==null || !affordable.contains(chosen)) {
                chosen=weightedRole(affordable,stream(seed,draw,0x94D049BB133111EBL).nextLong(totalWeight));
            }
            String entity=chosen.pick(seed,draw);
            squad.add(entity);
            squadRoles.add(chosen.name());
            counts.merge(chosen.name(),1,Integer::sum);
            remaining-=chosen.cost();
            // Mechanic assignment for this member: shared budget, deterministic, capped per role.
            int limit=switch(chosen.name()) {
                case "boss" -> 0;
                case "elite" -> MechanicRegistry.MAX_ACTIVE;
                default -> 1;
            };
            int mechanicCap=Math.max(0,limit-registry.nativeCount(entity));
            var assigned=new ArrayList<String>();
            for(int slot=0;slot<mechanicCap && remaining>0;slot++) {
                var candidates=new ArrayList<MechanicRegistry.Def>();
                for(var id:cfg.mechanics()) {
                    var def=registry.def(id);
                    if(def==null || !def.allowedFor(chosen.name()))continue;
                    // Do not charge a split parent for transient effects or links that cannot migrate.
                    if(SpecialMobCompat.isFamilyRoot(entity) && !SpecialMobCompat.transferable(id))continue;
                    if(registry.price(id,assigned)<=remaining-reserved)candidates.add(def);
                }
                if(candidates.isEmpty())break;
                long total=noneWeight;
                for(var def:candidates)total+=def.weight();
                long pick=stream(seed,draw,0x6A09E667F3BCC909L+0x9E3779B97F4A7C15L*slot).nextLong(total);
                if(pick<noneWeight)break; // zero-mechanic outcome keeps plain mobs common
                pick-=noneWeight;
                MechanicRegistry.Def mechanic=null;
                for(var def:candidates) {
                    if(pick<def.weight()){mechanic=def;break;}
                    pick-=def.weight();
                }
                if(mechanic==null)break;
                remaining-=Math.toIntExact(registry.price(mechanic.id(),assigned));
                assigned.add(mechanic.id());
            }
            squadMechanics.add(List.copyOf(assigned));
            if(assigned.contains("guard"))guardCount++;
            else if(!chosen.name().equals("boss") && registry.nativeCount(entity)+assigned.size()<MechanicRegistry.MAX_ACTIVE
                    && canReceiveGuard(registry,assigned))linkCandidates++;
            // Reserve before drawing another mob. A second guardian gets first coverage
            // before a third link, so release a reservation if the squad changes.
            int available=remaining+extras*MechanicRegistry.THIRD_LINK_COST;
            int wanted=Math.min(guardCount,Math.max(0,linkCandidates-2*guardCount));
            extras=Math.min(wanted,(available-reserved)/MechanicRegistry.THIRD_LINK_COST);
            remaining=available-extras*MechanicRegistry.THIRD_LINK_COST;
            draw++;
        }
        return settle(cfg,deducted,squad,squadRoles,squadMechanics,registry,(g,i)->true,(g,i)->true,extras);
    }
}
