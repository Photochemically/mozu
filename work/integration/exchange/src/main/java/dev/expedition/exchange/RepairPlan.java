package dev.expedition.exchange;

import java.util.Comparator;

/** Single-stack offers in the original 3.6.7 recipes, before any third-party changes. */
record RepairPlan(Quote anvil,Quote quick) {
    record Quote(int units,int restored,int excess) {}
    private static Quote quote(int damage,int units,float value) {
        if(!Float.isFinite(value) || value>=Integer.MAX_VALUE)return null;
        int rolled=Math.round(value);
        return rolled<=0?null:new Quote(units,Math.min(damage,rolled),Math.max(0,rolled-damage));
    }

    // RepairHandler tests the running float BEFORE rounding unit*count. Offer exactly
    // the smallest matching split, even when a whole stack would consume one extra.
    static RepairPlan estimate(int damage,int count,int anvilBase,int quickBase,
                               float efficiency,float anvilFactor,float looseFactor) {
        Quote anvil=null, quick=null;
        if(damage<=0 || count<1 || count>64 || !Float.isFinite(efficiency) || efficiency<=0)
            return new RepairPlan(null,null);
        float each=anvilBase*efficiency*anvilFactor;
        if(anvilBase>0 && each>0 && Float.isFinite(each)) {
            float total=0;
            for(int n=1;n<=Math.min(count,39) && total<damage;n++) {
                total+=each;
                Quote q=quote(damage,n,each*n);
                if(q!=null && (anvil==null || q.restored>anvil.restored))anvil=q;
                if(q!=null && q.restored==damage)break;
            }
        }
        if(quickBase>0 && looseFactor>=1e-10 && Float.isFinite(looseFactor)) {
            float sum=0;
            for(int n=1;n<=Math.min(count,8);n++) {
                sum+=quickBase;
                // getRepairValueFromMaterials applies efficiency, repairWithLooseMaterials applies it again.
                Quote q=quote(damage,n,sum*efficiency*looseFactor*efficiency);
                if(q!=null && (quick==null || q.restored>quick.restored))quick=q;
                if(q!=null && q.restored==damage)break;
            }
        }
        return new RepairPlan(anvil,quick);
    }

    static String compare(Quote offered,Quote ordinary) {
        if(offered==null || ordinary==null || ordinary.units()>offered.units())return "";
        int diff=offered.restored()-ordinary.restored();
        if(diff==0)return "（普通料同效）";
        return diff>0?"（比普通料多修 "+diff+"）":"（普通料多修 "+(-diff)+"）";
    }

    Quote best(int levels) {
        if(anvil==null || anvil.units>levels)return quick;
        if(quick==null || anvil.restored>quick.restored ||
                anvil.restored==quick.restored && anvil.units<quick.units)return anvil;
        return quick;
    }

    record Rank(Quote ready,int tier,Weaves.Quality quality) {}
    static final Comparator<Rank> PREFERENCE=Comparator
        .comparingInt((Rank x)->x.ready==null?0:-x.ready.restored)
        .thenComparing(Rank::quality).thenComparingInt(Rank::tier)
        .thenComparingInt(x->x.ready==null?0:x.ready.units)
        .thenComparingInt(x->x.ready==null?0:x.ready.excess);
}
