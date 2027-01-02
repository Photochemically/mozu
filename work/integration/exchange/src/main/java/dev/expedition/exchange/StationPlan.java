package dev.expedition.exchange;

import java.util.*;
import java.util.function.Predicate;
import static dev.expedition.exchange.PasturePlan.*;
import static dev.expedition.exchange.DepotRules.MC;

/** One opened barrel, one finite stock. Planned outputs never enter the pool of physical items. */
final class StationPlan {
    enum Job {
        FARM("牧场"),KITCHEN("厨房"),TRIP("远征补给"),SHOP("工坊");
        final String address;
        Job(String address){this.address=address;}
        boolean covers(String barrel){return DepotRules.HUB.equals(barrel) || address.equals(barrel);}
    }
    enum Conversion {
        HAY("hay_block","wheat",9), MELON("melon_slice","melon_seeds",1), PUMPKIN("pumpkin","pumpkin_seeds",4);
        final String input,output;
        final int yield;
        Conversion(String input,String output,int yield){
            this.input=MC+input;this.output=MC+output;this.yield=yield;
        }
    }
    record Work(String method,String product,int amount,int extra){}
    static final class Row {
        final Job job;
        final Map<String,Integer> targets=new LinkedHashMap<>();
        final Map<String,Integer> personal=new LinkedHashMap<>();
        final Map<String,Integer> inBag=new LinkedHashMap<>();
        Map<String,Integer> safety=Map.of();
        String firstPiece;
        FieldKits.Mode destination;
        boolean fromFreeBag;
        StationSupply.Prepared packing=StationSupply.Prepared.NONE;
        final Map<String,Integer> held=new LinkedHashMap<>(),missing=new LinkedHashMap<>();
        final Map<String,Integer> alternative=new LinkedHashMap<>(),replaces=new LinkedHashMap<>();
        final List<Work> work=new ArrayList<>();
        final List<String> notes=new ArrayList<>();
        JourneyBook.Stock picked=ReturnOrder.NONE,waiting=ReturnOrder.NONE;
        String title;
        Row(Job job){this.job=job;title=job.address;}
        void gap(String id,int n){if(n>0)missing.merge(id,n,Integer::sum);}
        void make(String method,String product,int amount,int extra){
            if(amount>0)work.add(new Work(method,product,amount,extra));
        }
    }

    final List<Row> rows=new ArrayList<>();
    private final Map<String,Integer> free=new LinkedHashMap<>();
    private final Map<String,Integer> previous;
    Map<String,Integer> usedEarlier=Map.of();
    static StationPlan batch(Map<String,Integer> stock,Map<String,Integer> previous){
        return new StationPlan(stock,TaskStock.MAX_TYPES,Map.copyOf(previous));
    }
    int reserveDue(String id){return Math.max(0,FarmOrders.reserve(id)-previous.getOrDefault(id,0));}
    StationPlan(Map<String,Integer> stock){this(stock,27,Map.of());}
    static StationPlan preview(Map<String,Integer> stock){return new StationPlan(stock,TaskStock.MAX_TYPES,Map.of());}
    private StationPlan(Map<String,Integer> stock,int slots,Map<String,Integer> previous){
        this.previous=previous;
        if(stock.size()>slots)throw new IllegalArgumentException();
        int total=0;
        for(var e:stock.entrySet()){
            int count=e.getValue();
            if(count<1 || count>slots*64)throw new IllegalArgumentException();
            total+=count;
            free.put(e.getKey(),count);
        }
        if(total>slots*64)throw new IllegalArgumentException();
    }
    int left(String id){return free.getOrDefault(id,0);}
    Map<String,Integer> remaining(){return Collections.unmodifiableMap(free);}
    Row row(Job job){
        if(rows.stream().anyMatch(r->r.job==job))throw new IllegalStateException("Repeated station");
        var row=new Row(job);
        rows.add(row);
        return row;
    }
    void hold(Row r,String id,int n){
        if(n<0 || n>left(id))throw new IllegalArgumentException("Overdrawn stock");
        if(n==0)return;
        free.put(id,left(id)-n);
        r.held.merge(id,n,Integer::sum);
    }
    // Only the unfilled quantity can generate a manufacturing or restock request.
    int draw(Row r,String id,int wanted){
        int used=Math.min(wanted,left(id));
        hold(r,id,used);
        return wanted-used;
    }
    private int reserveGap(String id){
        int prior=rows.stream().mapToInt(line->line.held.getOrDefault(id,0)).sum();
        return Math.max(0,PasturePlan.keep(id)-prior-previous.getOrDefault(id,0));
    }
    private void keep(Row r,String id){
        draw(r,id,reserveGap(id));
    }

