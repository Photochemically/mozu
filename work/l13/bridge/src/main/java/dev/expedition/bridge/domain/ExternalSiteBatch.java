package dev.expedition.bridge.domain;

import java.util.*;

/** Versioned candidate expansion. No new tickets for biome aliases or single-tier fixtures. */
public final class ExternalSiteBatch {
    private ExternalSiteBatch(){}
    public static final String VERSION="external_sites_v1";
    public static final String VERSION_2="external_sites_v2";
    public static final String VERSION_3="external_sites_v3";
    public static final String VERSION_4="external_sites_v4";
    public static final String VERSION_10="external_sites_v10";
    public static final String VERSION_11="external_sites_v11";
    public static final String VERSION_9="external_sites_v9";
    public static final String VERSION_8="external_sites_v8";
    public static final String VERSION_7="external_sites_v7";
    public static final String VERSION_6="external_sites_v6";
    public static final String VERSION_5="external_sites_v5";
    private static final String PREFIX="expedition_bridge:external_v1/";
    private static final Set<Integer> TIERS=Set.of(1,2,3,4,5);
    private static final Map<Integer,List<String>> HOSTILE=Map.of(2,List.of(EncounterPolicy.HOSTILE_ONLY),
            3,List.of(EncounterPolicy.HOSTILE_ONLY),4,List.of(EncounterPolicy.HOSTILE_ONLY),5,List.of(EncounterPolicy.HOSTILE_ONLY));

    // Keep the original class probabilities exact. 210 is the LCM of 15,14,3,2.
    private enum Size {
        S(13,15,55,45,35,27,20), M(13,14,30,34,35,36,35),
        L(3,3,12,16,22,26,30), X(2,2,3,5,8,11,15);
        final int original;
        final int[] percent;
        final List<Integer> weights;
        Size(int original,int expanded,int... percent) {
            this.original=original;
            this.percent=percent;
            this.weights=Arrays.stream(percent).map(v->v*210/expanded).boxed().toList();
        }
        List<Integer> weights(boolean towers,boolean hounds) {
            if(!towers)return weights;
            // S18 M14 L3 X2. Use 126 for an exact common denominator.
            int count=switch(this){case S->hounds?19:18;case M->14;default->original;};
            int scale=hounds?798:126; // V3: lcm(19,14,3,2)
            return Arrays.stream(percent).map(p->p*scale/count).boxed().toList();
        }
        boolean matches(DungeonSpec spec,long[] totals) {
            for(int i=0;i<5;i++)if(100L*original*spec.tierWeight(i+1)!=totals[i]*percent[i])return false;
            return true;
        }
        List<Integer> fleetWeights(boolean dark){
            int count=switch(this){case S->19;case M->dark?19:18;default->original;};
            return Arrays.stream(percent).map(p->p*342/count).boxed().toList();
        }
    }

    public static boolean includes(TowerRoutes route) {
        return route==TowerRoutes.CARAVAN || route==TowerRoutes.LEAF || route==TowerRoutes.SPRUCE;
    }
    public static boolean includes(TowerRoutes route,boolean towers) {
        return includes(route)||towers&&(route==TowerRoutes.MAIN||route==TowerRoutes.SAND||route==TowerRoutes.FIREWELL);
    }
    private static String id(String target){
        if(BicPilot.HOUNDS.target.equals(target))return "expedition_bridge:external_v3/mound_of_hounds";
        boolean second=ApoTowerPilot.MAIN.target.equals(target)||ApoTowerPilot.SAND.target.equals(target)||BicPilot.FIREWELL.target.equals(target);
        return (second?"expedition_bridge:external_v2/":PREFIX)+target.substring(target.indexOf(':')+1);
    }

