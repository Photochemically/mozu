package dev.expedition.exchange;

import java.util.*;
import java.util.function.IntUnaryOperator;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.EquipmentSlot;
import static dev.expedition.exchange.RepairRoster.*;

/** Values for the player's own comparison only. Never store stacks, inventories or player objects. */
final class GearOutcome {
    private GearOutcome(){}
    static final int WINDOW=FitReceipt.WINDOW;
    static boolean read(com.google.gson.JsonElement data){
        var obj=data.getAsJsonObject();
        Catalog.fields(obj,"schema","minutes","slots");
        Catalog.integer(obj,"schema",1);
        Catalog.require(Catalog.integer(obj,"minutes",10)*1200==WINDOW && Catalog.integer(obj,"slots",6)==6,
            "Unexpected receipt limits");
        return true;
    }

    // A native stack with missing material is deferred. An industrial part-batch
    // must be quoted again (visit limits and prior work make a linear fraction wrong).
    record Tariff(Maintenance.Rule rule,int prior){}
    record Budget(Map<Supply,Integer> units,Fees fees,boolean known){
        Budget {units=Collections.unmodifiableMap(new LinkedHashMap<>(units));}
        static Budget quote(Plan plan,Map<String,Tariff> tariffs,IntUnaryOperator convert){
            var used=new LinkedHashMap<Supply,Integer>();
            Fees fees=Fees.ZERO;
            boolean known=true;
            for(var row:plan.rows())for(var draw:row.draws()){
                var step=draw.step();
                int n=draw.waitForFullStack()?0:draw.allocated();
                used.merge(step.material(),n,Integer::sum);
                if(n==0)continue;
                var bill=step.bill();
                if(n<step.units()){
                    var tariff=tariffs.get(row.job().place());
                    if(step.method()!=Method.INDUSTRY || tariff==null ||
                            !tariff.rule.material().equals(step.material().id())){known=false;continue;}
                    int restored=(int)Math.min(step.restored(),(long)n*step.perUnit());
                    bill=WorkshopCare.restore(tariff.rule,row.job().max(),restored,tariff.prior);
                    if(bill==null || bill.units()!=n){known=false;continue;}
                }
                fees=fees.plus(bill,convert);
            }
            return new Budget(used,fees,known);
        }
    }
    // Only a projected balance, even if the net change matches it exactly.
    record Balance(int initial,int expected,int now){
        int spent(){return initial-now;}
        boolean matches(){return expected==spent();}
        String change(){return spent()<0?"净增 "+(-spent()):"净减 "+spent();}
    }
    record Experience(boolean points,boolean creative,int value){
        static Experience capture(boolean points,boolean creative,int level,float progress,IntUnaryOperator total){
            if(creative)return new Experience(points,true,0);
            if(level<0 || !Float.isFinite(progress) || progress<0 || progress>=1)
                return new Experience(points,false,-1);
            if(!points)return new Experience(false,false,level);
            // Reconstruct the player's bar from this level's span, not
            // Placebo's affordability estimate. Round the fractional part alone:
            // e.g. a backed-out 6.9999995 points is still seven points.
            // Bound calls into Placebo and avoid float rounding at very high levels.
            if(level>1500)return new Experience(true,false,-1);
            try{
                int floor=total.applyAsInt(level),next=total.applyAsInt(level+1);
                if(floor>=0 && next>floor && next<=1<<24)
                    return new Experience(true,false,floor+Math.round(progress*(next-floor)));
            }catch(RuntimeException | LinkageError ignored){}
            return new Experience(true,false,-1);
        }
        boolean comparable(Experience other){
            return points==other.points && creative==other.creative && !creative && value>=0 && other.value>=0;
        }
    }

