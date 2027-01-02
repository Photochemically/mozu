package dev.expedition.exchange;

import java.util.*;

/** Compare one explicitly selected job with settled player stock. No predicted outputs or player objects. */
final class WorkReceipt {
    private WorkReceipt(){}
    static final int LIFETIME=20*60*10, LIMIT=8;
    enum Signal { CRAFT, SMELT, OTHER }
    record Window(long since,int remaining){
        static Window start(long now){return new Window(now,LIMIT);}
        boolean valid(long now){return now>=since && now-since<LIFETIME && remaining>0;}
        Window next(){return new Window(since,Math.max(0,remaining-1));}
    }
    // Stagger nearby players and occasionally catch inventory implementations with no revision bump.
    static boolean due(int turn,boolean settled,boolean changed){
        return settled && turn%10==0 && (changed || turn==0);
    }
    record Target(String item,int units,Map<String,Integer> inputs,Map<String,Integer> gaps,Signal signal){
        Target {
            inputs=Map.copyOf(inputs);
            gaps=Map.copyOf(gaps);
            if(units<1 || item.isBlank() || inputs.containsKey(item) || !inputs.keySet().containsAll(gaps.keySet()))
                throw new IllegalArgumentException("Invalid work step");
        }
        static Target from(WorkOrder.Action a){
            var signal=Signal.OTHER;
            if(!a.held()){
                String station=a.site().station();
                if(station.equals(WorkFloor.Tool.TABLE.label))signal=Signal.CRAFT;
                if(station.equals(WorkFloor.Tool.SMELT.label) || station.equals(WorkFloor.Tool.BLAST.label))
                    signal=Signal.SMELT;
            }
            return new Target(a.product(),a.units(),a.inputs(),a.gap(),signal);
        }
        boolean stopAfterGain(SupplyJob job){
            // A fixed bill asks to manufacture new items even if the finished ones are present.
            if(item.equals(ForgeProjects.EYE) || item.equals("apotheosis:sightshelf_t2"))return true;
            return !job.scope().equals("fill") && ForgeGuide.PARTS.stream().anyMatch(p->p.item().equals(item));
        }
        boolean accepts(Signal kind,String id){return kind!=Signal.OTHER && kind==signal && item.equals(id);}
    }
    record Stock(int product,Map<String,Integer> feed){
        Stock {
            feed=Map.copyOf(feed);
            if(product<0 || feed.values().stream().anyMatch(v->v<0))throw new IllegalArgumentException("Invalid stock");
        }
        int count(String id){return feed.getOrDefault(id,0);}
    }
    record Check(int gained,int batches,boolean supplied,Set<String> registered){
        Check {registered=Set.copyOf(registered);}
        boolean changed(){return gained>0 || supplied || !registered.isEmpty();}
    }
    // Describe the original order only. A new plan is always read before suggesting another batch.
    record Delivery(int wanted,int gain,int outstanding,int excess,int matched,Map<String,Integer> remaining){
        static Delivery of(Target target,int planned,int funded,Check check,Stock end){
            if(planned<0||funded<0||funded>planned)throw new IllegalArgumentException("Bad batch count");
            int wanted=Math.multiplyExact(target.units(),planned);
            int delivered=check.gained();
            int matched=check.batches()<=funded?check.batches():0;
            var left=new TreeMap<String,Integer>();
            for(String id:target.inputs().keySet())left.put(id,end.count(id));
            return new Delivery(wanted,delivered,Math.max(0,wanted-delivered),Math.max(0,delivered-wanted),
                    matched,Collections.unmodifiableMap(left));
        }
    }
    record Baseline(Target target,Stock start,Set<String> pending){
        Baseline {pending=Set.copyOf(pending);}
        boolean relevant(String track,String key){
            for(var t:MasterGoods.Track.values())
                if(t.id.equals(track) && t.keys.contains(key) && pending.contains(key))return true;
            return false;
        }
        boolean addedStock(Stock end){
            if(end.product>start.product)return true;
            return target.gaps.entrySet().stream().anyMatch(
                    e->end.count(e.getKey())-start.count(e.getKey())>=e.getValue());
        }
        Check compare(Stock end,Set<String> stillPending,boolean event){
            var newKeys=new TreeSet<>(pending);
            newKeys.removeAll(stillPending);
            int gained=Math.max(0,end.product-start.product);
            // A take callback alone can precede payment. Count only exact whole batches.
            int batches=gained/target.units;
            boolean matched=event && target.signal!=Signal.OTHER && batches>0 && gained%target.units==0
                    && target.gaps.isEmpty() && !target.inputs.isEmpty()
                    && target.inputs.entrySet().stream().allMatch(
                            e->start.count(e.getKey())-end.count(e.getKey())==(long)e.getValue()*batches);
            return new Check(gained,matched?batches:0,gained==0 && addedStock(end),newKeys);
        }
    }

    // Repeated manufacturing requests must not lead directly into making another set.
    static boolean continueAfter(SupplyJob job,Target target,Check check,WorkOrder.Action next){
        return next!=null && !(check.gained()>0 && target.stopAfterGain(job));
    }
    static String label(String key){
        return switch(key){
            case "sheet"->"坚固板"; case "alloy"->"合金"; case "woven"->"钢织星线";
            case "focus"->"星纤维或秘宝"; case "socket"->"镶孔"; case "refine"->"强化或重铸";
            default->throw new IllegalArgumentException("Unknown objective");
        };
    }
}
