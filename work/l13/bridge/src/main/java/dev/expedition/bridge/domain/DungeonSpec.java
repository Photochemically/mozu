package dev.expedition.bridge.domain;

import java.util.*;

/** Immutable configuration snapshot pinned to one instance before allocation. No implicit tier assignments. */
public record DungeonSpec(String id,Provider provider,String target,Set<Integer> tiers,int weight,
                          Environment environment,int exits,List<Integer> tierWeights,Map<Integer,List<String>> encounters,
                          Map<Integer,List<String>> encounterReplacements,Map<Integer,EncounterBudget.Config> encounterBudget,
                          EncounterSites encounterSites) {
    public DungeonSpec(String id,Provider provider,String target,Set<Integer> tiers,int weight,Environment environment,int exits,
                       List<Integer> tierWeights,Map<Integer,List<String>> encounters,Map<Integer,List<String>> encounterReplacements,
                       Map<Integer,EncounterBudget.Config> encounterBudget) {
        this(id,provider,target,tiers,weight,environment,exits,tierWeights,encounters,encounterReplacements,encounterBudget,EncounterSites.NONE);
    }
    public DungeonSpec(String id,Provider provider,String target,Set<Integer> tiers,int weight,Environment environment,int exits) {
        this(id,provider,target,tiers,weight,environment,exits,List.of(),Map.of(),Map.of());
    }
    public DungeonSpec(String id,Provider provider,String target,Set<Integer> tiers,int weight,Environment environment,int exits,
                       List<Integer> tierWeights,Map<Integer,List<String>> encounters) {
        this(id,provider,target,tiers,weight,environment,exits,tierWeights,encounters,Map.of());
    }
    public DungeonSpec(String id,Provider provider,String target,Set<Integer> tiers,int weight,Environment environment,int exits,
                       List<Integer> tierWeights,Map<Integer,List<String>> encounters,Map<Integer,List<String>> encounterReplacements) {
        this(id,provider,target,tiers,weight,environment,exits,tierWeights,encounters,encounterReplacements,Map.of());
    }
    public enum Provider {
        WDA, NATIVE, BIC, APOTHEOSIS;
        public boolean usesStructurePipeline() { return this==WDA || this==BIC || this==APOTHEOSIS; }
    }
    public enum EntryMode {
        PERIMETER, START_ROOM, START_DECK, START_LADDER, START_MINE, START_WELL, SHORE_DIVE;
        public boolean interior(){return this!=PERIMETER;}
    }
    public record Environment(int firstFreeY,int padding,int rim,int foundationDepth,IslandPlan.Surface surface,int waterDepth,boolean boarding,EntryMode entryMode) {
        public Environment(int firstFreeY,int padding,int rim,int foundationDepth,IslandPlan.Surface surface) {
            this(firstFreeY,padding,rim,foundationDepth,surface,0,false,EntryMode.PERIMETER);
        }
        public Environment(int firstFreeY,int padding,int rim,int foundationDepth,IslandPlan.Surface surface,int waterDepth) {
            this(firstFreeY,padding,rim,foundationDepth,surface,waterDepth,false,EntryMode.PERIMETER);
        }
        public Environment(int firstFreeY,int padding,int rim,int foundationDepth,IslandPlan.Surface surface,int waterDepth,boolean boarding) {
            this(firstFreeY,padding,rim,foundationDepth,surface,waterDepth,boarding,EntryMode.PERIMETER);
        }
        public Environment {
            if(firstFreeY<=-64 || firstFreeY>=320 || padding<4 || padding>64 || rim<1 || rim>64
                    || foundationDepth<4 || foundationDepth>128 || surface==null)
                throw new IllegalArgumentException("Invalid island environment");
            new TerrainLevels(firstFreeY,waterDepth);
            if((surface==IslandPlan.Surface.WATER)!=(waterDepth>0))throw new IllegalArgumentException("Explicit water depth required only for water surface");
            if(boarding && surface!=IslandPlan.Surface.WATER)throw new IllegalArgumentException("Boarding requires a water environment");
            if(entryMode==null || entryMode==EntryMode.START_ROOM && (surface!=IslandPlan.Surface.ROCK || boarding))
                throw new IllegalArgumentException("Start-room entry requires a rock environment without boarding");
            if((entryMode==EntryMode.START_DECK)!=(surface==IslandPlan.Surface.VOID))
                throw new IllegalArgumentException("Void environment and start-deck entry must be used together");
            if(entryMode==EntryMode.START_LADDER && (surface!=IslandPlan.Surface.GRASS && surface!=IslandPlan.Surface.ROCK || boarding))
                throw new IllegalArgumentException("Ladder entry requires dry solid ground without water boarding");
            if(entryMode==EntryMode.START_MINE && (surface!=IslandPlan.Surface.GRASS && surface!=IslandPlan.Surface.ROCK || boarding))
                throw new IllegalArgumentException("Sparse mine entry requires dry ground without boarding");
            if(entryMode==EntryMode.START_WELL && (surface!=IslandPlan.Surface.ROCK || boarding))throw new IllegalArgumentException("Lava well entry requires dry rock ground");
            if(entryMode==EntryMode.SHORE_DIVE && (surface!=IslandPlan.Surface.WATER || boarding || waterDepth<4))throw new IllegalArgumentException("Seabed shore entry requires water covering the original approach and no boarding");
        }
    }
    public DungeonSpec {
        if(id==null || !id.matches("[a-z0-9_.-]+:[a-z0-9_./-]+") || provider==null || target==null
                || !target.matches("[a-z0-9_.-]+:[a-z0-9_./-]+"))throw new IllegalArgumentException("Invalid content identity");
        tiers=Set.copyOf(tiers);
        if(tiers.isEmpty() || tiers.stream().anyMatch(t->t<1 || t>5) || weight<1 || weight>1_000_000)
            throw new IllegalArgumentException("Invalid tiers or weight");
        tierWeights=List.copyOf(tierWeights);
        if(!tierWeights.isEmpty() && (tierWeights.size()!=5 || tierWeights.stream().anyMatch(w->w<1 || w>1_000_000)))
            throw new IllegalArgumentException("Tier weights need five positive values");
        var roster=new LinkedHashMap<Integer,List<String>>();
        for(var entry:encounters.entrySet()) {
            if(entry.getKey()==null || entry.getKey()<1 || entry.getKey()>5 || entry.getValue()==null || entry.getValue().isEmpty()
                    || entry.getValue().stream().anyMatch(token->!EncounterPolicy.knownToken(token)))
                throw new IllegalArgumentException("Invalid encounter override for tier "+entry.getKey());
            roster.put(entry.getKey(),List.copyOf(entry.getValue()));
        }
        encounters=Map.copyOf(roster);
        var replacements=new LinkedHashMap<Integer,List<String>>();
        for(var entry:encounterReplacements.entrySet()) {
            if(entry.getKey()==null || entry.getKey()<1 || entry.getKey()>5 || entry.getValue()==null || entry.getValue().isEmpty()
                    || entry.getValue().stream().anyMatch(entityId->entityId==null || !entityId.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")))
                throw new IllegalArgumentException("Invalid hostile replacement roster for tier "+entry.getKey());
            // Replacement only makes sense where the roster actually drops entities.
            if(!roster.getOrDefault(entry.getKey(),List.of()).contains(EncounterPolicy.HOSTILE_ONLY))
                throw new IllegalArgumentException("Tier "+entry.getKey()+" replaces dropped entities without hostile_only");
            if(!roster.getOrDefault(entry.getKey(),List.of()).contains(EncounterPolicy.HOSTILE_REPLACE))
                throw new IllegalArgumentException("Tier "+entry.getKey()+" has a replacement roster without hostile_replace");
            replacements.put(entry.getKey(),List.copyOf(entry.getValue()));
        }
        encounterReplacements=Map.copyOf(replacements);
        for(var entry:roster.entrySet())
            if(entry.getValue().contains(EncounterPolicy.HOSTILE_REPLACE) && !replacements.containsKey(entry.getKey()))
                throw new IllegalArgumentException("Tier "+entry.getKey()+" uses hostile_replace without a replacement roster");
        var budgets=new LinkedHashMap<Integer,EncounterBudget.Config>();
        for(var entry:encounterBudget.entrySet()) {
            if(entry.getKey()==null || entry.getKey()<1 || entry.getKey()>5 || entry.getValue()==null)
                throw new IllegalArgumentException("Invalid encounter budget for tier "+entry.getKey());
            // Use either a budget squad (fixed sectors or filtered slots) or 1:1 replacement.
            if(!roster.getOrDefault(entry.getKey(),List.of()).contains(EncounterPolicy.HOSTILE_ONLY))
                throw new IllegalArgumentException("Tier "+entry.getKey()+" has an encounter budget without hostile_only");
            if(replacements.containsKey(entry.getKey()))
                throw new IllegalArgumentException("Tier "+entry.getKey()+" mixes an encounter budget with a plain replacement roster");
            if(entry.getValue().reinforcementWaves()>EncounterScale.maxWaves(entry.getKey()))
                throw new IllegalArgumentException("Reinforcements limited to tiers IV and V");
            budgets.put(entry.getKey(),entry.getValue());
        }
        encounterBudget=Map.copyOf(budgets);
        if(encounterSites.configured()) {
            if(provider!=Provider.WDA || budgets.isEmpty() || !tiers.containsAll(budgets.keySet()))
                throw new IllegalArgumentException("Explicit encounter sites need a WDA budget for a listed tier");
            encounterSites.validate(target,environment);
        }
        if(provider==Provider.WDA && (!target.startsWith("dungeons_arise:") || environment==null || exits<1 || exits>4))
            throw new IllegalArgumentException("WDA needs explicit environment and 1..4 exits");
        // Older READY snapshots can use the same target with a custom arrival. Only a V9
        // identifier promises this layout. New catalog entries and reservations check both.
        if(KayraSite.ID.equals(id)&&(!KayraSite.target(target)||provider!=Provider.WDA
                ||!KayraSite.ENV.equals(environment)||exits!=4||!tiers.equals(Set.of(1,2,3,4,5))
                ||!encounters.isEmpty()||!encounterReplacements.isEmpty()||!encounterBudget.isEmpty()))
            throw new IllegalArgumentException("Invalid keep layout");
        for(var ship:SkySite.values())if(ship.id.equals(id)){
            if(!ship.target.equals(target)||!ship.id.equals(id)||provider!=Provider.WDA
                    ||!SkySite.ENV.equals(environment)||exits!=ship.exits()||!tiers.equals(Set.of(1,2,3,4,5))
                    ||!encounters.isEmpty()||!encounterReplacements.isEmpty()||!encounterBudget.isEmpty())
                throw new IllegalArgumentException("Invalid airship layout");
        }
        if(AviarySite.target(target)||AviarySite.ID.equals(id)){
            if(!AviarySite.target(target)||!AviarySite.ID.equals(id)||provider!=Provider.WDA
                    ||!AviarySite.ENV.equals(environment)||exits!=4||!tiers.equals(Set.of(1,2,3,4,5))
                    ||!encounters.isEmpty()||!encounterReplacements.isEmpty()||!encounterBudget.isEmpty())
                throw new IllegalArgumentException("Invalid aviary layout");
        }
        if(MiningSite.target(target)||MiningSite.ID.equals(id)){
            if(!MiningSite.target(target)||!MiningSite.ID.equals(id)||provider!=Provider.WDA
                    ||!MiningSite.ENV.equals(environment)||exits!=3||!tiers.equals(Set.of(1,2,3,4,5))
                    ||!encounters.isEmpty()||!encounterReplacements.isEmpty()||!encounterBudget.isEmpty())
                throw new IllegalArgumentException("Invalid mine layout");
        }
        if(FoundrySite.target(target)||FoundrySite.ID.equals(id)){
            if(!FoundrySite.target(target)||!FoundrySite.ID.equals(id)||provider!=Provider.WDA
                    ||!FoundrySite.ENV.equals(environment)||exits!=3||!tiers.equals(Set.of(1,2,3,4,5))
                    ||!encounters.isEmpty()||!encounterReplacements.isEmpty()||!encounterBudget.isEmpty())
                throw new IllegalArgumentException("Invalid foundry layout");
        }
        boolean external=ExternalSiteBatch.identity(id,provider,target);
        if(PumpkinSite.ID.equals(id) && (!external || !tierWeights.equals(PumpkinSite.WEIGHTS)
                || !ExternalSiteBatch.matchesPumpkin(encounters,encounterBudget)))
            throw new IllegalArgumentException("Invalid altar identity or extra boss budget");
        var fleet=FleetSite.find(target);
        if(external && (!tiers.equals(Set.of(1,2,3,4,5)) || weight!=1 || exits!=(fleet==null?1:fleet.exits()) || tierWeights.size()!=5
                || !encounterReplacements.isEmpty() || !encounterBudget.keySet().equals(Set.of(2,3,4,5))
                || !encounters.keySet().equals(encounterBudget.keySet())
                || !(fleet!=null?fleet.environment():provider==Provider.BIC?BicPilot.ENVIRONMENT:ApoTowerPilot.ENVIRONMENT).equals(environment)))
            throw new IllegalArgumentException("Incomplete external site selection");
        if(!external && provider==Provider.BIC) {
            var pilot=BicPilot.forTarget(target);
            if(pilot==null || !pilot.id.equals(id) || !tiers.equals(Set.of(pilot.tier)) || weight!=1
                    || !BicPilot.ENVIRONMENT.equals(environment) || exits!=1 || !tierWeights.isEmpty()
                    || !encounters.isEmpty() || !encounterReplacements.isEmpty() || !encounterBudget.isEmpty())
                throw new IllegalArgumentException("Only frozen BiC acceptance fixtures are supported");
        }
        if(!external && provider==Provider.APOTHEOSIS) {
            var pilot=ApoTowerPilot.forTarget(target);
            if(pilot==null || !pilot.id.equals(id) || !tiers.equals(Set.of(4)) || weight!=1
                    || !ApoTowerPilot.ENVIRONMENT.equals(environment) || exits!=1 || !tierWeights.isEmpty()
                    || !encounters.isEmpty() || !encounterReplacements.isEmpty() || !encounterBudget.isEmpty())
                throw new IllegalArgumentException("Only frozen Apotheosis tower fixtures are supported");
        }
        if(provider==Provider.NATIVE && (!target.startsWith("dimdoors:") || environment!=null || exits!=0))
            throw new IllegalArgumentException("Native room retains all original exits and has no island");
        // Old selected snapshots must still decode; strict small-blimp mode enforcement belongs to NEW planning.
        if(provider==Provider.WDA && environment.entryMode()==EntryMode.START_LADDER)BlimpLadderLayout.validateMode(target,environment.entryMode());
        if(provider==Provider.WDA && environment.entryMode()==EntryMode.START_MINE)MushroomMineLayout.validateMode(target,environment.entryMode());
        if(provider==Provider.WDA && environment.entryMode()==EntryMode.START_WELL)ScorchedWellLayout.validateMode(target,environment.entryMode());
        if(provider==Provider.WDA && environment.entryMode()==EntryMode.SHORE_DIVE)TyphonDiveLayout.validateMode(target,environment.entryMode());
    }
    /** Per-tier positive weight; a single legacy weight applies to every tier until tier weights are provided. */
    public int tierWeight(int tier) {
        if(tier<1 || tier>5)throw new IllegalArgumentException("Invalid tier "+tier);
        return tierWeights.isEmpty()?weight:tierWeights.get(tier-1);
    }
}
