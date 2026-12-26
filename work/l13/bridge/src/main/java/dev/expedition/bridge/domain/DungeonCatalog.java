package dev.expedition.bridge.domain;

import java.util.*;

/** Deterministic weighted choice; resource iteration order cannot change a seeded selection. */
public final class DungeonCatalog {
    public record Choice(int tier,DungeonSpec content,MechanicRegistry snapshot,String field,boolean dense) {
        // Existing serialized choices and test baselines default to the original edition.
        public Choice(int tier,DungeonSpec content,MechanicRegistry snapshot,String field){
            this(tier,content,snapshot,field,false);
        }
        public static Choice fresh(int tier,DungeonSpec spec,String field,MechanicRegistry registry){
            var original=FieldGarrison.forMap(spec.target(),tier);
            boolean expand=original!=null&&original.current(spec.target())!=original&&(!field.isEmpty()||KayraSite.selected(spec));
            return new Choice(tier,spec,null,field,expand).pin(registry);
        }
        public Choice(int tier,DungeonSpec content,MechanicRegistry snapshot){this(tier,content,snapshot,"");}
        public boolean hasHouse(){return FieldEdition.JOBS.contains(field);}
        public boolean watchesGarrison(){return !field.isEmpty()||KayraSite.selected(content);}
        public EncounterBudget.Config encounter(){
            var group=!watchesGarrison()?null:FieldGarrison.forMap(content.target(),tier);
            return group==null?EncounterBudget.configFor(content,tier):(dense?group.current(content.target()):group).config(content.target());
        }
        public Choice(int tier,DungeonSpec content){this(tier,content,null);}
        /** Older unbuilt choices acquire a registry exactly once before allocation. */
        public Choice pin(MechanicRegistry registry) {
            var cfg=encounter();
            if(snapshot!=null || cfg==null || cfg.mechanics().isEmpty())return this;
            return new Choice(tier,content,Objects.requireNonNull(registry),field,dense);
        }
        public Choice {
            FieldEdition.validate(field,content,tier);
            if(dense){
                var base=FieldGarrison.forMap(content.target(),tier);
                if(base==null||base.current(content.target())==base||field.isEmpty()&&!KayraSite.selected(content))
                    throw new IllegalArgumentException("Unknown garrison upgrade");
            }
            if(tier<1 || tier>5 || !content.tiers().contains(tier))throw new IllegalArgumentException("Content is not eligible for tier");
        }
    }
    private final boolean enabled;
    private final List<DungeonSpec> entries;
    private final List<Integer> unstableWeights;
    private final InstanceRespawnRoster respawnRoster;
    private final Map<NaturalEntryPlan.Type,List<DungeonSpec>> exclusive;
    private final MechanicRegistry mechanics;
    public DungeonCatalog(boolean enabled,Collection<DungeonSpec> entries,List<Integer> unstableWeights) {
        this(enabled,entries,unstableWeights,InstanceRespawnRoster.defaults());
    }
    public DungeonCatalog(boolean enabled,Collection<DungeonSpec> entries,List<Integer> unstableWeights,InstanceRespawnRoster respawnRoster) {
        this(enabled,entries,unstableWeights,respawnRoster,Map.of());
    }
    public DungeonCatalog(boolean enabled,Collection<DungeonSpec> entries,List<Integer> unstableWeights,InstanceRespawnRoster respawnRoster,
                          Map<NaturalEntryPlan.Type,List<String>> themes) {
        this(enabled,entries,unstableWeights,respawnRoster,themes,MechanicRegistry.EMPTY);
    }
    public DungeonCatalog(boolean enabled,Collection<DungeonSpec> entries,List<Integer> unstableWeights,InstanceRespawnRoster respawnRoster,
                          Map<NaturalEntryPlan.Type,List<String>> themes,MechanicRegistry mechanics) {
        this(enabled,entries,unstableWeights,respawnRoster,themes,mechanics,false);
    }

    private final boolean externalSites,towers,hounds,fleet,dark,pumpkin;
    public boolean routesPumpkin(){return enabled&&pumpkin;}
    public boolean routesDark(){return enabled&&dark;}
    public boolean routesFleet(){return enabled&&fleet;}
    public boolean routesHounds(){return enabled&&hounds;}
    public boolean routesTrappedTowers(){return enabled&&towers;}
    public boolean routesExternalSites(){return enabled && externalSites;}