    /** Check the saved identity without consulting today's pool or replacing a saved combat recipe. */
    static boolean identity(String id,DungeonSpec.Provider provider,String target) {
        if(PumpkinSite.ID.equals(id))return provider==DungeonSpec.Provider.BIC && BicPilot.PUMPKIN.target.equals(target);
        if(DarkSite.target(target))return provider==DungeonSpec.Provider.BIC && DarkSite.ID.equals(id);
        FleetSite site=FleetSite.find(target);
        if(site!=null)return site.id.equals(id)&&provider==site.provider();
        if(provider!=DungeonSpec.Provider.APOTHEOSIS && provider!=DungeonSpec.Provider.BIC)return false;
        if(!id.equals(id(target)))return false;
        return provider==DungeonSpec.Provider.BIC && (BicPilot.CARAVAN.target.equals(target)||BicPilot.FIREWELL.target.equals(target)
                || BicPilot.HOUNDS.target.equals(target))
                || provider==DungeonSpec.Provider.APOTHEOSIS &&
                ApoTowerPilot.forTarget(target)!=null;
    }
    public static boolean candidate(DungeonSpec spec){return identity(spec.id(),spec.provider(),spec.target());}

    private static EncounterBudget.Config budget(int tier,boolean caravan,boolean well,boolean hound,FleetSite fleet) {
        var roles=new HashMap<String,EncounterBudget.Role>();
        roles.put("melee",new EncounterBudget.Role("melee",1,2,4,List.of("minecraft:zombie")));
        if(tier>=3)roles.put("ranged",new EncounterBudget.Role("ranged",2,2,2,List.of("minecraft:skeleton")));
        if(tier>=4)roles.put("elite",new EncounterBudget.Role("elite",4,2,tier==4?1:2,
                List.of("born_in_chaos_v1:skeleton_thrasher")));
        int waves=tier<4?0:tier-3;
        int points=switch(tier){case 2->3;case 3->7;case 4->15;case 5->24;default->throw new IllegalArgumentException();};
        var size=caravan||fleet!=null?EncounterScale.M:EncounterScale.S;
        if(well)points+=2; // Pay for the native firelights before choosing the opening leader.
        int retained=hound?2:well?SpecialMobCompat.minimumCost("melee",SpecialMobCompat.FIRELIGHT):caravan?tier:1;
        var mechanics=tier<4?List.<String>of():List.of("armor","tough","frenzy");
        var result=new EncounterBudget.Config(fleet==null?size.opening(points,tier,waves):fleet.opening(tier),
                roles,fleet==null?retained:fleet.cost(),
                tier>=4?"elite":tier==3?"ranged":"melee",mechanics,tier>=4?4:null,size.bonus(),waves);
        EncounterScale.validatePool(tier,result);
        EncounterPolicy.validateBudget(result);
        return result;
    }

    public static DungeonSpec spec(TowerRoutes route) {
        return spec(route,false);
    }
    public static DungeonSpec spec(TowerRoutes route,boolean towers) {
        return spec(route,towers,false);
    }
    public static DungeonSpec spec(TowerRoutes route,boolean towers,boolean hounds) {
        if(hounds&&!towers || !(includes(route,towers)||hounds&&route==TowerRoutes.HOUNDS))
            throw new IllegalArgumentException("Unreviewed external site "+route);
        var original=route.destination;
        boolean caravan=route==TowerRoutes.CARAVAN;
        var budgets=new TreeMap<Integer,EncounterBudget.Config>();
        for(int tier=2;tier<=5;tier++)budgets.put(tier,budget(tier,caravan,route==TowerRoutes.FIREWELL,route==TowerRoutes.HOUNDS,null));
        return new DungeonSpec(id(original.target()),original.provider(),original.target(),TIERS,1,
                original.environment(),1,(caravan?Size.M:Size.S).weights(towers,hounds),HOSTILE,Map.of(),budgets);
    }

