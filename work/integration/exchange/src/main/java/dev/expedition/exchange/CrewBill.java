package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.Catalog.require;
import static dev.expedition.exchange.CrewPlan.Job;
import static dev.expedition.exchange.FieldKits.Mode;

/** Calculated on demand. Only finished supply counts enter. No ingredients, kit identities or journals. */
record CrewBill(Map<Job,Line> lines){
    CrewBill {lines=Map.copyOf(lines);}
    record Stock(int lights,int meals,int powders){
        Stock {
            require(lights>=0 && meals>=0 && powders>=0 && lights<=2368 && meals<=2368 && powders<=2368,
                "Invalid carried count");
        }
        static Stock read(DepartureBag bag,Mode mode){
            var r=FieldRation.valueOf(mode.name());
            return new Stock(bag.light.packed(mode==Mode.DIVE),bag.food(r)+bag.bottles(r),
                bag.powders(FieldFind.valueOf(mode.name())));
        }
    }
    record Line(int target,int packed,int move,int produce,int personalTransfer,int unclaimed,Map<UUID,Integer> toMake){
        Line {toMake=Map.copyOf(toMake);}
    }
    static CrewBill read(SupplyTeams.Group team,UUID me,Departure.Target each,Map<UUID,Stock> stock,Set<Job> active){
        var ids=team.members();
        int self=ids.indexOf(me);
        require(self>=0 && ids.size()<=4 && stock.size()==ids.size() && stock.keySet().containsAll(ids),"Roster mismatch");
        var ordered=ids.stream().map(stock::get).toList();
        var result=new EnumMap<Job,Line>(Job.class);
        var extras=new HashMap<UUID,Integer>();
        for(var job:Job.values()){
            if(!job.supply || !active.contains(job))continue;
            var split=switch(job){
                case LIGHTS -> ProvisionOrder.Split.of(ordered.stream().map(Stock::lights).toList(),each.lights());
                case MEALS -> ProvisionOrder.Split.of(ordered.stream().map(Stock::meals).toList(),each.meals());
                case POWDERS -> ProvisionOrder.Split.of(ordered.stream().map(Stock::powders).toList(),each.powders());
                default -> throw new IllegalArgumentException();
            };
            // Divide only what is missing after hand-offs. Rotate remainders before giving anyone a second one.
            var volunteers=new ArrayList<>(team.plan().volunteers(job));
            volunteers.sort(Comparator.comparingInt(id->extras.getOrDefault(id,0)));
            var amounts=new HashMap<UUID,Integer>();
            int count=volunteers.size();
            for(int i=0;i<count;i++){
                UUID id=volunteers.get(i);
                boolean extra=i<split.produce()%count;
                if(extra)extras.merge(id,1,Integer::sum);
                amounts.put(id,split.produce()/count+(extra?1:0));
            }
            result.put(job,new Line(split.target(),split.packed(),split.move(),split.produce(),
                split.transfer().get(self),count==0?split.produce():0,amounts));
        }
        return new CrewBill(result);
    }
}