    public DungeonCatalog(boolean enabled,Collection<DungeonSpec> entries,List<Integer> unstableWeights,InstanceRespawnRoster respawnRoster,
                          Map<NaturalEntryPlan.Type,List<String>> themes,MechanicRegistry mechanics,boolean externalSites) {
        this(enabled,entries,unstableWeights,respawnRoster,themes,mechanics,externalSites?ExternalSiteBatch.VERSION:null);
    }
    public DungeonCatalog(boolean enabled,Collection<DungeonSpec> entries,List<Integer> unstableWeights,InstanceRespawnRoster respawnRoster,
                          Map<NaturalEntryPlan.Type,List<String>> themes,MechanicRegistry mechanics,String version) {
        this(enabled,entries,unstableWeights,respawnRoster,themes,mechanics,version,"");
    }
    private final boolean fields;
    public boolean fields(){return enabled&&fields;}
    public DungeonCatalog(boolean enabled,Collection<DungeonSpec> entries,List<Integer> unstableWeights,InstanceRespawnRoster respawnRoster,
                          Map<NaturalEntryPlan.Type,List<String>> themes,MechanicRegistry mechanics,String version,String edition) {
        fields=FieldEdition.VERSION.equals(edition);
        if(!fields&&!edition.isEmpty())throw new IllegalArgumentException("Unknown field edition");
        this.enabled=enabled;
        this.externalSites=version!=null;
        pumpkin=ExternalSiteBatch.VERSION_11.equals(version);
        boolean keep=pumpkin||ExternalSiteBatch.VERSION_10.equals(version);
        boolean airships=keep||ExternalSiteBatch.VERSION_9.equals(version);
        boolean aviary=airships||ExternalSiteBatch.VERSION_8.equals(version);
        boolean mining=aviary||ExternalSiteBatch.VERSION_7.equals(version);
        boolean foundry=mining||ExternalSiteBatch.VERSION_6.equals(version);
        this.dark=foundry||ExternalSiteBatch.VERSION_5.equals(version);
        this.fleet=dark||ExternalSiteBatch.VERSION_4.equals(version);
        this.hounds=fleet||ExternalSiteBatch.VERSION_3.equals(version);
        this.towers=hounds||ExternalSiteBatch.VERSION_2.equals(version);
        if(externalSites&&!towers&&!ExternalSiteBatch.VERSION.equals(version))
            throw new IllegalArgumentException("Unknown external site batch");
        var baseline=entries.stream().sorted(Comparator.comparing(DungeonSpec::id)).toList();
        if(baseline.stream().anyMatch(entry->entry.provider()==DungeonSpec.Provider.BIC || entry.provider()==DungeonSpec.Provider.APOTHEOSIS))
            throw new IllegalArgumentException("External pilot must stay out of the selectable dungeon catalog");
        var expanded=externalSites?ExternalSiteBatch.expand(baseline,towers,hounds,fleet,dark,foundry):baseline;
        if(mining)expanded=ExternalSiteBatch.withMine(expanded);
        if(aviary)expanded=ExternalSiteBatch.withAviary(expanded);
        if(airships)expanded=ExternalSiteBatch.withAirships(expanded);
        if(keep)expanded=ExternalSiteBatch.withKeep(expanded);
        if(pumpkin)expanded=ExternalSiteBatch.withPumpkin(expanded);
        for(var entry:expanded)if(KayraSite.target(entry.target())&&!KayraSite.selected(entry))
            throw new IllegalArgumentException("Unverified keep layout");
        this.entries=expanded.stream().sorted(Comparator.comparing(DungeonSpec::id)).toList();
        for(var entry:this.entries)SkySite.validateSelection(entry);
        wdaTargets=this.entries.stream().filter(e->e.provider()==DungeonSpec.Provider.WDA)
                .map(DungeonSpec::target).collect(java.util.stream.Collectors.toUnmodifiableSet());
        this.unstableWeights=List.copyOf(unstableWeights);
        this.respawnRoster=Objects.requireNonNull(respawnRoster);
        this.mechanics=Objects.requireNonNull(mechanics);
        if(this.entries.stream().map(DungeonSpec::id).distinct().count()!=this.entries.size())throw new IllegalArgumentException("Duplicate content ID");
        if(!unstableWeights.isEmpty() && (unstableWeights.size()!=5 || unstableWeights.stream().anyMatch(w->w<0 || w>1_000_000)
                || unstableWeights.stream().mapToLong(Integer::longValue).sum()==0))throw new IllegalArgumentException("Need five nonnegative unstable weights");
        if(enabled && unstableWeights.isEmpty())throw new IllegalArgumentException("Explicit unstable tier weights required before enabling the catalog");
        // Every deliverable map keeps a positive weight in every tier: per-map-per-tier, not just per-tier coverage.
        if(enabled && this.entries.isEmpty())throw new IllegalArgumentException("Enabled catalog needs at least one candidate");
        if(enabled)for(var entry:this.entries){
            if(!entry.tiers().containsAll(List.of(1,2,3,4,5)))
                throw new IllegalArgumentException("Content "+entry.id()+" must be deliverable in all five tiers");
            for(int tier=1;tier<=5;tier++)if(entry.tierWeight(tier)<=0)
                throw new IllegalArgumentException("Content "+entry.id()+" needs a positive tier "+tier+" weight");
        }
        var pools=new EnumMap<NaturalEntryPlan.Type,List<DungeonSpec>>(NaturalEntryPlan.Type.class);
        themes.forEach((type,ids)->{
            if(!type.exclusive() || ids.isEmpty() || ids.size()!=new HashSet<>(ids).size())
                throw new IllegalArgumentException("Invalid exclusive pool "+type);
            // An overworld site batch must not reweight ember/echo or add a new themed destination.
            var candidates=baseline.stream().filter(e->ids.contains(e.id())).toList();
            if(candidates.size()!=ids.size())throw new IllegalArgumentException("Unknown dungeon in "+type+" pool");
            for(var spec:candidates)for(int tier=type.tier;tier<=type.tier+1;tier++)
                if(!spec.tiers().contains(tier)||spec.tierWeight(tier)<=0)
                    throw new IllegalArgumentException("Missing "+type+" tier "+tier+" in "+spec.id());
            pools.put(type,candidates);
        });
        exclusive=Map.copyOf(pools);
        if(fields)for(var target:FieldEdition.CHERRY) {
            var eligible=this.entries.stream().filter(e->e.target().equals(target)).toList();
            if(eligible.size()!=1)throw new IllegalArgumentException("Expected one field candidate for "+target);
            FieldEdition.checkCherry(eligible.get(0));
        }
    }
    private final Set<String> wdaTargets;
    public boolean includesWda(String target){return enabled && wdaTargets.contains(target);}