    // Exact comparisons of selected bounded fields. No numbering of unmarked gear.
    record Piece(String item,int max,int left,int prior,UUID id,Tag parts,Tag enchant,Tag affix,Tag name){
        static final Piece EMPTY=new Piece("",0,0,0,null,null,null,null,null);
        static Piece read(String item,int max,int left,int prior,CompoundTag tag){
            if(max<0 || left<0 || left>max || prior<0 || tag!=null && tag.sizeInBytes()>GearCheck.MAX_BYTES)
                throw new IllegalArgumentException("Malformed equipment");
            if(tag==null)return new Piece(item,max,left,prior,null,null,null,null,null);
            var layout=tag.getCompound("SGear_Data").getCompound("Construction").get("Parts");
            return new Piece(item,max,left,prior,FitReceipt.identity(tag),copy(layout),
                copy(tag.get("Enchantments")),copy(tag.get("affix_data")),copy(tag.getCompound("display").get("Name")));
        }
        private static Tag copy(Tag tag){return tag==null?null:tag.copy();}
        boolean vacant(){return item.isEmpty();}
        boolean matches(Piece actual){
            return item.equals(actual.item) && (id==null || id.equals(actual.id));
        }
        String changed(Piece actual){
            var list=new StringJoiner("、");
            if(max!=actual.max)list.add("最大耐久");
            if(!Objects.equals(parts,actual.parts))list.add("部件或品质");
            if(!Objects.equals(enchant,actual.enchant))list.add("附魔");
            if(!Objects.equals(affix,actual.affix))list.add("神化数据");
            if(!Objects.equals(name,actual.name))list.add("名称");
            return list.toString();
        }
        boolean sameBase(Piece actual){return matches(actual) && changed(actual).isEmpty();}
    }
    // Search only the player's own 36 slots and offhand on an explicit check.
    // A data-only match is a candidate, never evidence of where an item went.
    static int locate(Piece desired,int excluded,java.util.function.IntFunction<Piece> at){
        if(desired.vacant() || desired.max==0)return -1;
        int match=-1;
        for(int index=0;index<=LoadoutFrame.OFFHAND;index++)if(index!=excluded){
            var found=at.apply(index);
            if(found==null || !desired.sameBase(found))continue;
            if(desired.id==null && (desired.left!=found.left || desired.prior!=found.prior))continue;
            if(match!=-1)return -2;
            match=index;
        }
        return match;
    }
    enum State { DIFFERENT, CHANGED, SHORT, EXACT, ABOVE }
    record Goal(Piece start,int expected){
        Goal {
            if(expected<start.left || expected>start.max)throw new IllegalArgumentException("Invalid forecast");
        }
        State check(Piece actual){
            if(!start.matches(actual))return State.DIFFERENT;
            if(!start.changed(actual).isEmpty())return State.CHANGED;
            return actual.left<expected?State.SHORT:actual.left==expected?State.EXACT:State.ABOVE;
        }
        boolean advances(){return expected>start.left;}
    }
    // A menu callback is evidence of a take, not a completed debit or a worn item.
    // Chain repeat visits only when exactly one planned input matches the left slot.
    record Batch(Supply supply,int until){}
    static List<Batch> batches(Row row){
        var batches=new ArrayList<Batch>();
        int left=row.job().left();
        for(var draw:row.draws()){
            if(draw.waitForFullStack() || draw.allocated()==0 || draw.step().bill()==null)break;
            var step=draw.step();
            left+=draw.allocated()==step.units()?step.restored():
                (int)Math.min(step.restored(),(long)draw.allocated()*step.perUnit());
            batches.add(new Batch(step.material(),left));
        }
        return List.copyOf(batches);
    }
    // A shift-click empties the original result stack before Forge fires the
    // anvil event. Only finish that event on a matching successful return.
    static final class QuickTake{
        private final Piece preview;
        private Piece before;
        private Supply material;
        private int cost;
        private boolean closed;
        QuickTake(Piece preview){this.preview=preview;}
        boolean stage(Piece input,Supply ingredient,int levels){
            if(closed || before!=null || input==null)return false;
            before=input;
            material=ingredient;
            cost=levels;
            return true;
        }
        void finish(Takes takes,Piece result,IntUnaryOperator convert){
            if(closed)return;
            closed=true;
            if(before==null)return; // no event, e.g. a full backpack
            if(!preview.equals(result)){takes.uncertain();return;}
            takes.accept(before,material,result,cost,convert);
        }
    }
    static final class Takes {
        private final Map<EquipmentSlot,Piece> last=new EnumMap<>(EquipmentSlot.class);
        private final Map<EquipmentSlot,List<Batch>> routes=new EnumMap<>(EquipmentSlot.class);
        private int visits,unknown;
        private long levels,points;
        Takes(Map<EquipmentSlot,Goal> goals,Plan plan){
            goals.forEach((where,g)->{
                var row=GearDecision.row(plan,RepairWatch.place(where));
                if(g.advances() && row!=null){
                    last.put(where,g.start);
                    routes.put(where,batches(row));
                }
            });
        }
        int visits(){return visits;}
        int unknown(){return unknown;}
        long levels(){return levels;}
        long points(){return points;}
        void uncertain(){if(unknown<Integer.MAX_VALUE)unknown++;}
        void accept(Piece before,Supply ingredient,Piece after,int level,IntUnaryOperator convert){
            if(visits>=4096 || level<=0 || level>39 || !before.sameBase(after) || after.left<=before.left){
                uncertain();return;
            }
            EquipmentSlot hit=null;
            for(var pair:last.entrySet()){
                var previous=pair.getValue();
                if(!previous.sameBase(before) || previous.left!=before.left || previous.prior!=before.prior)continue;
                var next=routes.get(pair.getKey()).stream().filter(b->b.until>before.left).findFirst().orElse(null);
                if(next==null || !next.supply.equals(ingredient) || after.left>next.until)continue;
                if(hit!=null){uncertain();return;}
                hit=pair.getKey();
            }
            if(hit==null){uncertain();return;}
            last.put(hit,after);
            visits++;
            levels+=level;
            try{
                int amount=convert.applyAsInt(level);
                points=amount<=0 || points<0?-1:points+amount;
            }catch(RuntimeException | LinkageError unavailable){points=-1;}
        }
    }
    static final class Window<T>{
        private record Entry<T>(long time,T note){}
        private final Map<UUID,Entry<T>> entries=new HashMap<>();
        void put(UUID id,long time,T note){entries.put(id,new Entry<>(time,Objects.requireNonNull(note)));}
        T get(UUID id,long tick){
            var entry=entries.get(id);
            if(entry!=null && tick>=entry.time && tick-entry.time<WINDOW)return entry.note;
            forget(id);
            return null;
        }
        void forget(UUID id){entries.remove(id);}
        void clear(){entries.clear();}
    }
}