    // A recipe can legitimately need materials from another filter. Never recommend sending those units away.
    record Shared(int slot,int local,int outside){}
    List<Shared> shared(DepotInventory.Row line,List<RefillPlan.Cell> cells){
        var remaining=new HashMap<String,Integer>();
        for(var r:rows)r.held.forEach((id,n)->remaining.merge(id,n,Integer::sum));
        var result=new ArrayList<Shared>();
        for(int i:line.misplaced()){
            if(i<1 || i>DepotPlan.SLOTS)throw new IllegalArgumentException();
            var c=cells.get(i-1);
            int n=Math.min(c.count(),remaining.getOrDefault(c.id(),0));
            if(n>0)remaining.merge(c.id(),-n,Integer::sum);
            result.add(new Shared(i,n,c.count()-n));
        }
        return List.copyOf(result);
    }

    void farm(Map<Herd,Group> herds,Predicate<Conversion> active){
        var r=row(Job.FARM);
        var feed=PasturePlan.allocate(herds,id->left(id)+previous.getOrDefault(id,0));
        for(var h:Herd.values())for(var id:h.foods)keep(r,id);
        feed.taken().forEach((id,n)->hold(r,id,n));
        int pending=0,grain=0,seeds=0;
        for(var share:feed.groups()){
            var h=share.herd();
            int pairs=share.group().ready()/2;
            int need=(pairs-share.pairs())*2;
            pending+=pairs;
            if(pairs>0)r.notes.add(h.label+" "+pairs+" 对，现成饲料够 "+share.pairs()+" 对");
            // Preserve a single spare if a pair is one short. Shared carrots are spent just once.
            for(String id:h.foods)need=draw(r,id,need);
            switch(h){
                case COW,SHEEP -> grain+=need;
                case CHICKEN -> seeds+=need;
                case PIG -> r.gap(MC+"beetroot",need);
                case RABBIT -> r.gap(MC+"dandelion",need);
            }
        }
        r.title="牧场 · 待配 "+pending+" 对";
        if(pending==0)r.notes.add("附近没有待配整对，已有种料仍保留。");
        if(grain>0)r.gap(MC+"wheat",convert(r,Conversion.HAY,grain,active));
        if(seeds>0){
            seeds=convert(r,Conversion.MELON,seeds,active);
            seeds=convert(r,Conversion.PUMPKIN,seeds,active);
            if(seeds>0){
                int reserve=seedShortage(r,MC+"wheat_seeds");
                r.gap(MC+"wheat_seeds",seeds+reserve);
                if(reserve>0)r.notes.add("缺口含小麦种子留种 "+reserve+" 份。");
            }
        }
        if(!r.missing.isEmpty())r.notes.add("鸡可换其他普通种子，猪兔可用留种后的胡萝卜。");
    }
    private int seedShortage(Row r,String seed){
        return Math.max(0,PasturePlan.keep(seed)-previous.getOrDefault(seed,0)-r.held.getOrDefault(seed,0));
    }
    private int convert(Row row,Conversion c,int need,Predicate<Conversion> active){
        if(need==0 || left(c.input)==0 || !active.test(c))return need;
        int reserve=seedShortage(row,c.output);
        int runs=Math.min(left(c.input),(need+reserve+c.yield-1)/c.yield);
        if(runs*c.yield<=reserve)return need;
        hold(row,c.input,runs);
        int n=runs*c.yield;
        row.make("手作 ×"+runs,c.output,n,Math.max(0,n-need-reserve));
        if(reserve>0)row.notes.add("新取种先留 "+reserve+" 份再喂鸡。");
        return Math.max(0,need+reserve-n);
    }

    void kitchen(int rounds,Predicate<KitchenPrep.Route> active){kitchen(rounds,active,null);}
    void kitchen(int rounds,Predicate<KitchenPrep.Route> active,Catalog.Demand single){
        if(rounds<1 || rounds>2)throw new IllegalArgumentException();
        var r=row(Job.KITCHEN);
        if(single==null){
            for(String crop:List.of("potato","kelp","cocoa_beans","sweet_berries"))keep(r,MC+crop);
        }else{
            if(!FarmOrders.BASKETS.contains(single))throw new IllegalArgumentException();
            for(var route:KitchenPrep.Route.values())
                if(route.product.equals(single.goods().item()) || route.product.equals(single.support().item()))
                    for(String id:route.bill)keep(r,id);
        }
        var demand=new LinkedHashMap<String,Integer>();
        for(var basket:single==null?FarmOrders.BASKETS:List.of(single))for(var item:List.of(basket.support(),basket.goods()))
            demand.merge(item.item(),rounds*item.count(),Integer::sum);
        var usable=new EnumMap<KitchenPrep.Route,Boolean>(KitchenPrep.Route.class);
        var started=EnumSet.noneOf(KitchenPrep.Route.class);
        for(var goal:demand.entrySet()){
            String id=goal.getKey();
            int target=goal.getValue()+reserveDue(id);
            r.targets.put(id,target);
            int need=draw(r,id,target);
            for(var route:KitchenPrep.Route.values()){
                if(need==0 || !id.equals(route.product))continue;
                int runs=(need+route.count-1)/route.count;
                for(var part:route.bill)runs=Math.min(runs,left(part)/Collections.frequency(route.bill,part));
                if(runs==0 || !usable.computeIfAbsent(route,active::test))continue;
                for(var part:route.bill)hold(r,part,runs);
                started.add(route);
                int n=runs*route.count;
                r.make(route.method+" ×"+runs,id,n,Math.max(0,n-need));
                need=Math.max(0,need-n);
            }
            r.gap(id,need);
        }
        r.missing.forEach((id,n)->alternative(r,id,n,started,single!=null,route->usable.computeIfAbsent(route,active::test)));
        if(single==null)r.title="厨房 · 三份收购单各 "+rounds+" 轮";
        else r.title="厨房 · 单项收购 ×"+rounds;
        if(demand.containsKey(MC+"bread"))r.notes.add("含自留面包 2、烤马铃薯 4。");
        r.notes.add("按常价备菜，另查报价和补货，不预支交易所得。");
    }

