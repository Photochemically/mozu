package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.MarketGoods.*;

/** A timed intention is bound to the exact player session. A receipt is bound to one open menu. */
final class MarketVisits<P,M,V> {
    record Goal(BrewPlan.Medicine medicine,boolean longer,boolean plus,boolean plant,Selection selection){
        enum Selection { BREW, SHORE, POND, ORCHARD, GLASS, KITCHEN, GLASS_KITCHEN }
        boolean relevant(Shop shop,Offer o){
            if(!o.known(shop))return false;
            if(pond())return CoastPond.relevant(shop,o);
            return orchard()?OrchardPlan.relevant(o):!OrchardPlan.seed(o.result());
        }
        boolean glass(){return selection==Selection.GLASS || selection==Selection.GLASS_KITCHEN;}
        boolean kitchen(){return selection==Selection.KITCHEN || selection==Selection.GLASS_KITCHEN;}
        boolean orchard(){return glass() || kitchen() || selection==Selection.ORCHARD;}
        static Goal trees(boolean glass){return trees(glass,false);}
        static Goal trees(boolean glass,boolean kitchen){
            var layout=kitchen?(glass?Selection.GLASS_KITCHEN:Selection.KITCHEN):(glass?Selection.GLASS:Selection.ORCHARD);
            return new Goal(null,false,false,false,layout);
        }
        boolean coast(){return selection==Selection.SHORE;}
        boolean pond(){return selection==Selection.POND;}
        static Goal stocking(){return new Goal(null,false,false,false,Selection.POND);}
        Goal(BrewPlan.Medicine medicine,boolean longer,boolean plus,boolean plant){this(medicine,longer,plus,plant,Selection.BREW);}
        static Goal shore(boolean longer){return new Goal(null,longer,false,false,Selection.SHORE);}
        String key(){
            if(orchard())return "market orchard"+(glass()?" glass":"")+(kitchen()?" kitchen":"");
            return "market "+(pond()?"pond":coast()?"coast":medicine==null?"kit":medicine.key())+(longer?" long":"")
                +(plus?" plus":"")+(plant?" plant":"");
        }
        String label(){
            if(orchard())return (glass()?"玻璃罩栽培":"露天补种")+(kitchen()?"与厨房注蜜":"与鲜果");
            return (longer?"长途 · ":"")+(pond()?"活鱼放养":coast()?"沿海行粮":medicine==null?"酿造底料":medicine.label(plus)+(plant?" · 工业":" · 酿造台"));
        }
    }
    private record Ticket(Goal goal,int tick,int duration){}
    static final class Receipt {
        final Map<String,Integer> inputs=new LinkedHashMap<>(),outputs=new LinkedHashMap<>();
        int trades,paid,earned;
        int lastSlot,remaining,max;
        Offer last;
        StockQuote projection;
        void record(Offer o,StockQuote next){
            if(trades>=10000)return;
            trades++;
            if(o.earns()){
                earned+=o.count();
                inputs.merge(o.first(),o.price(),Integer::sum);
            }else{
                paid+=o.price();
                if(o.units()>0)inputs.merge(o.second(),o.units(),Integer::sum);
                outputs.merge(o.result(),o.count(),Integer::sum);
            }
            last=o;projection=next;
            lastSlot=o.slot();remaining=o.left();max=o.max();
        }
    }
    record Visit<M,V>(M menu,V vendor,Shop shop,Goal goal,Receipt receipt){}
    private final IdentityHashMap<P,Ticket> tickets=new IdentityHashMap<>();
    private final IdentityHashMap<P,Visit<M,V>> shops=new IdentityHashMap<>();
    void select(P p,Goal goal,int tick,int minutes){
        tickets.put(p,new Ticket(goal,tick,minutes*1200));
    }
    Goal current(P p,int tick){
        var t=tickets.get(p);
        if(t==null)return null;
        int elapsed=tick-t.tick;
        if(elapsed>=0 && elapsed<t.duration)return t.goal;
        tickets.remove(p);
        return null;
    }
    void start(P p,M menu,V vendor,Shop shop,Goal goal){
        shops.put(p,new Visit<>(menu,vendor,shop,goal,new Receipt()));
    }
    void trade(P p,M menu,V vendor,Shop shop,Offer o,StockQuote next){
        var v=shops.get(p);
        if(v!=null && v.menu==menu && v.vendor==vendor && v.shop==shop && v.goal.relevant(shop,o) && o.left()<o.max())
            v.receipt.record(o,shop==Shop.ROAD?null:next);
    }
    Visit<M,V> close(P p,M menu){
        var v=shops.get(p);
        if(v==null || v.menu!=menu)return null;
        shops.remove(p);
        return v;
    }
    void leave(P p){tickets.remove(p);shops.remove(p);}
    void reset(){tickets.clear();shops.clear();}
}
