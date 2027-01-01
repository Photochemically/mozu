package dev.expedition.exchange;

import java.util.*;
import java.util.function.Predicate;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/** Optional server data files. Never derive claim identity from names, positions or payouts. */
record Catalog(List<Order> orders, List<Node> nodes, List<Demand> demand) {
    static final Catalog EMPTY = new Catalog(List.of(), List.of(), List.of());
    static final String CURRENCY = "minecraft:emerald";
    static final Set<String> JOBS = Set.of("engineer","machinist","electrician","outfitter","gunsmith");
    static final Set<String> KEYS = Set.of("craft","field","works","master");
    enum Stage {
        START("起步"), EARLY("初期"), MID("中期"), LATE("后期");
        final String title;
        Stage(String title) { this.title=title; }
    }
    static Stage stage(Predicate<String> completed) {
        String base="expedition:progression/";
        if (completed.test(base+"late_tech") || completed.test(base+"resonance") || completed.test(base+"mysticism")) return Stage.LATE;
        if (completed.test(base+"mid_processing")) return Stage.MID;
        if (completed.test(base+"early_crafting") || completed.test(base+"early_expedition")
                || completed.test(base+"handwork")) return Stage.EARLY;
        return Stage.START;
    }
    record Bundle(String item, int count,Weaves.Quality grade) {
        Bundle(String item,int count){this(item,count,Weaves.Quality.NONE);}
        Bundle withCount(int n){return new Bundle(item,n,grade);}
        static Bundle read(JsonObject data) {
            fields(data,"item","count");
            String item = data.get("item").getAsString();
            require(item.matches("[a-z0-9_]+:[a-z0-9_]+") && !item.equals("minecraft:air"), "Invalid item");
            return new Bundle(item, integer(data,"count",64));
        }
    }
    record Order(String job, int level, int emeralds, Bundle input, Bundle result, int uses, int xp, Tempering.Mark mark) {
        Order(String job,int level,int emeralds,Bundle input,Bundle result,int uses,int xp) {
            this(job,level,emeralds,input,result,uses,xp,null);
        }
        boolean matches(String profession, int rank) {
            return profession.equals("immersiveengineering:"+job) && level <= rank && rank <= 5;
        }
        boolean present(String first, String second, String output) {
            // Restocks, demand, discounts and later balance changes must not add a fresh stock.
            return result.item().equals(output) && ((CURRENCY.equals(first) && input.item().equals(second))
                    || (CURRENCY.equals(second) && input.item().equals(first)));
        }
    }
    record Demand(String job, int level, Bundle support, Bundle goods, int emeralds, int uses, int xp) {
        boolean matches(String profession, int rank) {
            return profession.equals("immersiveengineering:"+job) && level <= rank && rank <= 5;
        }
        boolean present(String first, String second, String output) {
            // Swapped inputs are also usable by vanilla. Never duplicate a depleted offer.
            return CURRENCY.equals(output) && ((support.item().equals(first) && goods.item().equals(second))
                || (goods.item().equals(first) && support.item().equals(second)));
        }
    }
    List<String> professions() {
        return java.util.stream.Stream.concat(orders.stream().map(Order::job), demand.stream().map(Demand::job))
            .distinct().toList();
    }
    record Node(String id, String title, List<List<String>> requirements, Bundle gear, Bundle materials) {
        boolean unlocked(Predicate<String> completed) {
            return requirements.stream().allMatch(row -> row.stream().anyMatch(completed));
        }
        Bundle reward(String option) {
            return switch (option) {
                case "gear" -> gear;
                case "materials" -> materials;
                default -> throw new IllegalArgumentException("Unknown reward");
            };
        }
    }
    static void require(boolean ok, String what) {
        if (!ok) throw new IllegalArgumentException(what);
    }
    static void fields(JsonObject obj, String... keys) {
        require(obj.keySet().equals(Set.of(keys)), "Missing or unexpected exchange field");
    }
    static int integer(JsonObject data, String field, int max) {
        var value = data.getAsJsonPrimitive(field);
        require(value.isNumber() && value.getAsString().matches("[1-9][0-9]{0,2}") && value.getAsInt() <= max, field);
        return value.getAsInt();
    }
    static List<JsonElement> entries(JsonElement data, String key) {
        if (data == null) return List.of();
        var root = data.getAsJsonObject();
        fields(root, "schema", key);
        integer(root, "schema", 1);
        var rows = root.getAsJsonArray(key);
        require(rows.size() > 0 && rows.size() <= 25, "Invalid catalog size");
        var out = new ArrayList<JsonElement>();
        rows.forEach(out::add);
        return out;
    }
    static Catalog read(JsonElement trades, JsonElement growth) {
        List<Order> orders = new ArrayList<>();
        List<Node> nodes = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (var element : entries(trades,"orders")) {
            var row = element.getAsJsonObject();
            fields(row,"job","level","emeralds","input","result","uses","xp");
            var job = row.get("job").getAsString();
            var input = Bundle.read(row.getAsJsonObject("input"));
            var output = Bundle.read(row.getAsJsonObject("result"));
            int level = integer(row,"level",5);
            require(JOBS.contains(job) && seen.add(job+level) && seen.add(job+"/"+input.item()), "Ambiguous job or input");
            require(!input.item().equals(output.item()) && !"minecraft:emerald".equals(input.item())
                && !"minecraft:emerald".equals(output.item()), "Circular order");
            orders.add(new Order(job, level, integer(row,"emeralds",64), input, output,
                integer(row,"uses",16), integer(row,"xp",30)));
        }
        for (var element : entries(growth,"nodes")) {
            var row = element.getAsJsonObject();
            fields(row,"id","title","requirements","gear","materials");
            var id = row.get("id").getAsString();
            var title = row.get("title").getAsString();
            require(KEYS.contains(id) && seen.add(id) && !title.isBlank() && title.length() <= 24, "Invalid choice");
            List<List<String>> criteria = new ArrayList<>();
            for (var group : row.getAsJsonArray("requirements")) {
                List<String> any = new ArrayList<>();
                for (var criterion : group.getAsJsonArray()) {
                    String key = criterion.getAsString();
                    require(key.matches("expedition:progression/[a-z0-9_]+") && !any.contains(key), "Invalid criterion");
                    any.add(key);
                }
                require(!any.isEmpty(), "Empty choice group");
                criteria.add(List.copyOf(any));
            }
            require(!criteria.isEmpty(), "Free choice");
            var gear = Bundle.read(row.getAsJsonObject("gear"));
            var materials = Bundle.read(row.getAsJsonObject("materials"));
            require(!gear.item().equals(materials.item()) && gear.count() == 1, "Invalid choice pair");
            nodes.add(new Node(id, title, List.copyOf(criteria), gear, materials));
        }
        return new Catalog(List.copyOf(orders), List.copyOf(nodes), List.of());
    }

