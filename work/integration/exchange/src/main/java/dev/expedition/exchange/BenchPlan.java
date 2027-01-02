package dev.expedition.exchange;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.function.BiPredicate;
import java.util.function.ToIntFunction;

/** One stock pool for the whole job, even when tags overlap or a subassembly is missing. */
final class BenchPlan {
    private BenchPlan(){}
    record Bill<T>(List<T> inputs,List<Integer> missing,List<Integer> used){
        boolean ready(){return missing.isEmpty();}
        List<T> deficits(){return missing.stream().map(inputs::get).toList();}
    }
    static <T,S> Bill<T> price(List<T> inputs,List<S> bag,ToIntFunction<S> count,BiPredicate<T,S> accepts){
        if(inputs.size()>18)throw new IllegalArgumentException("Outside two workbench grids");
        return project(inputs,bag,count,accepts);
    }
    // Two linked shelves (17 cells) and the eye (7 cells) may use the same ingredients.
    static <T,S> Bill<T> project(List<T> inputs,List<S> bag,ToIntFunction<S> count,BiPredicate<T,S> accepts){
        return project(inputs,bag,count,accepts,36);
    }
    // A parcel forecast may include up to nine extra ingredient kinds per inspected slot.
    static <T,S> Bill<T> preview(List<T> inputs,List<S> bag,ToIntFunction<S> count,BiPredicate<T,S> accepts){
        return project(inputs,bag,count,accepts,TaskStock.MAX_TYPES);
    }
    // At most 36 distinct main-inventory slots in addition to the parcel projection.
    static <T,S> Bill<T> combined(List<T> inputs,List<S> bag,ToIntFunction<S> count,BiPredicate<T,S> accepts){
        return project(inputs,bag,count,accepts,TaskStock.MAX_TYPES+36);
    }
    private static <T,S> Bill<T> project(List<T> inputs,List<S> bag,ToIntFunction<S> count,BiPredicate<T,S> accepts,int limit){
        if(inputs.size()>24 || bag.size()>limit)throw new IllegalArgumentException("Outside project or main inventory");
        int[][] owners=new int[bag.size()][];
        for(int i=0;i<bag.size();i++){
            int n=count.applyAsInt(bag.get(i));
            owners[i]=new int[Math.min(inputs.size(),Math.max(0,n))];
            Arrays.fill(owners[i],-1);
        }
        int[][] candidates=new int[inputs.size()][];
        var order=new ArrayList<Integer>();
        for(int i=0;i<inputs.size();i++){
            int[] matches=new int[bag.size()];
            int n=0;
            for(int j=0;j<bag.size();j++)if(owners[j].length>0 && accepts.test(inputs.get(i),bag.get(j)))matches[n++]=j;
            candidates[i]=Arrays.copyOf(matches,n);
            order.add(i);
        }
        order.sort(Comparator.comparingInt(i->candidates[i].length));
        var missing=new ArrayList<Integer>();
        for(int i:order)if(!assign(i,candidates,owners,new boolean[bag.size()]))missing.add(i);
        missing.sort(Integer::compare);
        var used=new ArrayList<Integer>(bag.size());
        for(var slot:owners){
            int units=0;
            for(int cell:slot)if(cell>=0)units++;
            used.add(units);
        }
        return new Bill<>(List.copyOf(inputs),List.copyOf(missing),List.copyOf(used));
    }
    private static boolean assign(int cell,int[][] candidates,int[][] owners,boolean[] seen){
        for(int slot:candidates[cell]){
            if(seen[slot])continue;
            seen[slot]=true;
            int[] units=owners[slot];
            for(int i=0;i<units.length;i++)if(units[i]<0){
                units[i]=cell;
                return true;
            }
            // Try moving an earlier ingredient to a different stack before declaring a shortage.
            for(int i=0;i<units.length;i++)if(assign(units[i],candidates,owners,seen)){
                units[i]=cell;
                return true;
            }
        }
        return false;
    }
    record Chain<T>(boolean start,boolean upgrade,Bill<T> bill){}
    // Resolve all four possibilities against the same untouched inventory. Avoid the industrial
    // variant on a tie so that the player has the option of saving advanced components.
    static <T,S> Chain<T> chain(List<T> first,List<T> firstParts,List<T> second,List<T> secondParts,
                                   List<S> bag,ToIntFunction<S> count,BiPredicate<T,S> accepts){
        return choose(first,firstParts,second,secondParts,true,bag,count,accepts);
    }
    static <T,S> Chain<T> together(List<T> first,List<T> firstParts,List<T> second,List<T> secondParts,
                                        List<S> bag,ToIntFunction<S> count,BiPredicate<T,S> accepts){
        return choose(first,firstParts,second,secondParts,false,bag,count,accepts);
    }
    private static <T,S> Chain<T> choose(List<T> first,List<T> firstParts,List<T> second,List<T> secondParts,
                                         boolean upgradeChain,List<S> bag,ToIntFunction<S> count,BiPredicate<T,S> accepts){
        for(var row:List.of(first,firstParts,second,secondParts))
            if(row.size()!=9)throw new IllegalArgumentException("Invalid workbench grid");
        Chain<T> best=null;
        for(boolean upgrade:new boolean[]{false,true})for(boolean start:new boolean[]{false,true}){
            var a=start?firstParts:first;
            var b=upgrade?secondParts:second;
            List<T> inputs;
            if(upgradeChain)inputs=expand(b,4,a);
            else{
                // On an equal number of matching slots reserve the dedicated shelf first.
                inputs=new ArrayList<>(b);
                inputs.addAll(a);
            }
            var bill=price(inputs,bag,count,accepts);
            if(best==null || best.bill.missing.size()>bill.missing.size())best=new Chain<>(start,upgrade,bill);
        }
        return best;
    }

    static <T> List<T> expand(List<T> next,int at,List<T> prior){
        if(next.size()!=9 || prior.size()!=9 || at<0 || at>=9)throw new IllegalArgumentException("Invalid workbench chain");
        var result=new ArrayList<>(next);
        result.remove(at);
        result.addAll(prior);
        return List.copyOf(result);
    }
}
