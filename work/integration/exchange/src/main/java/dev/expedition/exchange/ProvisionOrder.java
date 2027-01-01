package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.Departure.*;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.FieldRation.WRAP;
import static dev.expedition.exchange.FieldMachines.*;

/** A new bill on every request. No reservations survive the command. */
final class ProvisionOrder {
    record Pack(int lights,int meals,int powders,Map<String,Integer> raw) {
        Pack {raw=Map.copyOf(raw);}
    }
    // Transfer is positive for the receiver, negative for the donor. The remainder needs production.
    record Split(int target,int packed,int move,int produce,List<Integer> transfer) {
        static Split of(List<Integer> counts,int each){
            int deficit=0,surplus=0,total=0;
            for(int qty:counts){
                deficit+=Math.max(0,each-qty);
                surplus+=Math.max(0,qty-each);
                total+=qty;
            }
            int send=Math.min(deficit,surplus),receive=send;
            var shares=new ArrayList<Integer>();
            for(int qty:counts){
                int give=Math.min(send,Math.max(0,qty-each));
                int take=Math.min(receive,Math.max(0,each-qty));
                shares.add(take-give);
                send-=give;
                receive-=take;
            }
            return new Split(each*counts.size(),total,Math.min(deficit,surplus),
                Math.max(0,deficit-surplus),List.copyOf(shares));
        }
    }

    record Grind(FieldFind.Source input,boolean mill,int energy,int units){
        int output(){return input.count()*units;}
        long cost(){return (long)units*energy;}
    }
    // Three alternative raw materials. Prefer no overrun, then the fewest operations.
    // Work is bounded by the order (at most 64), not by the number of stacks in the team.
    static List<Grind> grind(int need,Map<String,Integer> raw,List<FieldFind.Supply> routes){
        if(need<0 || need>64 || routes.size()>3)throw new IllegalArgumentException();
        if(need==0)return List.of();
        record Pick(int units,List<Grind> lines){}
        Pick[] best=new Pick[need+3];
        best[0]=new Pick(0,List.of());
        var seen=new HashSet<String>();
        for(var route:routes){
            var src=route.source();
            if(!seen.add(src.id()) || src.count()<1 || src.count()>3)throw new IllegalArgumentException();
            if(!route.mill() && route.energy()==0)continue;
            int have=raw.getOrDefault(src.id(),0);
            for(int i=need-1;i>=0;i--){
                var prev=best[i];
                if(prev==null)continue;
                for(int n=1;n<=have;n++){
                    int next=i+n*src.count();
                    if(best[next]==null || best[next].units>prev.units+n){
                        var lines=new ArrayList<>(prev.lines);
                        lines.add(new Grind(src,route.mill(),route.energy(),n));
                        best[next]=new Pick(prev.units+n,List.copyOf(lines));
                    }
                    if(next>=need)break;
                }
            }
        }
        for(int i=need;i<best.length;i++)if(best[i]!=null)return best[i].lines;
        for(int i=need-1;i>=0;i--)if(best[i]!=null)return best[i].lines;
        return List.of();
    }

    record Routes(Set<Lamp> lamps,Set<String> deploy,boolean hand,boolean hot,
                  int spout,boolean bottle,List<FieldFind.Supply> mills,CoastPlan.Routes coast){
        Routes(Set<Lamp> lamps,Set<String> deploy,boolean hand,boolean hot,int spout,boolean bottle,List<FieldFind.Supply> mills){
            this(lamps,deploy,hand,hot,spout,bottle,mills,null);
        }
    }
    final CoastPlan.Plan shore;
    int prepared(){return food.total()+shore.local();}
    final Split lights,meals,powders;
    final LightPlan lamps;
    final FieldRation.Batch food;
    final List<Grind> grind;
    final int missingMeals;
    final FieldRation.Batch conditional;
    final int basesToProcess;
    final List<Map<String,Integer>> afterFluid=new ArrayList<>();
    final List<Map<String,Integer>> assigned=new ArrayList<>();
    private final Map<String,Integer> stock=new HashMap<>();
    private final List<Pack> packs;
    private int have(String id){return stock.getOrDefault(id,0);}