    // The JSON listener may omit a file after a syntax error. Distinguish that from a disabled module.
    record Load(Catalog catalog, List<String> invalid, Maintenance service, Tempering tempering, ArmorSets sets, Weaves weaves, FieldKits field, boolean roster, boolean loadout, boolean fitting, boolean decisions, boolean receipts, boolean rations, boolean finds, Departure departure, FieldLogistics logistics, int refillSeconds, Bestiary bestiary, Discovery discovery, int haulPage, int goalPage, CrewRules coordination, int notePage, int outlookPage, DepotRules depot, StationRules stations, int taskMinutes, int batchLimit, int atlasPoints, int brewBatch, CarePlan.Rule care, int marketMinutes, boolean wandering, boolean coast, boolean orchard, FirstSteps.Rule firstSteps) {
        Load(Catalog catalog, List<String> invalid) { this(catalog,invalid,Maintenance.EMPTY,Tempering.EMPTY,ArmorSets.EMPTY,Weaves.EMPTY,FieldKits.EMPTY,false,false,false,false,false,false,false,Departure.EMPTY,FieldLogistics.OFF,0,Bestiary.EMPTY,Discovery.EMPTY,0,0,CrewRules.OFF,0,0,DepotRules.OFF,StationRules.OFF,0,0,0,0,CarePlan.Rule.OFF,0,false,false,false,FirstSteps.Rule.OFF); }
    }
    static Load load(java.util.function.Function<String,JsonElement> files, Predicate<String> present,
                     java.util.function.BiConsumer<String,RuntimeException> report) {
        Catalog current=EMPTY;
        Maintenance service=Maintenance.EMPTY;
        Tempering tempering=Tempering.EMPTY;
        ArmorSets sets=ArmorSets.EMPTY;
        Weaves weaves=Weaves.EMPTY;
        FieldKits field=FieldKits.EMPTY;
        Departure departure=Departure.EMPTY;
        FieldLogistics logistics=FieldLogistics.OFF;
        DepotRules depot=DepotRules.OFF;
        StationRules stations=StationRules.OFF;
        CarePlan.Rule care=CarePlan.Rule.OFF;
        FirstSteps.Rule firstSteps=FirstSteps.Rule.OFF;
        int marketMinutes=0;
        boolean wandering=false,coast=false,orchard=false;
        int taskMinutes=0,batchLimit=0,atlasPoints=0,brewBatch=0;
        int refillSeconds=0;
        Bestiary bestiary=Bestiary.EMPTY;
        Discovery discovery=Discovery.EMPTY;
        int haulPage=0,goalPage=0,notePage=0,outlookPage=0;
        CrewRules coordination=CrewRules.OFF;
        boolean roster=false,loadout=false,fitting=false,decisions=false,receipts=false,rations=false,finds=false;
        List<String> bad=new ArrayList<>();
        for (String name : List.of("careers","choices","demand","service","refit","barter","routes","tempering","outfits","relics","manuals","suits","weaves","materials","wheels","farm","surveys","roster","loadout","fitting","decisions","receipts","rations","finds","departures","logistics","journey","bestiary","discoveries","haul","goals","coordination","notes","outlook","depot","stations","tasks","batches","atlas","brewing","care","market","wandering","coast","orchard","field_path","first_steps")) {
            try {
                var data=files.apply(name);
                if (data==null && !present.test(name)) continue;
                require(data!=null,"Unreadable exchange resource");
                if (name.equals("careers")) current=read(data,null);
                else if (name.equals("farm")) {
                    require(Collections.disjoint(bad,List.of("careers","refit","demand","barter","outfits","manuals","materials","wheels")),
                        "Cannot verify farm offers");
                    current=FarmOrders.extend(current,data);
                }
                else if (name.equals("wheels")) {
                    require(Collections.disjoint(bad,List.of("careers","refit","demand","barter","outfits","manuals","materials")),
                        "Cannot verify wheel supply");
                    current=WheelOrder.extend(current,data);
                }
                else if (name.equals("surveys")) field=FieldKits.read(data);
                else if (name.equals("roster")) roster=RepairWatch.read(data);
                else if (name.equals("loadout")) loadout=LoadoutReview.read(data);
                else if (name.equals("fitting")) fitting=PartFitPlan.read(data);
                else if (name.equals("decisions")) decisions=GearDecision.read(data);
                else if (name.equals("receipts")) receipts=GearOutcome.read(data);
                else if (name.equals("rations")) rations=FieldRation.read(data);
                else if (name.equals("finds")) finds=FieldFind.read(data);
                else if (name.equals("departures")) departure=Departure.read(data);
                else if (name.equals("depot")) depot=DepotRules.read(data);
                else if (name.equals("stations")) stations=StationRules.read(data);
                else if (name.equals("tasks")) taskMinutes=DepotTask.read(data);
                else if (name.equals("batches")) batchLimit=BatchPlan.read(data);
                else if (name.equals("atlas")) atlasPoints=FieldAtlas.read(data);
                else if (name.equals("brewing")) brewBatch=BrewPlan.read(data);
                else if (name.equals("care")) care=CarePlan.read(data);
                else if (name.equals("market")) {
                    require(brewBatch>0 && care.enabled(),"Missing brewing or care rules");
                    marketMinutes=MarketPlan.read(data);
                }
                else if (name.equals("wandering")) wandering=MarketGoods.read(data);
                else if (name.equals("orchard")) {
                    require(marketMinutes>0,"Missing orchard prerequisites");
                    orchard=OrchardPlan.read(data);
                }
                else if (name.equals("coast")) {
                    require(rations && departure.enabled() && marketMinutes>0,"Missing coast prerequisites");
                    coast=CoastPlan.read(data);
                }
                else if (name.equals("logistics")) logistics=FieldLogistics.read(data);
                else if (name.equals("coordination")) coordination=CrewRules.read(data);
                else if (name.equals("haul") || name.equals("goals") || name.equals("notes") || name.equals("outlook")) {
                    var rules=entries(data,name);
                    require(rules.size()==1,"Expected one page policy");
                    var rule=rules.get(0).getAsJsonObject();
                    fields(rule,"pageSize");
                    int size=integer(rule,"pageSize",6);
                    if(name.equals("goals"))goalPage=size;
                    else if(name.equals("notes"))notePage=size;
                    else if(name.equals("outlook"))outlookPage=size;
                    else haulPage=size;
                }
                else if (name.equals("discoveries")) discovery=Discovery.read(data);
                else if (name.equals("bestiary")) bestiary=Bestiary.read(data);
                else if (name.equals("journey")) {
                    var rules=entries(data,"journey");
                    require(rules.size()==1,"Expected one journey policy");
                    var rule=rules.get(0).getAsJsonObject();
                    fields(rule,"refillSeconds");
                    refillSeconds=integer(rule,"refillSeconds",120);
                }
                else if (name.equals("suits")) sets=ArmorSets.read(data);
                else if (name.equals("weaves")) weaves=Weaves.read(data);
                else if (name.equals("tempering")) tempering=Tempering.read(data);
                else if (name.equals("outfits")) {
                    require(Collections.disjoint(bad,List.of("careers","refit","demand","barter")),"Cannot verify master stock");
                    current=Tempering.outfits(current,data);
                }
                else if (name.equals("relics")) {
                    require(Collections.disjoint(bad,List.of("service","tempering")),"Cannot verify workshop routes");
                    var relics=RelicWorkshop.extend(service,tempering,data);
                    service=relics.service();
                    tempering=relics.tempering();
                }
                else if (name.equals("manuals")) {
                    require(Collections.disjoint(bad,List.of("careers","refit","demand","barter","outfits")),
                            "Cannot verify specialty offers");
                    current=MasterBooks.extend(current,data);
                }
                else if (name.equals("materials")) {
                    require(Collections.disjoint(bad,List.of("careers","demand","refit","barter","outfits","manuals")),
                        "Cannot verify graded requests");
                    current=GradedMarket.extend(current,data);
                }
                else if (name.equals("routes")) current=current.withRoutes(data);
                else if (name.equals("first_steps")) firstSteps=FirstSteps.Rule.read(data);
                else if (name.equals("field_path")) current=current.withFieldPath(data,rations);
                else if (name.equals("barter")) {
                    require(Collections.disjoint(bad,List.of("careers","demand","refit")),"Cannot verify barter");
                    current=current.withBarter(data);
                }
                else if (name.equals("refit")) {
                    require(!bad.contains("careers") && !bad.contains("demand"),"Cannot verify refit offers");
                    current=current.withRefit(data);
                }
                else if (name.equals("service")) service=Maintenance.read(data);
                else if (name.equals("choices")) current=new Catalog(current.orders,read(null,data).nodes,List.of());
                else {
                    require(!bad.contains("careers"),"Cannot check demand against invalid orders");
                    current=current.withDemand(data);
                }
            } catch (RuntimeException invalid) {
                bad.add(name);
                report.accept(name,invalid);
            }
        }
        return new Load(current,List.copyOf(bad),service,tempering,sets,weaves,field,roster,loadout,fitting,decisions,receipts,rations,finds,departure,logistics,refillSeconds,bestiary,discovery,haulPage,goalPage,coordination,notePage,outlookPage,depot,stations,taskMinutes,batchLimit,atlasPoints,brewBatch,care,marketMinutes,wandering,coast,orchard,firstSteps);
    }

