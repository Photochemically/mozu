package dev.expedition.bridge.domain;

import java.util.*;

/** Catalog-time limits. Selection snapshots store resolved numbers so a reload cannot add size twice. */
public enum EncounterScale {
    S(0), M(2), L(6), X(10);

    private final int bonus;
    EncounterScale(int bonus){this.bonus=bonus;}
    public int bonus(){return bonus;}
    public static final int WAVE_COST=3;
    public static int maxWaves(int tier){return tier==5?2:tier==4?1:0;}

    public int opening(int base,int tier,int waves) {
        if(base<1 || tier<2 || tier>5 || waves<0 || waves>maxWaves(tier))
            throw new IllegalArgumentException("Invalid battle budget or wave count for tier "+tier);
        int beforeSize=Math.subtractExact(base,waves*WAVE_COST);
        if(beforeSize<1)throw new IllegalArgumentException("Reserve leaves no opening budget");
        return Math.addExact(beforeSize,bonus);
    }

    // Columns are sectors. Read across the room once before adding the next rank.
    // Each sector gets melee and ranged pressure. Never concentrate the elites on the boss.
    private static final List<String> L4=List.of(
            "elite","melee","melee",
            "melee","ranged","ranged",
            "ranged","elite","melee",
            "melee");
    private static final List<String> L5=List.of(
            "boss","elite","melee",
            "melee","melee","elite",
            "ranged","ranged","ranged",
            "melee","melee");
    private static final List<String> X4=List.of(
            "elite","melee","melee","ranged",
            "melee","ranged","ranged","elite",
            "ranged","melee","melee","melee",
            "melee");
    private static final List<String> X5=List.of(
            "boss","elite","melee","melee",
            "melee","melee","elite","ranged",
            "ranged","ranged","ranged","melee",
            "melee","melee");

    static List<String> formation(EncounterBudget.Config cfg) {
        if(cfg.garrison()!=null)return cfg.garrison().ranks();
        if(!cfg.openingRoles().isEmpty())return cfg.openingRoles();
        if(cfg.role("elite")==null)return List.of();
        boolean boss=cfg.role("boss")!=null;
        if(cfg.sizeBonus()==L.bonus)return boss?L5:L4;
        if(cfg.sizeBonus()==X.bonus)return boss?X5:X4;
        return List.of();
    }

    /** A larger venue can buy more eligible members but never unlock a higher tier's pool. */
    public static void validatePool(int tier,EncounterBudget.Config cfg) {
        EncounterPolicy.validateBudget(cfg);
        if(tier<1 || tier>5 || cfg.reinforcementWaves()>maxWaves(tier))
            throw new IllegalArgumentException("Invalid encounter tier or wave count");
        for(var role:cfg.roles().values()) {
            int minimum=switch(role.name()) {
                case "melee" -> 2;
                case "ranged","mobile" -> 3;
                case "elite" -> 4;
                case "boss" -> 5;
                default -> throw new IllegalArgumentException("Unreviewed tier pool "+role.name());
            };
            if(tier<minimum)throw new IllegalArgumentException("Role "+role.name()+" outside tier "+tier);
            for(String id:role.entities()) {
                if((tier==2 && !id.equals("minecraft:zombie"))
                        || (tier==3 && !SpecialMobCompat.isReviewedTierThree(id)
                                && !Set.of("minecraft:zombie","minecraft:skeleton","minecraft:spider").contains(id)))
                    throw new IllegalArgumentException("Entity "+id+" outside tier "+tier);
            }
        }
        if(cfg.garrison()!=null) {
            var field=cfg.garrison();
            if(tier!=field.tier || cfg.sizeBonus()!=field.bonus || !cfg.openingRoles().isEmpty()
                    || cfg.reinforcementWaves()!=maxWaves(tier) || !field.ranks().get(0).equals(cfg.leadRole())
                    || !cfg.roles().keySet().equals(new HashSet<>(field.ranks()))
                    || cfg.roles().values().stream().anyMatch(r->r.cap()!=Collections.frequency(field.ranks(),r.name()))
                    || field.ranks().stream().mapToLong(r->cfg.role(r).cost()).sum()+field.mechanics!=cfg.budget())
                throw new IllegalArgumentException("Field rank or cost mismatch");
            if(tier>=4){
                requireSupport(cfg,"melee","minecraft:zombie",1);
                requireSupport(cfg,"ranged","minecraft:skeleton",2);
            }
        } else if(tier>=4 && (cfg.sizeBonus()==L.bonus || cfg.sizeBonus()==X.bonus)) {
            var ranks=formation(cfg);
            if(ranks.isEmpty() || (tier==5)!=(cfg.role("boss")!=null)
                    || !ranks.get(0).equals(cfg.leadRole()) || cfg.role("elite").cap()!=2)
                throw new IllegalArgumentException("Large encounters need two elites and the correct leader");
            long cost=0;
            for(String name:ranks) {
                var role=cfg.role(name);
                if(role==null || role.cap()<Collections.frequency(ranks,name) || !role.environments().isEmpty())
                    throw new IllegalArgumentException("Insufficient unconditional "+name+" slots in large encounter");
                cost+=role.cost();
            }
            if(cost>cfg.budget())throw new IllegalArgumentException("Large encounter cannot afford its base formation");
            requireSupport(cfg,"melee","minecraft:zombie",1);
            requireSupport(cfg,"ranged","minecraft:skeleton",2);
        } else if(cfg.reinforcementWaves()>0) {
            requireSupport(cfg,"melee","minecraft:zombie",1);
            requireSupport(cfg,"ranged","minecraft:skeleton",2);
        }
    }
    private static void requireSupport(EncounterBudget.Config cfg,String name,String id,int cost) {
        var role=cfg.role(name);
        if(role==null||role.cost()!=cost||!role.entities().contains(id))
            throw new IllegalArgumentException("Reinforcements need "+id+" at cost "+cost);
    }
}
