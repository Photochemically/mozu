package dev.expedition.exchange;

import java.util.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import static dev.expedition.exchange.StudyUse.*;

/** Read only on explicit inspection. A bookmark identifies a plan, never an inventory reservation. */
final class StudyUseProbe {
    private StudyUseProbe(){}
    record Review(Stock stock,SupplyJob bookmark,List<Choice> choices,Map<String,Integer> stages,
                  int worn,int unsupported,boolean wand){}
    static int count(ServerPlayer p,String id,boolean withOffhand){
        var sample=ForgeGuide.sample(id);
        if(sample.isEmpty())return 0;
        var inv=p.getInventory();
        int total=0;
        int size=withOffhand?inv.getContainerSize():inv.items.size();
        for(int i=0;i<size;i++){
            var s=inv.getItem(i);
            if(!s.isEmpty()&&s.getCount()<=Math.min(64,s.getMaxStackSize())&&RepairWatch.safe(s)
                    &&ItemStack.isSameItemSameTags(sample,s))total+=s.getCount();
        }
        return total;
    }
    private static Set<String> pending(ServerPlayer p){
        var keys=new HashSet<String>();
        for(var t:MasterDesk.enabled(Exchange.catalog())){
            var todo=MasterDesk.pending(p,t);
            if(todo==null)throw new IllegalArgumentException("Research changed");
            keys.addAll(todo);
        }
        if(MidDesk.available(p)){
            for(var way:MidDesk.enabled(Exchange.catalog(),Exchange.loaded.rations())){
                if(way!=MidPlan.Way.BASE&&way!=MidPlan.Way.ARCANA)continue;
                var todo=MidDesk.pending(p,way);
                if(todo==null)throw new IllegalArgumentException("Workshop changed");
                keys.addAll(todo);
            }
        }
        return Set.copyOf(keys);
    }
    record Materials(Stock stock,SupplyJob bookmark,boolean wand){}
    static Materials materials(ServerPlayer p){
        var ids=new LinkedHashSet<>(MATERIALS);
        ids.addAll(FINISHED);
        var bag=new TreeMap<String,Integer>();
        for(var id:ids){
            int n=count(p,id,false);
            if(n>0)bag.put(id,n);
        }
        boolean wand=p.getInventory().items.stream().anyMatch(s->!s.isEmpty()&&WAND.equals(CareerOrders.id(s)));
        var care=StudyCare.read(p,Set.of());
        SupplyJob bookmark=null;
        Map<String,Integer> reserved=Map.of();
        boolean uncertain=care.limited();
        if(JourneyLog.enabled()){
            try{
                var root=Exchange.ledger(p);
                if(root==null)throw new IllegalArgumentException("Unavailable ledger");
                bookmark=SupplyJob.read(root,p.getUUID());
                if(bookmark!=null&&!MasterDesk.completed(p,bookmark)){
                    var quote=SourceProbe.read(p,bookmark);
                    reserved=quote.applied();
                    uncertain|=quote.manual()!=0;
                }
            }catch(RuntimeException|LinkageError stale){uncertain=true;}
        }
        return new Materials(new Stock(bag,care.urgent(),reserved,pending(p),uncertain),bookmark,wand);
    }
    static Review read(ServerPlayer p){
        var input=materials(p);
        var stock=input.stock();
        var options=new ArrayList<Choice>();
        var stages=new HashMap<String,Integer>();
        var rules=Exchange.loaded.tempering().targets();
        int worn=0,unsupported=0;
        for(var slot:RepairWatch.SLOTS){
            if(slot==EquipmentSlot.OFFHAND)continue;
            var original=p.getItemBySlot(slot);
            if(original.isEmpty())continue;
            String id=CareerOrders.id(original);
            if(!rules.containsKey(id))continue;
            if(original.getCount()!=1||!RepairWatch.safe(original)){unsupported++;continue;}
            var item=original.copy();
            var wear=RepairWatch.inspect(item);
            if(wear==null){unsupported++;continue;}
            if(wear.band()>0)worn++;
            String place=RepairWatch.place(slot);
            int start=options.size();
            for(var rule:rules.get(id)){
                var first=ArmorBench.plan(item.copy(),rule,0);
                var q=first.quote();
                if(q==null)continue;
                var split=stock.split(rule.material(),q.units());
                var row=new Choice(place,id,slot==EquipmentSlot.MAINHAND,wear.band()>0,rule.material(),q,split,
                        p.getAbilities().instabuild?0:Math.max(0,q.cost()-p.experienceLevel));
                options.add(row);
                if(rule.material().equals(MasterGoods.WOVEN)&&!row.wornOut()&&!split.uncertain()&&!split.register()){
                    var chain=new ArrayList<Tempering.Quote>();
                    var next=first;
                    for(int i=0;i<rule.cap()&&next.quote()!=null;i++){
                        chain.add(next.quote());
                        if(next.quote().mark().rank()>=rule.cap())break;
                        next=ArmorBench.plan(next.output(),rule,0);
                    }
                    int before=StudyUse.chain(chain,split.free()).steps();
                    int after=StudyUse.chain(chain,split.free()+2).steps();
                    if(after>before)stages.put(place,after-before);
                }
            }
            if(options.size()==start&&wear.band()==0)unsupported++;
        }
        options.sort(ORDER);
        return new Review(stock,input.bookmark(),List.copyOf(options),Map.copyOf(stages),worn,unsupported,input.wand());
    }
}