    /** A separate, immutable copy for a marked pair. The installed catalog remains disabled. */
    public DungeonCatalog comparisonCopy(){
        if(enabled || fields || externalSites || entries.size()!=31 || !hasExclusivePools())
            throw new IllegalStateException("Comparison requires the closed, unexpanded catalog");
        var pools=new EnumMap<NaturalEntryPlan.Type,List<String>>(NaturalEntryPlan.Type.class);
        exclusive.forEach((door,list)->pools.put(door,list.stream().map(DungeonSpec::id).toList()));
        return new DungeonCatalog(true,entries,unstableWeights,respawnRoster,pools,mechanics,
                ExternalSiteBatch.VERSION_11,FieldEdition.VERSION);
    }

    public boolean hasExclusivePools(){
        return exclusive.containsKey(NaturalEntryPlan.Type.EMBER) && exclusive.containsKey(NaturalEntryPlan.Type.ECHO);
    }
    public Choice select(PortalRecord portal) {
        if(!portal.door().exclusive())return select(portal.kind(),portal.tier(),portal.seed());
        var pool=exclusive.get(portal.door());
        if(!enabled || pool==null)throw new IllegalStateException("Exclusive pool unavailable: "+portal.door());
        return draw(pool,portal.tier(),new Random(portal.seed()^0x504f434b45544cL));
    }
    public static DungeonCatalog disabled(){return new DungeonCatalog(false,List.of(),List.of());}
    public boolean enabled(){return enabled;}
    public List<DungeonSpec> entries(){return entries;}
    public InstanceRespawnRoster respawnRoster(){return respawnRoster;}
    /** Shared combat-mechanic registry for budget squads; empty when no registry is configured. */
    public MechanicRegistry mechanics(){return mechanics;}
    private List<DungeonSpec> forTier(int tier){return entries.stream().filter(e->e.tiers().contains(tier)).toList();}
    public Choice select(PortalKind kind,int fixedTier,long seed) {
        if(!enabled || kind==PortalKind.GOLD)throw new IllegalStateException("Exploration catalog unavailable for this entrance");
        var random=new Random(seed^0x504f434b45544cL);
        int tier=fixedTier;
        if(fields && kind==PortalKind.EXPLORATION && tier==1) {
            var target=FieldEdition.cherryTarget(random.nextInt(100));
            return new Choice(1,entries.stream().filter(e->e.target().equals(target)).findFirst().orElseThrow(),
                    null,FieldEdition.job(seed)).pin(mechanics);
        }
        if(kind==PortalKind.UNSTABLE) {
            if(unstableWeights.isEmpty())throw new IllegalStateException("Unstable tier weights have not been configured");
            tier=weighted(unstableWeights,random.nextLong(unstableWeights.stream().mapToLong(Integer::longValue).sum()))+1;
        }
        var pool=forTier(tier);
        if(pool.isEmpty())throw new IllegalStateException("No eligible content for tier "+tier);
        return draw(pool,tier,random);
    }
    private Choice draw(List<DungeonSpec> pool,int tier,Random random) {
        var weights=pool.stream().map(spec->spec.tierWeight(tier)).toList();
        var chosen=pool.get(weighted(weights,random.nextLong(weights.stream().mapToLong(Integer::longValue).sum())));
        return Choice.fresh(tier,chosen,fields&&FieldEdition.supports(chosen)?FieldEdition.VERSION:"",mechanics);
    }
    static int weighted(List<Integer> weights,long sample) {
        if(sample<0)throw new IllegalArgumentException("Invalid weighted sample");
        for(int i=0;i<weights.size();i++){sample-=weights.get(i);if(sample<0)return i;}
        throw new IllegalArgumentException("Sample outside weight total");
    }
}
