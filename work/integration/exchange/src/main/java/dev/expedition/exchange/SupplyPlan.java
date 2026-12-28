package dev.expedition.exchange;

/** Integer batches only. Surplus heat can be spent by the next input, never banked as an item. */
final class SupplyPlan {
    private SupplyPlan(){}

    record Load(long pieces,long spareHeat){}
    record Capacity(long runs,long heatLeft){}
    record Press(long batches,long output,long loose,long missing,long energy){}

    static Load need(long heat,int burn){
        if(heat<=0 || burn<=0)throw new IllegalArgumentException("Invalid fuel");
        long n=1+(heat-1)/burn;
        return new Load(n,(burn-heat%burn)%burn);
    }

    static Capacity smelt(long fuel,int burn,int time){
        if(fuel<=0 || burn<=0 || time<=0)throw new IllegalArgumentException("Invalid furnace batch");
        long heat=Math.multiplyExact(fuel,burn);
        return new Capacity(heat/time,heat%time);
    }

    static Press press(long grains,int pieces,int fe){
        if(grains<1 || pieces<1 || pieces>64 || fe<0)throw new IllegalArgumentException("Invalid return");
        long runs=grains/9;
        return new Press(runs,Math.multiplyExact(runs,pieces),grains%9,(9-grains%9)%9,Math.multiplyExact(runs,fe));
    }

    static long sawEnergy(int runs,int recipeEnergy,int ticks){
        if(runs<1 || recipeEnergy<0 || ticks<1)throw new IllegalArgumentException("Invalid sawmill load");
        return LineCost.draw(runs,recipeEnergy,ticks);
    }

    // IE rolls once per secondary stack, unlike Create's independent per-unit tests.
    static String secondary(int size,int runs,float chance){
        if(size<1 || runs<1 || !Float.isFinite(chance) || chance<=0 || chance>1)
            throw new IllegalArgumentException("Invalid secondary");
        long max=(long)size*runs;
        if(chance==1)return " ×"+max;
        return " 每批 "+YieldPreview.decimal(100d*chance)+"% 出 "+size+
                "，平均 "+YieldPreview.decimal(max*(double)chance)+"，最多 "+max;
    }
}
