package dev.expedition.exchange;

import java.util.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.entity.player.AnvilRepairEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import static dev.expedition.exchange.SpendResult.*;
import static dev.expedition.exchange.GearOutcome.Piece;

/** Opt-in, one short-lived note per player. No polling, announcements, inventory or world references. */
public final class SpendFollow {
    private SpendFollow(){}
    private static final GearOutcome.Window<Mark> book=new GearOutcome.Window<>();
    static void reset(){book.clear();}
    static void forget(ServerPlayer p){book.forget(p.getUUID());}
    static Mark get(ServerPlayer p){return book.get(p.getUUID(),p.server.overworld().getGameTime());}
    static boolean active(ServerPlayer p){return get(p)!=null;}
    static boolean had(ServerPlayer p,String item){
        var mark=get(p);
        return mark!=null&&mark.start.units(item)>0;
    }
    private static void leave(PlayerEvent e){if(e.getEntity() instanceof ServerPlayer p)forget(p);}
    @SubscribeEvent public static void logout(PlayerEvent.PlayerLoggedOutEvent e){leave(e);}
    @SubscribeEvent public static void travel(PlayerEvent.PlayerChangedDimensionEvent e){leave(e);}
    @SubscribeEvent public static void clone(PlayerEvent.Clone e){leave(e);}

    static final class Mark {
        final List<Recipe> recipes;
        final List<Worn> worn;
        final int skipped;
        final Set<String> feeds;
        final Pocket start;
        final Map<MidPlan.Way,Set<String>> pending;
        final Set<String> seen=new HashSet<>();
        final Map<String,Integer> crafted=new HashMap<>();
        final Map<EquipmentSlot,Piece> taken=new EnumMap<>(EquipmentSlot.class);
        final boolean creative;
        Mark(ServerPlayer p,SpendProbe v){
            creative=p.getAbilities().instabuild;
            recipes=v.recipes();
            var ids=new TreeSet<String>();
            for(var recipe:recipes)ids.addAll(recipe.target().inputs().keySet());
            var watch=new ArrayList<Worn>();
            int lost=0;
            if(v.repairs!=null)for(var slot:RepairWatch.SLOTS){
                var row=v.repairs.rows().stream().filter(r->r.job().place().equals(RepairWatch.place(slot))).findFirst();
                if(row.isEmpty())continue;
                var cost=new TreeSet<String>();
                for(var draw:row.get().draws())cost.add(draw.step().material().id());
                ids.addAll(cost);
                var piece=GearReceipt.read(p.getItemBySlot(slot));
                if(piece.max()>0&&piece.left()<piece.max())watch.add(new Worn(slot,piece,cost));
                else lost++;
            }
            var items=pieces(p,watch);
            worn=watch.stream().filter(w->w.unique(items)!=null).toList();
            skipped=lost+watch.size()-worn.size();
            pending=progress(v.pending);
            feeds=Set.copyOf(ids);
            start=read(p,feeds,recipes);
        }
    }
    static Mark mark(ServerPlayer p,SpendProbe v){
        var snapshot=new Mark(p,v);
        book.put(p.getUUID(),p.server.overworld().getGameTime(),snapshot);
        return snapshot;
    }
    private static boolean standard(ItemStack s){
        return RepairWatch.safe(s)&&WorkshopPrices.plain(s)&&s.getCount()<=Math.min(64,s.getMaxStackSize());
    }
    private static Pocket read(ServerPlayer p,Set<String> feeds,List<Recipe> recipes){
        var ordinary=new HashMap<String,Integer>();
        var all=new HashMap<String,Integer>();
        var ids=new HashSet<>(feeds);
        for(var r:recipes)ids.add(r.target().item());
        if(ids.contains(BUCKET))ids.add(WATER);
        var bag=p.getInventory();
        for(int i=0;i<bag.getContainerSize();i++){
            var s=bag.getItem(i);
            if(s.isEmpty())continue;
            String id=SilentParts.key(s);
            if(!ids.contains(id))continue;
            if(!RepairWatch.safe(s)||s.getCount()>Math.min(64,s.getMaxStackSize()))
                throw new IllegalArgumentException("Unreliable stack");
            all.merge(id,s.getCount(),Integer::sum);
            if(standard(s))ordinary.merge(id,s.getCount(),Integer::sum);
        }
        return new Pocket(ordinary,all);
    }
    private static List<Piece> pieces(ServerPlayer p,List<Worn> watch){
        if(watch.isEmpty())return List.of();
        var ids=new HashSet<String>();
        for(var row:watch)ids.add(row.before().item());
        var bag=p.getInventory();
        var found=new ArrayList<Piece>();
        for(int i=0;i<bag.getContainerSize();i++){
            var stack=bag.getItem(i);
            if(stack.isEmpty()||!ids.contains(SilentParts.key(stack)))continue;
            if(stack.getCount()!=1)throw new IllegalArgumentException("Unexpected equipment stack");
            found.add(GearReceipt.read(stack));
        }
        return found;
    }

    @SubscribeEvent public static void crafted(PlayerEvent.ItemCraftedEvent e){
        if(!(e.getEntity() instanceof ServerPlayer p))return;
        var mark=get(p);
        if(mark==null||mark.creative||p.getAbilities().instabuild)return;
        try{
            var out=e.getCrafting();
            if(out.isEmpty())return;
            String id=SilentParts.key(out);
            for(var r:mark.recipes)if(r.target().accepts(WorkReceipt.Signal.CRAFT,id)&&standard(out)){
                mark.crafted.merge(id,out.getCount(),(a,b)->Math.min(10000,a+b));
                break;
            }
        }catch(RuntimeException|LinkageError invalid){mark.crafted.clear();}
    }
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void repaired(AnvilRepairEvent e){
        if(!(e.getEntity() instanceof ServerPlayer p))return;
        var mark=get(p);
        if(mark==null||mark.creative||p.getAbilities().instabuild||mark.worn.isEmpty()
                ||!(p.containerMenu instanceof AnvilMenu)||e.getRight().isEmpty()||e.getOutput().isEmpty())return;
        try{
            var before=GearReceipt.read(e.getLeft());
            var after=GearReceipt.read(e.getOutput());
            for(var w:mark.worn)if(w.accepts(before,after))mark.taken.put(w.slot(),after);
        }catch(RuntimeException|LinkageError invalid){mark.taken.clear();}
    }
    record Review(List<Gain> gains,RepairCheck repairs,List<String> registered,List<Balance> balances){
        int entries(){return gains.size()+repairs.improved().size();}
    }
    static Review check(ServerPlayer p,Mark mark,SpendProbe v){
        var end=read(p,mark.feeds,mark.recipes);
        var gains=new ArrayList<Gain>();
        var used=new TreeSet<String>();
        boolean survival=!mark.creative&&!p.getAbilities().instabuild;
        var repairs=compare(mark.worn,pieces(p,mark.worn),survival?mark.taken:Map.of());
        for(var m:repairs.improved())used.addAll(m.worn().feeds());
        for(var r:mark.recipes){
            var gain=gain(r,mark.start,end,survival?mark.crafted.getOrDefault(r.target().item(),0):0);
            if(gain==null)continue;
            gains.add(gain);
            used.addAll(r.target().inputs().keySet());
        }
        var review=new Review(List.copyOf(gains),repairs,recorded(mark.pending,v.pending),
            balances(mark.start,end,v.ledger,mark.feeds,used));
        for(var g:gains)mark.seen.add(g.item());
        return review;
    }
}