    // Allocate from the same remaining stacks in stable join order, including shared shards.
    private void take(String id,int count){take(id,count,assigned);}
    private void take(String id,int count,List<Map<String,Integer>> ledger){
        if(count==0)return;
        if(count<0 || count>have(id))throw new IllegalStateException("Input overbooked");
        stock.put(id,have(id)-count);
        for(int i=0;i<packs.size() && count>0;i++){
            var bill=ledger.get(i);
            int booked=assigned.get(i).getOrDefault(id,0)+afterFluid.get(i).getOrDefault(id,0);
            int part=Math.min(count,packs.get(i).raw.getOrDefault(id,0)-booked);
            if(part>0)bill.merge(id,part,Integer::sum);
            count-=part;
        }
        if(count!=0)throw new IllegalStateException("Unassigned input");
    }

    ProvisionOrder(Mode mode,Target target,List<Pack> packs,Routes routes){
        if(packs.isEmpty() || packs.size()>4)throw new IllegalArgumentException();
        this.packs=List.copyOf(packs);
        for(var pack:packs){
            pack.raw.forEach((id,n)->stock.merge(id,n,Integer::sum));
            assigned.add(new LinkedHashMap<>());
            afterFluid.add(new LinkedHashMap<>());
        }
        lights=Split.of(packs.stream().map(Pack::lights).toList(),target.lights());
        meals=Split.of(packs.stream().map(Pack::meals).toList(),target.meals());
        powders=Split.of(packs.stream().map(Pack::powders).toList(),target.powders());
        boolean dive=mode==Mode.DIVE;
        var available=EnumSet.noneOf(Lamp.class);
        available.addAll(routes.lamps);
        // A deployer is an alternative to crafting. Count each stick and each fuel only once.
        var input=new HashMap<>(stock);
        boolean manual=available.contains(Lamp.TORCH);
        if(!manual && !routes.deploy.isEmpty()){
            available.add(Lamp.TORCH);
            for(var fuel:List.of(COAL,CHARCOAL))if(!routes.deploy.contains(fuel))input.remove(fuel);
        }
        var raw=DepartureLights.count(Map.of(),input);
        lamps=raw.plan(dive,lights.produce,available);
        take(STICK,lamps.batches());
        int fuel=lamps.batches();
        for(boolean auto:List.of(true,false))for(var id:List.of(COAL,CHARCOAL)){
            if(routes.deploy.contains(id)!=auto || (!auto && !manual))continue;
            int n=Math.min(fuel,have(id));
            take(id,n);
            fuel-=n;
        }
        if(fuel!=0)throw new IllegalStateException("Missing fuel");
        take("minecraft:torch",Math.min(raw.torches(),lamps.lanterns()));
        take("minecraft:iron_nugget",8*lamps.lanterns());
        take("minecraft:glowstone_dust",4*lamps.glow());
        take("minecraft:prismarine_shard",lamps.reserved());
        take("minecraft:prismarine_crystals",5*lamps.sea());

        var r=FieldRation.valueOf(mode.name());
        var kitchen=new FieldRation.Stock(0,have(r.food),have(r.hand),have(r.basin),routes.hand,routes.hot);
        food=cook(kitchen,have(WRAP),meals.produce);
        take(r.food,food.total());
        take(r.hand,food.hand());
        take(r.basin,food.mix());
        take(WRAP,food.hand()+food.mix());
        shore=CoastPlan.ready(dive?routes.coast:null,stock,meals.produce-food.total());
        shore.held.forEach(this::take);
        missingMeals=Math.max(0,meals.produce-prepared());

        // Reserve a second, explicitly conditional batch only if all dry inputs exist.
        // The chocolate press has no item input. No fluid in a tank is ever assumed to be present.
        String rawFood=r.base().input();
        int extra=routes.spout>0 || routes.bottle && rawFood!=null
            ?(rawFood==null?missingMeals+1:have(rawFood)):0;
        var next=new FieldRation.Stock(0,have(r.food)+extra,have(r.hand),have(r.basin),routes.hand,routes.hot);
        conditional=cook(next,have(WRAP),missingMeals);
        basesToProcess=Math.max(0,conditional.total()-have(r.food));
        if(rawFood!=null)take(rawFood,basesToProcess,afterFluid);
        take(r.food,conditional.total()-basesToProcess,afterFluid);
        take(r.hand,conditional.hand(),afterFluid);
        take(r.basin,conditional.mix(),afterFluid);
        take(WRAP,conditional.hand()+conditional.mix(),afterFluid);

        grind=grind(powders.produce,stock,routes.mills);
        for(var row:grind)take(row.input.id(),row.units);
    }
    int used(String id){return assigned.stream().mapToInt(b->b.getOrDefault(id,0)).sum();}
    int powderOutput(){return grind.stream().mapToInt(Grind::output).sum();}
    int shortage(String id,int need){return Math.max(0,need-have(id));}
}