    public static DungeonSpec fleet(FleetSite site){
        return fleet(site,false);
    }
    private static DungeonSpec fleet(FleetSite site,boolean dark){
        var budgets=new TreeMap<Integer,EncounterBudget.Config>();
        for(int tier=2;tier<=5;tier++)budgets.put(tier,budget(tier,false,false,false,site));
        return new DungeonSpec(site.id,site.provider(),site.target,TIERS,1,site.environment(),site.exits(),
                Size.M.fleetWeights(dark),HOSTILE,Map.of(),budgets);
    }
    public static DungeonSpec dark(){
        var budgets=new TreeMap<Integer,EncounterBudget.Config>();
        for(int tier=2;tier<=5;tier++){
            var base=budget(tier,false,false,false,FleetSite.LOOKOUT);
            var cfg=new EncounterBudget.Config(DarkSite.opening(tier),base.roles(),DarkSite.cost(tier),
                    base.leadRole(),tier>=4?List.of("armor","tough","frenzy"):List.of(),tier>=4?4:null,
                    EncounterScale.M.bonus(),base.reinforcementWaves());
            EncounterScale.validatePool(tier,cfg);
            EncounterPolicy.validateBudget(cfg);
            budgets.put(tier,cfg);
        }
        return new DungeonSpec(DarkSite.ID,DungeonSpec.Provider.BIC,BicPilot.DARK_TOWER.target,TIERS,1,
                BicPilot.ENVIRONMENT,1,Size.M.fleetWeights(true),HOSTILE,Map.of(),budgets);
    }
    /** Fail on a changed balance table instead of silently replacing pack-specific weights. */
    public static List<DungeonSpec> expand(List<DungeonSpec> base) {
        return expand(base,false);
    }
    public static List<DungeonSpec> expand(List<DungeonSpec> base,boolean towers) {
        return expand(base,towers,false);
    }
    static List<DungeonSpec> expand(List<DungeonSpec> base,boolean towers,boolean hounds) {
        return expand(base,towers,hounds,false);
    }
    static List<DungeonSpec> expand(List<DungeonSpec> base,boolean towers,boolean hounds,boolean fleet) {
        return expand(base,towers,hounds,fleet,false);
    }
    static List<DungeonSpec> expand(List<DungeonSpec> base,boolean towers,boolean hounds,boolean fleet,boolean dark) {
        return expand(base,towers,hounds,fleet,dark,false);
    }
    private static final class PumpkinGuards {
        static final Map<Integer,EncounterBudget.Config> BY_TIER=pumpkinBudgets();
    }
    private static Map<Integer,EncounterBudget.Config> pumpkinBudgets(){
        var budgets=new TreeMap<Integer,EncounterBudget.Config>();
        for(int tier=2;tier<=5;tier++){
            var base=budget(tier,false,false,false,null);
            // V has a native battle after the guards. Do not stack generic waves on top of its followers.
            if(tier==5)base=new EncounterBudget.Config(26-PumpkinSite.BOSS_POINTS,base.roles(),1,base.leadRole(),
                    base.mechanics(),base.mechanicNoneWeight(),0,0);
            EncounterScale.validatePool(tier,base);
            budgets.put(tier,base);
        }
        return Map.copyOf(budgets);
    }
    static boolean matchesPumpkin(Map<Integer,List<String>> encounters,Map<Integer,EncounterBudget.Config> budgets){
        return HOSTILE.equals(encounters) && PumpkinGuards.BY_TIER.equals(budgets);
    }
    public static DungeonSpec pumpkin(){
        return new DungeonSpec(PumpkinSite.ID,DungeonSpec.Provider.BIC,BicPilot.PUMPKIN.target,TIERS,1,
                BicPilot.ENVIRONMENT,1,PumpkinSite.WEIGHTS,HOSTILE,Map.of(),PumpkinGuards.BY_TIER);
    }
    static List<DungeonSpec> withPumpkin(List<DungeonSpec> previous){
        // Only S changes, 19 * 420 == 20 * 399. Do not classify maps by a single tier.
        var original=Arrays.stream(Size.S.percent).map(p->p*420).boxed().toList();
        var out=new ArrayList<DungeonSpec>();
        int count=0;
        for(var e:previous){
            if(!original.equals(e.tierWeights())){out.add(e);continue;}
            count++;
            out.add(new DungeonSpec(e.id(),e.provider(),e.target(),e.tiers(),e.weight(),e.environment(),e.exits(),
                    PumpkinSite.WEIGHTS,e.encounters(),e.encounterReplacements(),e.encounterBudget(),e.encounterSites()));
        }
        out.add(pumpkin());
        if(count!=19 || out.size()!=51 || out.stream().map(DungeonSpec::target).distinct().count()!=51)
            throw new IllegalArgumentException("Invalid small site batch");
        return List.copyOf(out);
    }
    static List<DungeonSpec> withKeep(List<DungeonSpec> previous){
        // Seven equal X tickets. Scale the other classes by seven to avoid rounding drift.
        var out=new ArrayList<DungeonSpec>();
        var giant=SkySite.CHALLENGER.spec().tierWeights();
        for(var e:previous){
            var weights=e.tierWeights().stream().map(w->w*(e.tierWeights().equals(giant)?6:7)).toList();
            out.add(new DungeonSpec(e.id(),e.provider(),e.target(),e.tiers(),e.weight(),e.environment(),e.exits(),
                    weights,e.encounters(),e.encounterReplacements(),e.encounterBudget(),e.encounterSites()));
        }
        out.add(KayraSite.spec());
        for(int i=1;i<=5;i++){
            int t=i;
            if(out.size()!=50||out.stream().mapToInt(e->e.tierWeight(t)).sum()!=798000)
                throw new IllegalArgumentException("Keep tier weights changed");
        }
        return List.copyOf(out);
    }
    static List<DungeonSpec> withAirships(List<DungeonSpec> previous){
        // Same 114000 tickets. Split the large group five ways and the huge group six ways.
        var out=new ArrayList<DungeonSpec>();
        var large=Arrays.stream(Size.L.percent).map(p->380*p).boxed().toList();
        for(var e:previous){
            var weights=e.tierWeights().equals(AviarySite.spec().tierWeights())?SkySite.CHALLENGER.spec().tierWeights():
                    e.tierWeights().equals(large)?SkySite.RIDER.spec().tierWeights():e.tierWeights();
            out.add(new DungeonSpec(e.id(),e.provider(),e.target(),e.tiers(),e.weight(),e.environment(),e.exits(),
                    weights,e.encounters(),e.encounterReplacements(),e.encounterBudget(),e.encounterSites()));
        }
        for(var ship:SkySite.values())out.add(ship.spec());
        for(int i=1;i<=5;i++){
            int t=i;
            if(out.size()!=49||out.stream().mapToInt(e->e.tierWeight(t)).sum()!=114000)
                throw new IllegalArgumentException("Airship tier weights changed");
        }
        return List.copyOf(out);
    }
    static List<DungeonSpec> withAviary(List<DungeonSpec> previous){
        // Multiply non-X tickets by five, X by four. The fifth X takes exactly one fifth of its class.
        var out=new ArrayList<DungeonSpec>();
        for(var e:previous){
            int factor=e.tierWeights().equals(MiningSite.spec().tierWeights())?4:5;
            out.add(new DungeonSpec(e.id(),e.provider(),e.target(),e.tiers(),e.weight(),e.environment(),e.exits(),
                    e.tierWeights().stream().map(w->Math.multiplyExact(w,factor)).toList(),e.encounters(),
                    e.encounterReplacements(),e.encounterBudget(),e.encounterSites()));
        }
        out.add(AviarySite.spec());
        for(int tier=1;tier<=5;tier++){
            int t=tier;
            if(out.size()!=46||out.stream().mapToInt(e->e.tierWeight(t)).sum()!=114000)
                throw new IllegalArgumentException("Invalid aviary expansion weights");
        }
        return List.copyOf(out);
    }
    static List<DungeonSpec> withMine(List<DungeonSpec> previous){
        // V7: 19 small, 19 medium, 3 large, 4 huge. 228 is their least common multiple.
        var out=new ArrayList<DungeonSpec>();
        for(var e:previous){
            var weights=e.tierWeights().equals(FoundrySite.spec().tierWeights())?MiningSite.spec().tierWeights()
                    :e.tierWeights().stream().map(w->Math.multiplyExact(w,2)/3).toList();
            out.add(new DungeonSpec(e.id(),e.provider(),e.target(),e.tiers(),e.weight(),e.environment(),e.exits(),
                    weights,e.encounters(),e.encounterReplacements(),e.encounterBudget(),e.encounterSites()));
        }
        out.add(MiningSite.spec());
        for(int tier=1;tier<=5;tier++){
            int t=tier;
            if(out.size()!=45||out.stream().mapToInt(e->e.tierWeight(t)).sum()!=22800)
                throw new IllegalArgumentException("Invalid mine expansion weights");
        }
        return List.copyOf(out);
    }
    static List<DungeonSpec> expand(List<DungeonSpec> base,boolean towers,boolean hounds,boolean fleet,boolean dark,boolean foundry) {
        if(foundry&&!dark)throw new IllegalArgumentException("Foundry requires tower baseline");
        if(dark&&!fleet)throw new IllegalArgumentException("Dark tower requires fleet baseline");
        if(base.stream().map(DungeonSpec::target).distinct().count()!=base.size())
            throw new IllegalArgumentException("Duplicate baseline map");
        var totals=new long[5];
        for(var entry:base)for(int i=0;i<5;i++)totals[i]+=entry.tierWeight(i+1);
        var result=new ArrayList<DungeonSpec>();
        var counts=new EnumMap<Size,Integer>(Size.class);
        for(var e:base) {
            if(e.provider()!=DungeonSpec.Provider.WDA && e.provider()!=DungeonSpec.Provider.NATIVE || !TIERS.equals(e.tiers()))
                throw new IllegalArgumentException("Unexpected baseline candidate "+e.id());
            var size=Arrays.stream(Size.values()).filter(s->s.matches(e,totals)).findFirst()
                    .orElseThrow(()->new IllegalArgumentException("Unknown baseline weights for "+e.id()));
            counts.merge(size,1,Integer::sum);
            result.add(new DungeonSpec(e.id(),e.provider(),e.target(),e.tiers(),e.weight(),e.environment(),e.exits(),
                    foundry&&size==Size.X?FoundrySite.spec().tierWeights():fleet?size.fleetWeights(dark):size.weights(towers,hounds),e.encounters(),e.encounterReplacements(),e.encounterBudget(),e.encounterSites()));
        }
        for(var s:Size.values())if(counts.getOrDefault(s,0)!=s.original)
            throw new IllegalArgumentException("Incomplete baseline for "+s);
        for(var route:TowerRoutes.values())if(includes(route,towers)||hounds&&route==TowerRoutes.HOUNDS){
            var e=spec(route,towers,hounds);
            result.add(!fleet?e:new DungeonSpec(e.id(),e.provider(),e.target(),e.tiers(),1,e.environment(),1,
                    (route==TowerRoutes.CARAVAN?Size.M:Size.S).fleetWeights(dark),e.encounters(),e.encounterReplacements(),e.encounterBudget()));
        }
        if(fleet)for(var site:FleetSite.values())result.add(fleet(site,dark));
        if(dark)result.add(dark());
        if(foundry)result.add(FoundrySite.spec());
        if(result.stream().map(DungeonSpec::target).distinct().count()!=result.size())
            throw new IllegalArgumentException("Duplicate expanded map");
        return List.copyOf(result);
    }
}
