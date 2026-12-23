package dev.expedition.bridge.domain;

import java.util.*;

/** Immutable edition 1 profiles, used only by pinned field choices. A price change needs a new edition. */
public enum FieldGarrison {
    CAMP_II(2,0,10,0,0,0,0,0),
    CAMP_V(5,0,5,3,1,2,10,9),
    MEDIUM_II(2,2,12,0,0,0,0,0),
    MEDIUM_III(3,2,10,5,3,0,0,8),
    LARGE_IV(4,6,17,7,5,3,0,16),
    KEEP_II(2,10,18,0,0,0,0,0),
    KEEP_IV(4,10,24,12,7,4,0,18),
    GIANT_III(3,10,22,9,5,0,0,10),
    GIANT_V(5,10,30,15,8,6,12,26);

    public final int tier,bonus,mechanics;
    private final int boss;
    private final List<String> ranks;
    private final Map<String,EncounterBudget.Config> configurations=new java.util.concurrent.ConcurrentHashMap<>();
    private final int cost;
    FieldGarrison(int tier,int bonus,int melee,int ranged,int mobile,int elites,int boss,int mechanics){
        this.tier=tier;this.bonus=bonus;this.boss=boss;this.mechanics=mechanics;
        cost=melee+2*(ranged+mobile)+4*elites+boss;
        var ordered=new ArrayList<String>();
        if(boss>0)ordered.add("boss");
        ordered.addAll(Collections.nCopies(elites,"elite"));
        // Preserve all types when a site loses the last few positions.
        var pool=new ArrayList<String>();
        pool.addAll(Collections.nCopies(melee,"melee"));
        pool.addAll(Collections.nCopies(ranged,"ranged"));
        pool.addAll(Collections.nCopies(mobile,"mobile"));
        Collections.shuffle(pool,new Random(913L+cost));
        ordered.addAll(pool);
        ranks=List.copyOf(ordered);
    }
    public List<String> ranks(){return ranks;}
    public static FieldGarrison forMap(String target,int tier) {
        return switch(target) {
            case KayraSite.TARGET -> switch(tier){
                case 2->KEEP_II;case 3->GIANT_III;case 4->KEEP_IV;case 5->GIANT_V;default->null;
            };
            case "dungeons_arise:merchant_campsite" -> tier==2?CAMP_II:tier==5?CAMP_V:null;
            case "dungeons_arise:monastery","dungeons_arise:greenwood_pub" -> tier==2?MEDIUM_II:tier==3?MEDIUM_III:null;
            case "dungeons_arise:ceryneian_hind","dungeons_arise:plague_asylum","dungeons_arise:infested_temple" -> tier==4?LARGE_IV:null;
            case "dungeons_arise:thornborn_towers","dungeons_arise:shiraz_palace" -> tier==3?GIANT_III:tier==5?GIANT_V:null;
            default -> null;
        };
    }
    public EncounterBudget.Config config(String target) {
        if(forMap(target,tier)!=this)throw new IllegalArgumentException("Wrong field formation");
        return configurations.computeIfAbsent(target,this::create);
    }
    private EncounterBudget.Config create(String target) {
        boolean bruiser=target.endsWith(":plague_asylum")||target.endsWith(":shiraz_palace");
        var roles=new TreeMap<String,EncounterBudget.Role>();
        for(String role:ranks)roles.computeIfAbsent(role,k->new EncounterBudget.Role(k,
                switch(k){case "boss"->boss;case "elite"->4;case "melee"->1;default->2;},
                1, Collections.frequency(ranks,k),List.of(switch(k){
                    case "boss"->BossEncounter.CALLER;
                    case "elite"->"born_in_chaos_v1:"+(bruiser?"zombie_bruiser":"skeleton_thrasher");
                    case "mobile"->"minecraft:spider";
                    case "ranged"->"minecraft:skeleton";
                    default->"minecraft:zombie";
                })));
        List<String> effects=switch(tier) {
            case 3->List.of("armor","tough");
            case 4->List.of("armor","tough","guard","frenzy");
            case 5->List.of("armor","tough","guard","frenzy","strong","adaptation","symbiosis");
            default->List.of();
        };
        return new EncounterBudget.Config(cost+mechanics,roles,1,ranks.get(0),effects,4,bonus,
                EncounterScale.maxWaves(tier),List.of(),this);
    }
}
