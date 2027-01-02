package dev.expedition.exchange;

import java.util.IdentityHashMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraftforge.event.entity.player.PlayerContainerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/** Clamp the discount component of identified single-slot trades and pocket-only master commissions.
 * Vanilla still owns base prices, demand, uses, restocks, serialization and reset on close. */
public final class WorkshopPrices {
    private WorkshopPrices() {}
    static final String IE="immersiveengineering:";
    static final String EM="minecraft:emerald";

    record Offer(String job,int level,String first,int base,String result,int count,
                 boolean single,boolean plain,int max,int xp,float multiplier) {
        int floor() {
            int supply=MarketLimits.supplyFloor(this);
            if(supply!=0)return supply;
            int ingot=MarketLimits.ingotFloor(this);
            if(ingot!=0)return ingot;
            if(!single || !plain || count!=1 || level<2 || level>5)return 0;
            if(EM.equals(result) && base>=4 && base<=8 && max==16 && xp==10 && multiplier==0.05f){
                if(job.equals(IE+"engineer") && (first.equals(IE+"stick_iron") || first.equals("silentgear:iron_rod")))
                    return 4; // Two ingots per hammer, two rods per ingot even by hand.
                if(job.equals(IE+"electrician") && level>=3 && first.equals(IE+"wire_aluminum"))return 3;
            }
            if(!job.equals(IE+"electrician") || !first.equals(EM) || max!=3 || multiplier!=0.2f)return 0;
            // At three wires per emerald even a pristine suit must return less than it cost.
            return switch(result){
                case IE+"armor_faraday_boots" -> xp==15 && base>=5 && base<=7?3:0;
                case IE+"armor_faraday_leggings" -> xp==15 && base>=9 && base<=11?5:0;
                case IE+"armor_faraday_helmet" -> level>=3 && xp==20 && base>=5 && base<=7?4:0;
                case IE+"armor_faraday_chestplate" -> level>=3 && xp==20 && base>=11 && base<=15?6:0;
                default -> 0;
            };
        }
        boolean tracked(){
            if(WireMarket.nativeOffer(this) || floor()>0 || MarketLimits.resaleMetal(this)!=null)return true;
            if(!single || !plain || level<1 || level>5 || !first.equals(EM) || base<1 || base>3
                    || count!=1 || max!=12 || xp!=1 || multiplier!=0.2f)return false;
            return (job.equals(IE+"machinist") && result.equals(IE+"hammer"))
                || (job.equals(IE+"electrician") && result.equals(IE+"wirecutter"));
        }
        int adjusted(int special) {
            int floor=floor();
            // Demand can fall during the same open session. Never fold a temporary premium into a discount.
            return floor==0 || special>=0?special:Math.max(special,floor-base);
        }
    }

    static boolean plain(ItemStack stack){
        var tag=stack.getTag();
        return !stack.isEmpty() && (tag==null || tag.isEmpty() ||
            (stack.isDamageableItem() && tag.size()==1 && tag.contains("Damage",3) && tag.getInt("Damage")==0));
    }

    private static boolean standard(String job,ItemStack stack){
        if(plain(stack))return true;
        if(!job.equals("minecraft:toolsmith") || !stack.isEnchanted() || stack.isDamaged())return false;
        if(!stack.is(net.minecraft.world.item.Items.IRON_AXE) && !stack.is(net.minecraft.world.item.Items.IRON_PICKAXE))return false;
        var tag=stack.getTag();
        return tag!=null && tag.contains("Enchantments",9)
                && tag.getAllKeys().stream().allMatch(k->k.equals("Damage")||k.equals("Enchantments"));
    }
    static Offer describe(MerchantOffer offer,String job,int level) {
        var a=offer.getBaseCostA();
        var out=offer.getResult();
        return new Offer(job,level,CareerOrders.id(a),a.getCount(),CareerOrders.id(out),out.getCount(),
                offer.getCostB().isEmpty(),plain(a)&&standard(job,out),offer.getMaxUses(),offer.getXp(),offer.getPriceMultiplier());
    }
    static boolean enabled(Catalog catalog,String job,boolean pocket){
        if(!MarketLimits.eligible(job,!catalog.orders().isEmpty() || (pocket && !catalog.demand().isEmpty()),pocket))return false;
        if(MarketLimits.vanilla(job))
            return net.minecraftforge.fml.ModList.get().isLoaded("immersiveengineering")
                && catalog.orders().stream().anyMatch(o->o.job().equals("machinist"));
        return catalog.professions().stream().anyMatch(k->job.equals(IE+k));
    }
    static boolean wheelOffer(MerchantOffer offer,String job,int level){
        var a=offer.getBaseCostA();
        var b=offer.getCostB();
        var out=offer.getResult();
        return WheelOrder.matches(job,level,CareerOrders.id(a),a.getCount(),CareerOrders.id(b),b.getCount(),
            CareerOrders.id(out),out.getCount(),offer.getMaxUses(),offer.getXp(),offer.getPriceMultiplier(),
            plain(a) && plain(b) && plain(out));
    }

