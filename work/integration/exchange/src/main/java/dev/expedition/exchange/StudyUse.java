package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.MasterGoods.*;

/** Alternatives for a single operation. Never pool future rewards or spend one stack on several slots. */
final class StudyUse {
    private StudyUse(){}
    static final String WAND="create:wand_of_symmetry";
    static final List<String> MATERIALS=List.of(WOVEN,FIBER,MidGoods.PEARL_ID,MidGoods.DARK);
    static final List<String> FINISHED=List.of(SHEET,ForgePlan.CRIMSON,ForgeSupply.AZURE,WOVEN,FIBER,
            PEARL,SOCKET,REFINE,TABLE,WAND);
    static boolean standard(Catalog.Node node){
        return node!=null&&node.id().equals("master")&&node.gear().equals(new Catalog.Bundle(WAND,1))
                &&node.materials().equals(new Catalog.Bundle(WOVEN,2));
    }
    record Stock(Map<String,Integer> carried,Map<String,Integer> repairs,Map<String,Integer> orders,
                 Set<String> pending,boolean uncertain){
        Stock{
            carried=SourceBill.positive(carried);repairs=SourceBill.positive(repairs);orders=SourceBill.positive(orders);
            pending=Set.copyOf(pending);
        }
        int count(String id){return carried.getOrDefault(id,0);}
        boolean register(String id){
            if(count(id)==0)return false;
            if(id.equals(MidGoods.DARK))return pending.contains("materials");
            if(id.equals(MidGoods.PEARL_ID))return pending.contains("pearl");
            return pending.stream().anyMatch(k->GOALS.getOrDefault(k,List.of()).contains(id));
        }
        Allocation split(String id,int units){
            if(units<=0)throw new IllegalArgumentException("Empty enhancement");
            int n=count(id);
            int repair=Math.min(n,repairs.getOrDefault(id,0));
            int work=Math.min(n-repair,orders.getOrDefault(id,0));
            return new Allocation(n,repair,work,units,register(id),uncertain);
        }
    }
    record Allocation(int held,int repair,int work,int units,boolean register,boolean uncertain){
        int free(){return held-repair-work;}
        int shortage(){return Math.max(0,units-free());}
        int left(){return Math.max(0,free()-units);}
        boolean blocked(){return register||uncertain||shortage()!=0;}
    }
    record Choice(String place,String item,boolean held,boolean wornOut,String material,Tempering.Quote quote,
                  Allocation split,int levelsShort){
        boolean ready(){return !wornOut&&!split.blocked()&&levelsShort==0;}
        boolean bonusHelps(){return material.equals(WOVEN)&&!wornOut&&!split.uncertain&&!split.register
                &&split.shortage()>0&&split.shortage()<=2;}
    }
    static final Comparator<Choice> ORDER=Comparator.<Choice,Boolean>comparing(c->!c.ready())
            .thenComparing(Choice::wornOut).thenComparing(c->c.split.shortage()>0)
            .thenComparing(c->c.split.register).thenComparing(c->!c.held)
            .thenComparingInt(c->c.split.shortage()).thenComparingInt(Choice::levelsShort)
            .thenComparingInt(c->c.quote.cost()).thenComparing(Choice::place).thenComparing(Choice::material);
    static Optional<Choice> bridge(List<Choice> options,Claims.Status status,boolean standard){
        if(!standard||status!=Claims.Status.READY)return Optional.empty();
        return options.stream().filter(Choice::bonusHelps).min(Comparator.comparingInt(Choice::levelsShort).thenComparing(ORDER));
    }
    // Only show how far the materials would stretch on ONE piece, including rising prior work.
    record Chain(int steps,int spent,int remaining,int lastRank){}
    static Chain chain(List<Tempering.Quote> stages,int stock){
        if(stock<0)throw new IllegalArgumentException("Invalid stock");
        int n=0,spent=0,last=0;
        for(var q:stages){
            if(q.units()<1||q.units()>stock-spent)break;
            if(n>0&&(!q.mark().enchantment().equals(stages.get(0).mark().enchantment())
                    ||q.mark().rank()!=last+1))throw new IllegalArgumentException("Different process");
            n++;spent+=q.units();last=q.mark().rank();
        }
        return new Chain(n,spent,stock-spent,last);
    }
}
