package dev.expedition.exchange;

import java.util.*;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionUtils;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EquipmentSlot;
import static dev.expedition.exchange.FieldKits.Mode;
import static dev.expedition.exchange.FieldRation.Route;

/** One player's snapshot, discarded after the command. Never open a container to look for spares. */
final class DepartureBag {
    private final Map<String,Integer> bag=new HashMap<>(),raw=new HashMap<>();
    private final Map<Mode,Integer> bottles=new EnumMap<>(Mode.class);
    private boolean spareHelmet;
    boolean reliableSpare;
    int skipped;
    boolean lens,compass;
    private final Set<Mode> spares=EnumSet.noneOf(Mode.class);
    boolean surveyInBag(Mode mode){return spares.contains(mode);}
    final Set<Mode> kits;
    final Departure.Lighting light;
    final Departure.Breathing air;
    final TripGear gear;

    DepartureBag(ServerPlayer p,boolean dive){this(p,dive,true);}
    static DepartureBag personal(ServerPlayer p,Mode mode){return new DepartureBag(p,mode==Mode.DIVE);}
    TripGear.Advice advice(Mode mode,boolean longer){
        var base=Exchange.loaded.departure().target(mode,longer);
        if(!Exchange.loaded.finds())base=new Departure.Target(base.lights(),base.meals(),0);
        return gear.plan(mode,base);
    }
    Departure.Target goal(Mode mode,boolean longer){
        return advice(mode,longer).target();
    }
    JourneyBook.Stock target(Mode mode,boolean longer){
        return gear.adjust(mode,JourneyLog.target(mode,longer));
    }
    static DepartureBag supplies(ServerPlayer p){return new DepartureBag(p,false,false);}
    private DepartureBag(ServerPlayer p,boolean dive,boolean personal){
        for(var group:List.of(p.getInventory().items,p.getInventory().offhand))for(var s:group){
            if(s.isEmpty())continue;
            if(!RepairWatch.safe(s) || s.getCount()>64 || s.getCount()>s.getMaxStackSize()){skipped++;continue;}
            var id=SilentParts.key(s);
            if(s.is(Items.BRUSH) && !FieldWear.usable(s.copy()))continue;
            if(personal && s.is(Items.SPYGLASS))lens=true;
            if(personal && FieldSurvey.compass(s))compass=true;
            if(s.is(Items.POTION))potion(s);
            if(dive && Mode.DIVE.heads.contains(id)){
                var copy=s.copy();
                if(FieldWear.usable(copy) && !SuitBag.bound(copy) && copy.canEquip(EquipmentSlot.HEAD,p)){
                    spareHelmet=true;
                    try{reliableSpare|=TripWear.reliable(copy);}
                    catch(RuntimeException | LinkageError unavailable){ /* Unverified spares cannot delay resupply. */ }
                }
            }
            var ration=FieldRation.of(id);
            if(ration!=null){
                if(!Exchange.loaded.rations() || !CampMeal.matches(ration,s.copy(),p))continue;
            }
            bag.merge(id,s.getCount(),Integer::sum);
            if(!s.hasTag())raw.merge(id,s.getCount(),Integer::sum);
        }
        light=DepartureLights.count(bag,raw);
        if(!personal){kits=Set.of();air=null;gear=TripGear.NONE;return;}
        var worn=worn(p);
        kits=Exchange.loaded.field().equipped(worn);
        if(lens)for(var mode:Exchange.loaded.field().modes()){
            if(mode==Mode.DIVE && !worn.head(mode) && !reliableSpare)continue;
            if(!kits.contains(mode) && (worn.item(mode) || ready(mode.item)>0)
                && (worn.head(mode) || mode.heads.stream().anyMatch(id->ready(id)>0)))spares.add(mode);
        }
        air=dive?FieldSupplies.breathing(p,spareHelmet,worn.item(Mode.DIVE)):null;
        gear=skipped==0?TripWear.read(p,worn,kits,air,lens):TripGear.NONE;
    }
    private static FieldKits.Worn worn(ServerPlayer p){
        try{
            var head=p.getItemBySlot(EquipmentSlot.HEAD);
            return FieldWear.read(p,RepairWatch.safe(head)?head.copy():ItemStack.EMPTY);
        }
        catch(RuntimeException|LinkageError unavailable){return new FieldKits.Worn();}
    }
    private void potion(ItemStack s){
        var mode=drink(s);
        if(mode!=null)bottles.merge(mode,1,Integer::sum);
    }
    static Mode drink(ItemStack s){
        if(!s.is(Items.POTION) || !RepairWatch.safe(s))return null;
        var tag=s.getTag();
        if(tag==null || !tag.contains("Potion",8) || tag.contains("CustomPotionEffects"))return null;
        var effects=PotionUtils.getMobEffects(s);
        if(effects.size()!=1)return null;
        var effect=effects.get(0);
        var key=BuiltInRegistries.MOB_EFFECT.getKey(effect.getEffect());
        for(var r:FieldRation.values()){
            if(key!=null && isBottle(r,tag.getString("Potion"),key.toString(),effect.getDuration())
                    && (!BrewDesk.enabled() || BrewPlan.Medicine.valueOf(r.name()).matches(
                        tag.getString("Potion"),key.toString(),effect.getDuration(),effect.getAmplifier())))
                return r.mode;
        }
        return null;
    }
    static boolean isBottle(FieldRation r,String id,String effect,int ticks){
        return effect.equals(r.effect) && ticks>=20*r.seconds
            && (id.equals(r.effect) || id.equals("minecraft:long_"+r.effect.substring(10)));
    }
    ProvisionOrder.Pack pack(Mode mode){
        var r=FieldRation.valueOf(mode.name());
        return new ProvisionOrder.Pack(light.packed(mode==Mode.DIVE),food(r)+bottles(r),
            powders(FieldFind.valueOf(mode.name())),raw);
    }
    int ready(String id){return bag.getOrDefault(id,0);}
    int raw(String id){return raw.getOrDefault(id,0);}
    int food(FieldRation r){return ready(r.item);}
    int bottles(FieldRation r){return bottles.getOrDefault(r.mode,0);}
    int powders(FieldFind f){return Exchange.loaded.finds()?ready(f.item):0;}
    FieldRation.Stock ingredients(ServerPlayer p,FieldRation r){
        boolean ok=RationRecipes.food(p,r);
        return new FieldRation.Stock(food(r),raw(r.food),raw(r.hand),raw(r.basin),
            ok && RationRecipes.valid(p,r,Route.HAND),ok && RationRecipes.valid(p,r,Route.MIX));
    }
    Departure.Grinding powder(ServerPlayer p,FieldFind f,int reserved){
        var sources=f.sources.stream().filter(s->raw(s.id())>0)
            .map(s->FindShelf.supply(p,f,s,raw(s.id()))).toList();
        return Departure.grind(sources,reserved);
    }
}