    // Expand only the named OR groups. An old pack has no routes file, so its choices stay
    // exactly as supplied. Never fall back to a group index in a customized pack.
    Catalog withRoutes(JsonElement data) {
        var root=data.getAsJsonObject();
        fields(root,"schema","works","master");
        integer(root,"schema",1);
        return alternatives(root,Map.of("works","assembly","master","resonance"),
                Map.of("works","arcana","master","mysticism"));
    }

    Catalog withFieldPath(JsonElement data,boolean rations) {
        var root=data.getAsJsonObject();
        integer(root,"schema",1);
        if(!root.has("works")){
            fields(root,"schema","craft");
            return alternatives(root,Map.of("craft","early_crafting"),Map.of("craft","handwork"));
        }
        fields(root,"schema","craft","works");
        require(rations,"Missing field rations");
        require(nodes.stream().anyMatch(n->n.id.equals("works") &&
                n.requirements.contains(List.of("expedition:progression/mid_processing"))),"Missing production requirement");
        return alternatives(root,Map.of("craft","early_crafting","works","assembly"),
                Map.of("craft","handwork","works","provision"));
    }

    private Catalog alternatives(JsonObject root,Map<String,String> anchors,Map<String,String> allowed) {
        var existing=new HashSet<String>();
        for(var node:nodes)node.requirements.forEach(existing::addAll);
        var expanded=new ArrayList<Node>();
        int added=0;
        for(var node:nodes) {
            if(!anchors.containsKey(node.id)) { expanded.add(node); continue; }
            String anchor="expedition:progression/"+anchors.get(node.id);
            String route=root.getAsJsonPrimitive(node.id).getAsString();
            require(route.equals("expedition:progression/"+allowed.get(node.id))
                    && existing.add(route),"Unexpected or duplicate progression route");
            var groups=new ArrayList<List<String>>();
            boolean found=false;
            for(var group:node.requirements) {
                if(!group.contains(anchor)) { groups.add(group); continue; }
                require(!found,"Ambiguous route group");
                var options=new ArrayList<>(group);
                options.add(route);
                groups.add(List.copyOf(options));
                found=true;
            }
            require(found,"Missing route group");
            added++;
            expanded.add(new Node(node.id,node.title,List.copyOf(groups),node.gear,node.materials));
        }
        require(added==anchors.size(),"Missing reward node");
        return new Catalog(orders,List.copyOf(expanded),demand);
    }

