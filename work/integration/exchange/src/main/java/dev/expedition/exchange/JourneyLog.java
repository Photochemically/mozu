package dev.expedition.exchange;

import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.entity.living.LivingEntityUseItemEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import static dev.expedition.exchange.JourneyBook.*;
import static dev.expedition.exchange.FieldKits.Mode;

public final class JourneyLog {
    private JourneyLog(){}
    static boolean enabled(){return Exchange.loaded.departure().enabled() && Exchange.loaded.refillSeconds()>0;}
    static boolean eligible(ServerPlayer p){
        return enabled() && !(p instanceof FakePlayer) && !p.isSpectator() && p.isAlive() && !p.isRemoved()
            && p.server.getPlayerList().getPlayer(p.getUUID())==p;
    }
    static Stock target(Mode mode,boolean extended){
        var goal=Exchange.loaded.departure().target(mode,extended);
        return new Stock(goal.lights(),goal.meals(),Exchange.loaded.finds()?goal.powders():0);
    }
    static Stock stock(DepartureBag bag,Mode mode){
        var ration=FieldRation.valueOf(mode.name());
        return new Stock(bag.light.packed(mode==Mode.DIVE),bag.food(ration)+bag.bottles(ration),
            bag.powders(FieldFind.valueOf(mode.name())));
    }
    static Snapshot snapshot(ServerPlayer p,Mode mode){
        return snapshot(p,mode,new DepartureBag(p,mode==Mode.DIVE));
    }
    static Snapshot snapshot(ServerPlayer p,Mode mode,DepartureBag bag){
        long air=-1,capacity=0;
        if(bag.air!=null && bag.air.supported() && bag.air.worn().uncertain()==0){
            air=bag.air.worn().stored();
            capacity=bag.air.worn().capacity();
        }
        int skipped=0;
        var contents=new HashMap<String,Integer>();
        var inv=p.getInventory();
        for(var group:List.of(inv.items,inv.offhand,inv.armor))for(var stack:group){
            if(stack.isEmpty())continue;
            String id=SilentParts.key(stack);
            if(id.length()>192 || stack.getCount()>64 || !RepairWatch.safe(stack) || stack.getCount()>stack.getMaxStackSize()){
                skipped++;
                continue;
            }
            contents.merge(id,stack.getCount(),Integer::sum);
        }
        long used=0;
        for(var lights:List.of(DepartureLights.WET,DepartureLights.DRY))for(var name:lights){
            var id=ResourceLocation.parse("minecraft:"+name);
            var item=BuiltInRegistries.ITEM.getOptional(id);
            if(item.isPresent())used+=p.getStats().getValue(Stats.ITEM_USED,item.get());
        }
        return new Snapshot(stock(bag,mode),air,capacity,used,p.getStats().getValue(Stats.CUSTOM,Stats.DEATHS),skipped,contents,JourneyBalance.Ability.of(mode,bag));
    }
    static void attach(ServerPlayer p,CompoundTag ledger){
        p.getPersistentData().put(Player.PERSISTED_NBT_TAG,ledger);
    }
    static void powder(ServerPlayer p,FieldFind find){
        recordUse(p,find.mode,Use.POWDER);
    }
    // Forge passes the pre-use copy and the result of finishUsingItem. Rejected uses, interruptions
    // and creative uses must not be inferred from differences in the backpack.
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void finished(LivingEntityUseItemEvent.Finish e){
        if(!enabled() || !(e.getEntity() instanceof ServerPlayer p) || p.getAbilities().instabuild)return;
        var ledger=Exchange.ledger(p);
        if(ledger==null || !ledger.contains(LIVE))return;
        try{consumed(p,e.getItem(),e.getResultStack());}
        catch(RuntimeException | LinkageError unsupported){
            // A third-party food hook must not interrupt finishUsingItem.
        }
    }
    private static void consumed(ServerPlayer p,ItemStack before,ItemStack after){
        if(before.isEmpty() || !RepairWatch.safe(before))return;
        if(Exchange.loaded.care().enabled() && (before.is(net.minecraft.world.item.Items.HONEY_BOTTLE)
                || before.is(net.minecraft.world.item.Items.MILK_BUCKET))){
            if(!eligible(p) || after.isEmpty() || !RepairWatch.safe(after) || before.getCount()>before.getMaxStackSize())return;
            var kind=CarePlan.spent(SilentParts.key(before),before.getCount(),SilentParts.key(after),after.getCount(),
                ItemStack.isSameItemSameTags(before,after));
            if(kind==null)return;
            var root=Exchange.ledger(p);
            var trip=get(root,p.getUUID(),false);
            if(trip!=null)root.put(LIVE,trip.drink(kind).write());
            return;
        }
        var r=FieldRation.of(SilentParts.key(before));
        if(r!=null){
            if(!Exchange.loaded.rations() || !CampMeal.matches(r,before.copy(),p))return;
            int left=after.isEmpty()?0:after.is(before.getItem())?after.getCount():-1;
            if(before.getCount()==left+1 && left>=0)recordUse(p,r.mode,Use.MEAL);
        }else if(before.getCount()==1 && (after.isEmpty() || after.is(net.minecraft.world.item.Items.GLASS_BOTTLE))){
            var mode=DepartureBag.drink(before);
            if(mode!=null)recordUse(p,mode,Use.POTION);
        }
    }
    private static void checkEmpty(ServerPlayer p,UUID key,Use use,int count){
        try{
            if(!eligible(p) || p.getAbilities().instabuild || !JourneyDesk.clearHands(p))return;
            var root=Exchange.ledger(p);
            var live=get(root,p.getUUID(),false);
            if(live==null || !live.key().equals(key) || live.notified(use))return;
            var bag=DepartureBag.supplies(p);
            if(!JourneyBalance.depleted(key,use,count,live,stock(bag,live.mode()),bag.skipped==0))return;
            if(use==Use.POWDER && PackingDesk.enabled()){
                var notes=TravelRecord.find(root,live,false);
                if(notes==null || !TravelDesk.accepts(live.mode(),notes.focus()))return;
                var plan=PackingPlan.inspect(p,live.mode(),live.extended(),notes.focus());
                if(!plan.powder() || plan.uncertain())return;
            }
            root.put(LIVE,live.notifiedOnce(use).write());
            p.sendSystemMessage(Component.literal((use==Use.POWDER?"这趟的显迹粉":"这趟的行粮与对应药水")
                +"已用完。").append(Exchange.action("查看余量","trip status")));
        }catch(RuntimeException|LinkageError unavailable){
            // A missing optional reader cannot interrupt a successful use or mark the reminder as delivered.
        }
    }
    private static void recordUse(ServerPlayer p,Mode mode,Use use){
        if(!eligible(p) || p.getAbilities().instabuild)return;
        var ledger=Exchange.ledger(p);
        if(ledger==null || !ledger.contains(LIVE))return;
        try{
            var live=get(ledger,p.getUUID(),false);
            if(live.mode()!=mode)return;
            var next=live.use(use);
            ledger.put(LIVE,next.write());
            // Finish fires before the used stack is replaced. Re-read once on the server queue, after the hand settles.
            if(!next.notified(use)){
                int count=next.spent(use);
                UUID key=next.key();
                var level=p.level();
                p.server.tell(new net.minecraft.server.TickTask(p.server.getTickCount(),()->{
                    if(p.level()==level)checkEmpty(p,key,use,count);
                }));
            }
        }catch(RuntimeException invalid){
            // A malformed record stays intact. Never interrupt a successful native consumption.
        }
    }
}