    // Only choose ONE alternative per missing product. Complete and conditional work never share inputs.
    // If a batch exhausted both inputs, allow the same recipe to finish its own outstanding order.
    private void alternative(Row r,String product,int lack,Set<KitchenPrep.Route> started,boolean fromScratch,Predicate<KitchenPrep.Route> active){
        if(lack<=0)return;
        Map<String,Integer> chosen=Map.of();
        int best=Integer.MAX_VALUE;
        KitchenPrep.Route chosenRoute=null;
        for(var route:KitchenPrep.Route.values()){
            if(!route.product.equals(product))continue;
            int runs=(lack+route.count-1)/route.count;
            var bill=new LinkedHashMap<String,Integer>();
            for(var id:route.bill)bill.merge(id,runs,Integer::sum);
            // Restocking the quoted raw inputs must still cover seed retained on the next check.
            bill.replaceAll((id,n)->n+reserveGap(id));
            int cost=0,covered=0;
            for(var e:bill.entrySet()){
                int have=Math.min(left(e.getKey()),e.getValue());
                cost+=e.getValue()-have;
                covered+=have;
            }
            if((fromScratch || covered>0 || started.contains(route)) && cost<best && active.test(route)){
                best=cost;
                chosen=bill;
                chosenRoute=route;
            }
        }
        option(r,product,lack,chosen);
        if(chosenRoute!=null && fromScratch){
            int batches=(lack+chosenRoute.count-1)/chosenRoute.count;
            r.notes.add("补足原料后可再"+chosenRoute.method+" ×"+batches+"，产出 "+(batches*chosenRoute.count)+" 件。");
        }
    }
    void option(Row r,String product,int lack,Map<String,Integer> chosen){
        chosen.forEach((id,n)->{
            int rest=draw(r,id,n);
            if(rest>0)r.alternative.merge(id,rest,Integer::sum);
        });
        if(!chosen.isEmpty())r.replaces.put(product,lack);
    }

    // A manual packing hint only. No other player, parcel or pending deposit is part of this bill.
    // Personal expedition goods have already reduced the trip goal and must not be offered twice.
    DepotPlan.Receipt topUp(List<DepotRules.Good> goods,List<RefillPlan.Cell> snapshot,int limit){
        return topUp(goods,snapshot,limit,false);
    }
    DepotPlan.Receipt topUp(List<DepotRules.Good> goods,List<RefillPlan.Cell> snapshot,int limit,boolean raw){
        return topUp(goods,snapshot,limit,raw,protection(rows));
    }
    static Map<String,Integer> protection(List<Row> rows){
        var keep=new LinkedHashMap<String,Integer>();
        // A common protected floor appears on several rows. Count once, then add distinct workshop draws.
        for(var row:rows){
            row.safety.forEach((id,n)->keep.merge(id,n,Math::max));
            row.packing.keep().forEach((id,n)->keep.merge(id,n,Math::max));
        }
        for(var row:rows){
            row.personal.forEach((id,n)->keep.merge(id,n,Integer::sum));
            row.inBag.forEach((id,n)->keep.merge(id,n,Integer::sum));
        }
        return keep;
    }
    DepotPlan.Receipt topUp(List<DepotRules.Good> goods,List<RefillPlan.Cell> snapshot,int limit,boolean raw,
                            Map<String,Integer> keep){
        var need=new LinkedHashMap<String,Integer>();
        for(var row:rows)if(row.job!=Job.TRIP){
            var requested=raw?TaskStock.difference(row.missing,row.replaces):row.missing;
            requested.forEach((id,n)->need.merge(id,n,Integer::sum));
            if(raw)row.alternative.forEach((id,n)->need.merge(id,n,Integer::sum));
        }
        var bag=snapshot.subList(DepotPlan.SLOTS,DepotPlan.SLOTS*2);
        var targets=new ArrayList<DepotRules.Good>();
        for(var g:goods){
            int n=need.getOrDefault(g.id(),0);
            if(n==0)continue;
            int held=bag.stream().filter(c->c.kind()==RefillPlan.Kind.GOODS && c.id().equals(g.id()))
                .mapToInt(RefillPlan.Cell::count).sum();
            targets.add(new DepotRules.Good(g.id(),Math.max(Math.max(g.keep(),keep.getOrDefault(g.id(),0)),held-n)));
        }
        return DepotPlan.deliver(DepotPlan.quote(targets,bag,limit),snapshot);
    }