    // Check the optional extension after the original catalogs. Do not regenerate a resident's
    // inventory or grant a second stock for the same material at a new price.
    Catalog withRefit(JsonElement data) {
        var all=new ArrayList<>(orders);
        var extra=read(data,null).orders();
        var jobs=new HashSet<String>();
        for(var row:extra) {
            var input=row.input().item();
            var output=row.result().item();
            require(jobs.add(row.job()) && (row.level()==2 || row.level()==4)
                    && row.uses()<=(row.level()==2?4:2) && row.xp()<=10,"Invalid refit stock");
            require(!input.equals("minecraft:emerald_block") && !output.equals("minecraft:emerald_block"),
                    "Invalid refit currency");
            for(var other:all) {
                if(other.job().equals(row.job()))
                    require(!other.input().item().equals(input) && row.level()!=other.level(),"Overlapping refit");
            }
            for(var purchase:demand)
                require(!purchase.support().item().equals(output) && !purchase.goods().item().equals(output),
                        "Direct refit buyback");
            all.add(row);
        }
        all.sort(Comparator.comparingInt(Order::level));
        return new Catalog(List.copyOf(all),nodes,demand);
    }

    // One shared price, a separate native stock per marked resident, no new profession.
    Catalog withBarter(JsonElement data) {
        var root=data.getAsJsonObject();
        fields(root,"schema","support","goods","emeralds","uses","xp");
        integer(root,"schema",1);
        var support=Bundle.read(root.getAsJsonObject("support"));
        var goods=Bundle.read(root.getAsJsonObject("goods"));
        require(support.item().equals("minecraft:bone") && support.count()>=8
            && goods.item().equals("minecraft:rotten_flesh") && goods.count()>=24,"Invalid field supplies");
        int pay=integer(root,"emeralds",1),uses=integer(root,"uses",3),xp=integer(root,"xp",4);
        require(orders.stream().noneMatch(o->o.result().item().equals(goods.item()) ||
                o.result().item().equals(support.item())),"Direct barter buyback");
        var all=new ArrayList<>(demand);
        for(String job:JOBS.stream().sorted().toList()) {
            require(demand.stream().noneMatch(d->d.job().equals(job) &&
                    (d.level()==1 || d.present(support.item(),goods.item(),CURRENCY))),"Duplicate barter");
            all.add(new Demand(job,1,support,goods,pay,uses,xp));
        }
        return new Catalog(orders,nodes,List.copyOf(all));
    }

    Catalog withDemand(JsonElement data) {
        List<Demand> rows = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Set<Set<String>> pairs = new HashSet<>();
        Set<String> excluded = new HashSet<>();
        excluded.add(CURRENCY);
        excluded.add("minecraft:emerald_block");
        for (Order order : orders) excluded.add(order.result().item());
        for (var element : entries(data,"demand")) {
            var row=element.getAsJsonObject();
            fields(row,"job","level","support","goods","emeralds","uses","xp");
            var job=row.get("job").getAsString();
            int rank=integer(row,"level",4);
            require(JOBS.contains(job) && (rank==2 || rank==4) && seen.add(job+rank), "Invalid job or rank");
            var a=Bundle.read(row.getAsJsonObject("support"));
            var b=Bundle.read(row.getAsJsonObject("goods"));
            require(!excluded.contains(a.item()) && !excluded.contains(b.item())
                && !a.item().equals(b.item()) && pairs.add(Set.of(a.item(),b.item())), "Circular or ambiguous demand");
            rows.add(new Demand(job,rank,a,b,integer(row,"emeralds",rank==2?1:3),
                integer(row,"uses",rank==2?4:2),integer(row,"xp",10)));
        }
        return new Catalog(orders,nodes,List.copyOf(rows));
    }
}
