package dev.expedition.bridge.content;

import com.google.gson.*;
import dev.expedition.bridge.domain.*;
import java.util.*;

/** Shared by reload resources and the saved immutable selection; explicit numeric validation avoids truncation. */
public final class DungeonSpecJson {
    private DungeonSpecJson(){}
    public static DungeonSpec read(String id,JsonObject json) {
        var spec=readSnapshot(id,json);
        spec.encounterBudget().forEach((tier,cfg)->{
            EncounterPolicy.validateBudget(cfg);
            if(spec.encounterSites().configured() || SpecialMobCompat.in(cfg) || json.has("encounter_size") || cfg.reinforcementWaves()>0 || cfg.sizeBonus()>0)
                EncounterScale.validatePool(tier,cfg);
        });
        return spec;
    }
    /** A retired spawn candidate must never prevent a previously built world from opening. */
    public static DungeonSpec readSnapshot(String id,JsonObject json) {
        if(integer(json,"schema")!=1)throw new IllegalArgumentException("Unsupported dungeon entry schema");
        var provider=DungeonSpec.Provider.valueOf(json.get("provider").getAsString().toUpperCase(Locale.ROOT));
        var tiers=new LinkedHashSet<Integer>();for(var value:json.getAsJsonArray("tiers")) {
            int tier=value.getAsBigDecimal().intValueExact();if(!tiers.add(tier))throw new IllegalArgumentException("Duplicate tier");
        }
        DungeonSpec.Environment environment=null;
        if(json.has("environment")) {
            var e=json.getAsJsonObject("environment");environment=new DungeonSpec.Environment(integer(e,"first_free_y"),integer(e,"padding"),
                    integer(e,"rim"),integer(e,"foundation_depth"),IslandPlan.Surface.valueOf(e.get("surface").getAsString().toUpperCase(Locale.ROOT)),
                    e.has("water_depth")?integer(e,"water_depth"):0,optionalBoolean(e,"boarding"),
                    e.has("entry_mode")?DungeonSpec.EntryMode.valueOf(e.get("entry_mode").getAsString().toUpperCase(Locale.ROOT)):DungeonSpec.EntryMode.PERIMETER);
        }
        List<Integer> tierWeights=List.of();
        if(json.has("tier_weights")) {
            var values=new ArrayList<Integer>();
            for(var value:json.getAsJsonArray("tier_weights"))values.add(value.getAsBigDecimal().intValueExact());
            tierWeights=values;
        }
        Map<Integer,List<String>> encounters=Map.of();
        if(json.has("encounters")) {
            var byTier=new LinkedHashMap<Integer,List<String>>();
            var root=json.getAsJsonObject("encounters");
            for(var key:root.keySet()) {
                int tier;
                try { tier=Integer.parseInt(key); } catch(NumberFormatException failure) { throw new IllegalArgumentException("Invalid encounter tier key "+key); }
                var roster=new ArrayList<String>();
                for(var token:root.getAsJsonArray(key))roster.add(token.getAsString());
                byTier.put(tier,roster);
            }
            encounters=byTier;
        }
        Map<Integer,List<String>> replacements=Map.of();
        if(json.has("encounter_replacements")) {
            var byTier=new LinkedHashMap<Integer,List<String>>();
            var root=json.getAsJsonObject("encounter_replacements");
            for(var key:root.keySet()) {
                int tier;
                try { tier=Integer.parseInt(key); } catch(NumberFormatException failure) { throw new IllegalArgumentException("Invalid replacement tier key "+key); }
                var roster=new ArrayList<String>();
                for(var token:root.getAsJsonArray(key))roster.add(token.getAsString());
                byTier.put(tier,roster);
            }
            replacements=byTier;
        }
        Map<Integer,EncounterBudget.Config> budgets=Map.of();
        if(json.has("encounter_budget")) {
            var byTier=new LinkedHashMap<Integer,EncounterBudget.Config>();
            var root=json.getAsJsonObject("encounter_budget");
            for(var key:root.keySet()) {
                int tier;
                try { tier=Integer.parseInt(key); } catch(NumberFormatException failure) { throw new IllegalArgumentException("Invalid budget tier key "+key); }
                var cfg=root.getAsJsonObject(key);
                int waves=cfg.has("reinforcement_waves")?integer(cfg,"reinforcement_waves"):0;
                int points,bonus;
                if(json.has("encounter_size")) {
                    if(cfg.has("budget")||cfg.has("size_bonus")||!cfg.has("battle_points"))
                        throw new IllegalArgumentException("Sized encounters require base battle_points only");
                    var scale=EncounterScale.valueOf(json.get("encounter_size").getAsString());
                    points=scale.opening(integer(cfg,"battle_points"),tier,waves);
                    bonus=scale.bonus();
                } else {
                    if(cfg.has("battle_points"))throw new IllegalArgumentException("Missing encounter_size");
                    points=integer(cfg,"budget");
                    bonus=cfg.has("size_bonus")?integer(cfg,"size_bonus"):0;
                }
                var rolesObj=cfg.getAsJsonObject("roles");
                var roles=new LinkedHashMap<String,EncounterBudget.Role>();
                for(var roleName:rolesObj.keySet()) {
                    var r=rolesObj.getAsJsonObject(roleName);
                    var entities=new ArrayList<String>();
                    for(var v:r.getAsJsonArray("entities"))entities.add(v.getAsString());
                    var environments=new LinkedHashSet<String>();
                    if(r.has("environments"))for(var v:r.getAsJsonArray("environments"))environments.add(v.getAsString());
                    roles.put(roleName,new EncounterBudget.Role(roleName,integer(r,"cost"),integer(r,"weight"),integer(r,"cap"),entities,environments));
                }
                int retained=cfg.has("retained_cost") ? integer(cfg,"retained_cost") : EncounterBudget.Config.defaultRetainedCost(roles);
                String lead=cfg.has("lead_role") ? cfg.get("lead_role").getAsString() : null;
                var mechanics=new ArrayList<String>();
                if(cfg.has("mechanics"))for(var v:cfg.getAsJsonArray("mechanics"))mechanics.add(v.getAsString());
                Integer noneWeight=cfg.has("mechanic_none_weight") ? integer(cfg,"mechanic_none_weight") : null;
                var opening=new ArrayList<String>();
                if(cfg.has("opening_roles")) {
                    for(var v:cfg.getAsJsonArray("opening_roles"))opening.add(v.getAsString());
                    if(opening.isEmpty())throw new IllegalArgumentException("Empty opening_roles");
                }
                byTier.put(tier,new EncounterBudget.Config(points,roles,retained,lead,mechanics,noneWeight,bonus,waves,opening));
            }
            budgets=byTier;
        }
        return new DungeonSpec(id,provider,json.get("target").getAsString(),tiers,integer(json,"weight"),environment,integer(json,"exits"),tierWeights,encounters,replacements,budgets,readSites(json));
    }
    private static EncounterSites readSites(JsonObject json) {
        if(!json.has("encounter_sites"))return EncounterSites.NONE;
        var sectors=new ArrayList<List<BoardingRouteSearch.Cell>>();
        for(var group:siteArray(json.get("encounter_sites"),1,EncounterSites.MAX_SECTORS)) {
            var feet=new ArrayList<BoardingRouteSearch.Cell>();
            for(var pos:siteArray(group,1,EncounterSites.MAX_FEET)) {
                var xyz=siteArray(pos,3,3);
                feet.add(new BoardingRouteSearch.Cell(coordinate(xyz.get(0)),coordinate(xyz.get(1)),coordinate(xyz.get(2))));
            }
            sectors.add(feet);
        }
        return new EncounterSites(sectors);
    }
    private static JsonArray siteArray(JsonElement value,int min,int max) {
        if(!value.isJsonArray() || value.getAsJsonArray().size()<min || value.getAsJsonArray().size()>max)
            throw new IllegalArgumentException("Invalid encounter_sites array");
        return value.getAsJsonArray();
    }
    private static int coordinate(JsonElement value) {
        if(!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber())
            throw new IllegalArgumentException("Expected numeric encounter coordinate");
        try {return value.getAsBigDecimal().intValueExact();}
        catch(ArithmeticException ex){throw new IllegalArgumentException("Expected exact encounter coordinate",ex);}
    }
    public static JsonObject write(DungeonSpec spec) {
        var j=new JsonObject();j.addProperty("schema",1);j.addProperty("provider",spec.provider().name().toLowerCase(Locale.ROOT));
        j.addProperty("target",spec.target());var tiers=new JsonArray();spec.tiers().stream().sorted().forEach(tiers::add);j.add("tiers",tiers);
        j.addProperty("weight",spec.weight());j.addProperty("exits",spec.exits());
        if(!spec.tierWeights().isEmpty()) {
            var weights=new JsonArray();spec.tierWeights().forEach(weights::add);j.add("tier_weights",weights);
        }
        if(!spec.encounters().isEmpty()) {
            var byTier=new JsonObject();
            spec.encounters().keySet().stream().sorted().forEach(tier->{
                var roster=new JsonArray();spec.encounters().get(tier).forEach(roster::add);
                byTier.add(tier.toString(),roster);
            });
            j.add("encounters",byTier);
        }
        if(!spec.encounterReplacements().isEmpty()) {
            var byTier=new JsonObject();
            spec.encounterReplacements().keySet().stream().sorted().forEach(tier->{
                var roster=new JsonArray();spec.encounterReplacements().get(tier).forEach(roster::add);
                byTier.add(tier.toString(),roster);
            });
            j.add("encounter_replacements",byTier);
        }
        if(spec.encounterSites().configured()) {
            var sectors=new JsonArray();
            for(var group:spec.encounterSites().sectors()) {
                var feet=new JsonArray();
                for(var pos:group) {
                    var xyz=new JsonArray();xyz.add(pos.x());xyz.add(pos.y());xyz.add(pos.z());feet.add(xyz);
                }
                sectors.add(feet);
            }
            j.add("encounter_sites",sectors);
        }
        if(!spec.encounterBudget().isEmpty()) {
            var byTier=new JsonObject();
            spec.encounterBudget().keySet().stream().sorted().forEach(tier->{
                var cfg=spec.encounterBudget().get(tier);
                var c=new JsonObject();c.addProperty("budget",cfg.budget());
                if(!cfg.openingRoles().isEmpty()) {
                    var opening=new JsonArray();
                    cfg.openingRoles().forEach(opening::add);
                    c.add("opening_roles",opening);
                }
                if(cfg.sizeBonus()!=0)c.addProperty("size_bonus",cfg.sizeBonus());
                if(cfg.reinforcementWaves()!=0)c.addProperty("reinforcement_waves",cfg.reinforcementWaves());
                c.addProperty("retained_cost",cfg.retainedCost());
                if(cfg.leadRole()!=null)c.addProperty("lead_role",cfg.leadRole());
                if(!cfg.mechanics().isEmpty()) {
                    var mechanics=new JsonArray();cfg.mechanics().forEach(mechanics::add);
                    c.add("mechanics",mechanics);
                    if(cfg.mechanicNoneWeight()!=null)c.addProperty("mechanic_none_weight",cfg.mechanicNoneWeight());
                }
                var roles=new JsonObject();
                cfg.roles().keySet().stream().sorted().forEach(name->{
                    var role=cfg.roles().get(name);
                    var r=new JsonObject();r.addProperty("cost",role.cost());r.addProperty("weight",role.weight());r.addProperty("cap",role.cap());
                    var entities=new JsonArray();role.entities().forEach(entities::add);
                    r.add("entities",entities);
                    if(!role.environments().isEmpty()) {
                        var environments=new JsonArray();role.environments().stream().sorted().forEach(environments::add);
                        r.add("environments",environments);
                    }
                    roles.add(name,r);
                });
                c.add("roles",roles);
                byTier.add(tier.toString(),c);
            });
            j.add("encounter_budget",byTier);
        }
        if(spec.environment()!=null) {
            var e=spec.environment();var env=new JsonObject();env.addProperty("first_free_y",e.firstFreeY());env.addProperty("padding",e.padding());
            env.addProperty("rim",e.rim());env.addProperty("foundation_depth",e.foundationDepth());env.addProperty("surface",e.surface().name().toLowerCase(Locale.ROOT));j.add("environment",env);
            if(e.waterDepth()>0)env.addProperty("water_depth",e.waterDepth());
            if(e.boarding())env.addProperty("boarding",true);
            if(e.entryMode()!=DungeonSpec.EntryMode.PERIMETER)env.addProperty("entry_mode",e.entryMode().name().toLowerCase(Locale.ROOT));
        }
        return j;
    }
    public static int integer(JsonObject json,String key){return json.get(key).getAsBigDecimal().intValueExact();}
    private static boolean optionalBoolean(JsonObject json,String key) {
        if(!json.has(key))return false;
        if(!(json.get(key) instanceof JsonPrimitive value) || !value.isBoolean())throw new IllegalArgumentException("Expected boolean: "+key);
        return value.getAsBoolean();
    }
}