    // Minimise missing wool first, then prefer using existing furniture and the fullest colour stack.
    String palette(List<String> colours){return palette(colours,true,true);}
    String palette(List<String> colours,boolean bed,boolean carpet){
        String best="white";
        int shortage=6,cost=6,most=-1;
        for(String colour:colours){
            int wool=left(MC+colour+"_wool");
            int bill=(bed && left(MC+colour+"_bed")==0?3:0)+(carpet && left(MC+colour+"_carpet")<3?2:0);
            int missing=Math.max(0,bill-wool);
            if(missing<shortage || missing==shortage && (bill<cost || bill==cost && wool>most)){
                best=colour;shortage=missing;cost=bill;most=wool;
            }
        }
        return best;
    }

    interface Craft {
        boolean known(RoomPlan.Piece piece);
        default boolean slabs(String species){return false;}
        default OrchardPlan.Cut cut(OrchardPlan.Log log){return OrchardPlan.Cut.NONE;}
        default Set<BookBinding.Route> bindings(){return Set.of();}
        boolean accepts(RoomPlan.Piece piece,int index,String item);
    }
    record Requirement(RoomPlan.Piece piece,int index){
        String example(){return piece.grid().get(index);}
    }
    static final RoomPlan.Piece HIDE=new RoomPlan.Piece("leather",1,2,
        "rabbit_hide","rabbit_hide","rabbit_hide","rabbit_hide");
    void room(String colour,Craft craft){build(RoomPlan.room(colour),craft);}
    void build(List<RoomPlan.Piece> pieces,Craft craft){
        var r=row(Job.SHOP);
        var parts=new ArrayList<RoomPlan.Piece>();
        var inputs=new ArrayList<Requirement>();
        for(var piece:pieces){
            if(r.targets.put(piece.product(),piece.amount())!=null)throw new IllegalArgumentException();
            int need=draw(r,piece.product(),piece.amount());
            if(need==0)continue;
            if(!craft.known(piece)){
                r.gap(piece.product(),need);
                r.notes.add("有手作配方无法核实，请直接补成品。");
                continue;
            }
            parts.add(piece);
            for(int i=0;i<piece.grid().size();i++)inputs.add(new Requirement(piece,i));
        }
        var ids=List.copyOf(free.keySet());
        var bill=BenchPlan.preview(inputs,ids,this::left,(slot,id)->craft.accepts(slot.piece(),slot.index(),id));
        for(int i=0;i<ids.size();i++)hold(r,ids.get(i),bill.used().get(i));
        var incomplete=new HashSet<RoomPlan.Piece>();
        var deficits=OrchardPlan.boards(this,r,bill.deficits(),craft);
        int books=(int)deficits.stream().filter(c->c.example().equals(BookBinding.BOOK)).count();
        int bound=books==0?0:BookBinding.prepare(this,r,books,craft.bindings());
        for(var cell:deficits){
            if(bound>0 && cell.example().equals(BookBinding.BOOK)){bound--;continue;}
            if(cell.example().equals(HIDE.product()) && left(MC+"rabbit_hide")>=4 && craft.known(HIDE)){
                hold(r,MC+"rabbit_hide",4);
                r.make("先拼皮",HIDE.product(),1,0);
            }else{
                if(cell.example().equals(HIDE.product()) && left(MC+"rabbit_hide")>0 && craft.known(HIDE)){
                    option(r,HIDE.product(),1,Map.of(MC+"rabbit_hide",4));
                    r.notes.add("可补齐四张兔子皮先做一张皮革，或直接补皮革。");
                }
                r.gap(cell.example(),1);
                incomplete.add(cell.piece());
            }
        }
        for(var part:parts)if(!incomplete.contains(part)){
            int held=r.held.getOrDefault(part.product(),0);
            r.make("手作",part.product(),part.amount(),held);
        }
        r.title="工坊 · 一套新屋";
        r.notes.add("先用已有成品。同类木板、木台阶、木棍和线材按配方替换，缺口只列一种样本。");
    }
}