    private static boolean apply(MerchantOffer offer,String job,int level,Villager v) {
        int special=offer.getSpecialPriceDiff();
        if(special>=0)return false;
        if(!offer.getCostB().isEmpty()){
            if(!CareerOrders.resident(v))return false;
            if(wheelOffer(offer,job,level)){
                int price=WheelOrder.discount(special);
                if(price==special)return false;
                offer.setSpecialPriceDiff(price);
                return true;
            }
            if(ArmorBench.masterMark(Exchange.catalog(),offer,job,level)==null)return false;
            int base=offer.getBaseCostA().getCount();
            int capped=MasterBooks.BOOK.equals(CareerOrders.id(offer.getResult()))
                    ?MasterBooks.discount(base,special):Tempering.discount(base,special);
            if(capped==special)return false;
            offer.setSpecialPriceDiff(capped);
            return true;
        }
        var row=describe(offer,job,level);
        int adjusted=row.adjusted(special);
        String metal=MarketLimits.resaleMetal(row);
        // The largest audited listing uses thirteen ingots.
        if(metal!=null && (long)row.base()+special<7 && net.minecraftforge.fml.ModList.get().isLoaded("immersiveengineering")){
            try{
                int minimum=ArcResale.minimum(v.level(),offer.getResult(),metal,row.base());
                if(minimum>0)adjusted=Math.max(adjusted,minimum-row.base());
            }catch(RuntimeException | LinkageError ignored){
                // An unavailable optional recipe must not keep a player out of the trade screen.
            }
        }
        if(adjusted==special)return false;
        offer.setSpecialPriceDiff(adjusted);
        return true;
    }

    // Forge fires Open synchronously after vanilla applies discounts, before sending the offers packet.
    // A failed interaction must never carry over to a later menu, even for the same player.
    static final class Pending<P,V> {
        private final IdentityHashMap<P,Ticket<V>> active=new IdentityHashMap<>();
        record Ticket<V>(V resident,int tick) {}
        Runnable expect(P player,V resident,int tick) {
            var ticket=new Ticket<>(resident,tick);
            active.put(player,ticket);
            return ()->{if(active.get(player)==ticket)active.remove(player);};
        }
        V take(P player,int tick) {
            var ticket=active.remove(player);
            return ticket!=null && ticket.tick==tick?ticket.resident:null;
        }
        void clear(){active.clear();}
    }

    private static final Pending<ServerPlayer,Villager> pending=new Pending<>();
    static void expect(ServerPlayer player,Villager villager){
        int tick=player.server.getTickCount();
        player.server.tell(new net.minecraft.server.TickTask(tick,pending.expect(player,villager,tick)));
    }
    @SubscribeEvent public static void stop(ServerStoppedEvent event){pending.clear();}

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void opening(PlayerContainerEvent.Open event) {
        if(!(event.getEntity() instanceof ServerPlayer player))return;
        var v=pending.take(player,player.server.getTickCount());
        if(v==null || !(event.getContainer() instanceof MerchantMenu menu) || player.containerMenu!=menu
                || v.getTradingPlayer()!=player || v.level()!=player.level() || !v.isAlive() || v.isBaby()
                || !CareerOrders.resident(v) && v.getClass()!=Villager.class
                || menu.getOffers()!=v.getOffers())return;
        var data=v.getVillagerData();
        String job=BuiltInRegistries.VILLAGER_PROFESSION.getKey(data.getProfession()).toString();
        var catalog=Exchange.catalog();
        boolean pocket=CareerOrders.resident(v);
        if(AtlasTrades.relevant(job)){
            AtlasTrades.opened(player,menu,job);
            return;
        }
        if(!enabled(catalog,job,pocket))return;
        boolean limited=false;
        for(var offer:menu.getOffers())limited|=apply(offer,job,data.getLevel(),v);
        if(pocket && !MarketLimits.vanilla(job))TradeDesk.opened(player,v,catalog,job,limited);
        else if(limited)player.displayClientMessage(net.minecraft.network.chat.Component.literal(
            "工贸 · 部分工业品折扣已到下限"),true);
        MidCounter.opened(player,menu,job,data.getLevel(),pocket);
        HaulDeals.opened(player,menu,job,data.getLevel(),pocket);
    }
}
