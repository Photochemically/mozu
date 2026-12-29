package dev.expedition.exchange;

import java.util.List;
import java.util.function.BiPredicate;
import java.util.function.BiFunction;
import java.util.function.IntUnaryOperator;
import java.util.function.ToIntFunction;

/** IE tries each whole output in slot order, taking the first empty or mergeable slot.
 * Independent canOutputItem calls cannot see another output's claim on the same space. */
final class ArcSpace {
    private ArcSpace(){}
    static <T> boolean possible(List<T> outputs,T empty,ToIntFunction<T> size,ToIntFunction<T> max,BiPredicate<T,T> stackable){
        return outputs.stream().anyMatch(t->size.applyAsInt(t)>0) &&
            fits(java.util.Collections.nCopies(6,empty),outputs,size,max,i->64,stackable);
    }
    static <T> boolean fits(List<T> slots,List<T> outputs,ToIntFunction<T> size,ToIntFunction<T> max,
                            IntUnaryOperator limit,BiPredicate<T,T> stackable){
        return place(slots,outputs,size,max,limit,stackable,null)!=null;
    }
    static <T> List<T> place(List<T> slots,List<T> outputs,ToIntFunction<T> size,ToIntFunction<T> max,
                            IntUnaryOperator limit,BiPredicate<T,T> stackable,BiFunction<T,Integer,T> counted){
        int[] counts=new int[slots.size()];
        var shadow=new java.util.ArrayList<>(slots);
        for(int i=0;i<slots.size();i++)counts[i]=size.applyAsInt(slots.get(i));
        for(var next:outputs){
            int n=size.applyAsInt(next);
            if(n==0)continue;
            boolean placed=false;
            for(int i=0;i<counts.length;i++){
                if(counts[i]!=0 && (!stackable.test(shadow.get(i),next) || (long)counts[i]+n>limit.applyAsInt(i)))continue;
                // IE would choose this slot, even if it exceeds the item's own stack limit.
                if(n<0 || (long)counts[i]+n>Math.min(limit.applyAsInt(i),max.applyAsInt(next)))return null;
                shadow.set(i,next);
                counts[i]+=n;
                placed=true;
                break;
            }
            if(!placed)return null;
        }
        if(counted!=null)for(int i=0;i<counts.length;i++)shadow.set(i,counted.apply(shadow.get(i),counts[i]));
        return shadow;
    }
}
