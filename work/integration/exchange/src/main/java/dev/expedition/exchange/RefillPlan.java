package dev.expedition.exchange;

import java.util.*;
import static dev.expedition.exchange.JourneyBook.Stock;

/** Only the approved, ordinary stacks enter the planner. Positions are menu slot indices. */
final class RefillPlan {
    enum Kind { DRY,WET,MEAL,POWDER,GOODS }
    record Cell(String id,Kind kind,int count,int limit){
        static final Cell EMPTY=new Cell("",null,0,0);
        static final Cell BLOCKED=new Cell("-",null,0,0);
        Cell {
            if(kind!=null && (id.isBlank() || count<1 || count>limit || limit>64))throw new IllegalArgumentException();
        }
        Cell size(int n){return n==0?EMPTY:new Cell(id,kind,n,limit);}
        boolean merges(Cell with){
            return kind!=null && kind==with.kind && limit==with.limit && id.equals(with.id);
        }
    }
    record Edit(int slot,Cell before,Cell after){}
    interface Slots {
        Cell read(int slot);
        void write(int slot,Cell cell);
    }
    enum Outcome { APPLIED, STALE, REVERTED, REVIEW }
    final Stock moved,unavailable,noSpace;
    final List<Edit> changes;
    private RefillPlan(Stock moved,Stock left,Stock unavailable,List<Edit> changes){
        this.unavailable=unavailable;
        this.noSpace=left.missing(unavailable);
        this.moved=moved;
        this.changes=List.copyOf(changes);
    }

    // Count split stacks together. With one free slot, prefer a type that can fill the
    // request over a small stack encountered first. Preserve slot order for ties.
    private static List<Integer> sources(List<Cell> slots,int split,Kind kind,int need,boolean empty){
        var picks=new ArrayList<Integer>();
        var totals=new HashMap<Cell,Integer>();
        for(int i=0;i<split;i++){
            var cell=slots.get(i);
            if(cell.kind!=kind)continue;
            picks.add(i);
            if(empty)totals.merge(cell.size(1),cell.count,Integer::sum);
        }
        if(totals.size()>1)picks.sort(Comparator.comparingInt(i->{
            var cell=slots.get(i);
            return -Math.min(need,Math.min(cell.limit,totals.get(cell.size(1))));
        }));
        return picks;
    }

    static RefillPlan build(List<Cell> slots,int split,Stock need,boolean dive){
        if(split<1 || split>27 || slots.size()<=split || slots.size()-split>36)throw new IllegalArgumentException();
        var after=new ArrayList<>(slots);
        int[] left={need.lights(),need.meals(),need.powders()};
        int[] offered=new int[3];
        // Fill existing stacks first, then empty slots. Prefer land lights over diving supplies.
        for(boolean empty:new boolean[]{false,true})for(var kind:List.of(Kind.DRY,Kind.WET,Kind.MEAL,Kind.POWDER)){
            if(dive && kind==Kind.DRY)continue;
            int group=switch(kind){
                case DRY,WET -> 0;
                case MEAL -> 1;
                case POWDER -> 2;
                case GOODS -> throw new IllegalArgumentException("Not a refill");
            };
            if(left[group]==0)continue;
            var picks=sources(after,split,kind,left[group],empty);
            if(!empty)for(int s:picks)offered[group]+=after.get(s).count;
            for(int s:picks){
                if(left[group]==0)break;
                var source=after.get(s);
                int remaining=source.count;
                for(int t=split;t<after.size() && remaining>0 && left[group]>0;t++){
                    var target=after.get(t);
                    if(!target.merges(source) && !(empty && target.equals(Cell.EMPTY)))continue;
                    int n=Math.min(left[group],Math.min(remaining,source.limit-target.count));
                    if(n<=0)continue;
                    remaining-=n;
                    left[group]-=n;
                    after.set(t,source.size(target.count+n));
                }
                after.set(s,source.size(remaining));
            }
        }
        var moves=new ArrayList<Edit>();
        for(int i=0;i<slots.size();i++)if(!slots.get(i).equals(after.get(i)))
            moves.add(new Edit(i,slots.get(i),after.get(i)));
        var rest=new Stock(left[0],left[1],left[2]);
        var available=new Stock(offered[0],offered[1],offered[2]);
        return new RefillPlan(need.missing(rest),rest,need.missing(available),moves);
    }

    Map<String,Integer> withdrawals(){
        var amounts=new HashMap<String,Integer>();
        for(var e:changes)if(e.before.count>e.after.count)
            amounts.merge(e.before.id,e.before.count-e.after.count,Integer::sum);
        return Map.copyOf(amounts);
    }

    // All withdrawals precede deposits. Roll back in reverse, never restore stock behind an
    // unverified destination. The caller consumes the one-shot request even on failure.
    Outcome apply(Slots slots){return apply(slots,changes);}
    static Outcome apply(Slots slots,List<Edit> changes){
        int attempted=0;
        try{
            for(var edit:changes)if(!edit.before.equals(slots.read(edit.slot)))return Outcome.STALE;
            for(var edit:changes){
                if(!edit.before.equals(slots.read(edit.slot)))throw new IllegalStateException("Slot changed");
                attempted++;
                slots.write(edit.slot,edit.after);
                if(!edit.after.equals(slots.read(edit.slot)))throw new IllegalStateException("Write rejected");
            }
            for(var edit:changes)if(!edit.after.equals(slots.read(edit.slot)))throw new IllegalStateException("Changed during commit");
            return Outcome.APPLIED;
        }catch(RuntimeException|LinkageError failed){
            try{
                while(attempted>0){
                    var edit=changes.get(--attempted);
                    var actual=slots.read(edit.slot);
                    if(actual.equals(edit.before))continue;
                    if(!actual.equals(edit.after))return Outcome.REVIEW;
                    slots.write(edit.slot,edit.before);
                    if(!edit.before.equals(slots.read(edit.slot)))return Outcome.REVIEW;
                }
                return Outcome.REVERTED;
            }catch(RuntimeException|LinkageError rollback){return Outcome.REVIEW;}
        }
    }
}
