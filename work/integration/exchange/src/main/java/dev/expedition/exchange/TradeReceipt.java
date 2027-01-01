package dev.expedition.exchange;

import java.lang.ref.WeakReference;
import java.util.*;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.entity.player.PlayerContainerEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.TradeWithVillagerEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import static dev.expedition.exchange.Catalog.*;

/** Report completed workshop trades once on close. Never reserve goods or perform a transaction. */
public final class TradeReceipt {
    private TradeReceipt() {}

    record Line(Bundle first,Bundle second,Bundle result,int base,Tempering.Mark mark) {
        Line(Bundle first,Bundle second,Bundle result,int base){this(first,second,result,base,null);}
        // Native single-slot entries have no second ingredient. Require exactly one currency side.
        Line {
            if(second==null && first.item().equals(CURRENCY)==result.item().equals(CURRENCY))
                throw new IllegalArgumentException("Missing or ambiguous currency");
        }
        boolean nativeTrade(){return second==null;}
        boolean buying(){return result.item().equals(CURRENCY);}
        int delta(){return buying()?result.count():-(first.item().equals(CURRENCY)?first:second).count();}
        int paidDifference(){return first.item().equals(CURRENCY)?first.count()-base:0;}
    }
    static final class Totals {
        final Map<Line,Integer> lines=new LinkedHashMap<>();
        final Map<Line,StockQuote> stock=new HashMap<>();
        final Map<Line,OrderBench.Snapshot> craft=new HashMap<>();
        final Map<Line,WireMarket.Comparison> production=new LinkedHashMap<>();
        int sold,ordered,nativeCount,net,difference;
        void compare(Line line,FactoryPlan.Routes recipes){
            int lots=lines.get(line);
            var old=production.remove(line);
            if(old==null && (lots>1 || production.size()>=10))return;
            var now=WireMarket.compare(line,lots,recipes);
            if(now!=null && now.consistent(old))production.put(line,now);
        }
        void record(Line line) {
            if(line.nativeTrade())nativeCount++; else if(line.buying())sold++; else ordered++;
            net+=line.delta();
            difference+=line.paidDifference();
            lines.merge(line,1,Integer::sum);
        }
        Component message() {
            var header=Component.literal("工坊 · 交货 "+sold+" 单，委托 "+ordered+" 单"
                +(nativeCount==0?"":"，原生工贸 "+nativeCount+" 单")+" · 绿宝石 "+
                (net>0?"+":"")+net).withStyle(ChatFormatting.GOLD);
            if(difference!=0)header.append("（购买比原价"+(difference>0?"多付 ":"少付 ")+Math.abs(difference)+"）");
            var hover=Component.literal("仅工坊订单及指定工业交易，未折算材料价值");
            int shown=0;
            for(var pair:lines.entrySet()){
                if(++shown>10){hover.append("\n其余 "+(lines.size()-10)+" 种已计入合计");break;}
                Line row=pair.getKey();
                int count=pair.getValue();
                hover.append(row.nativeTrade()?"\n原生 · ":"\n").append(TradeDesk.total(row.first,count));
                if(!row.nativeTrade())hover.append(" + ").append(TradeDesk.total(row.second,count));
                hover.append(" → ").append(TradeDesk.total(row.result,count));
                if(row.mark()!=null)hover.append(" · ").append(ArmorBench.label(row.mark()));
                if(row.first.count()!=row.base())
                    hover.append("（首格每单 "+row.base()+"→"+row.first.count()+"）");
                var quote=stock.get(row);
                if(quote!=null)hover.append(quote.hint(row.first.count()));
                var cost=craft.get(row);
                if(cost!=null)hover.append("\n  ").append(cost.inputs(count));
            }
            header.append(Component.literal(" [明细]").withStyle(s->s.withColor(ChatFormatting.AQUA)
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,hover))));
            production.forEach((row,comparison)->header.append(FactoryDesk.comparison(row.buying(),comparison)));
            return header;
        }
    }
    static final class Visits<T> {
        private record Session<T>(WeakReference<T> menu,Totals totals) {}
        private final Map<UUID,Session<T>> active=new HashMap<>();
        Totals trade(UUID id,T menu,Line line) {
            var current=active.get(id);
            if(current==null || current.menu.get()!=menu){
                current=new Session<>(new WeakReference<>(menu),new Totals());
                active.put(id,current);
            }
            current.totals.record(line);
            return current.totals;
        }
        Totals take(UUID id,T menu) {
            var current=active.get(id);
            if(current==null || current.menu.get()!=menu)return null;
            active.remove(id);
            return current.totals;
        }
        void leave(UUID id){active.remove(id);}
        void clear(){active.clear();}
    }
    private static final Visits<MerchantMenu> visits=new Visits<>();
    private static Bundle bundle(ItemStack stack) {return GradedMarket.receipt(stack);}

    // Forge posts after MerchantOffer.take and increaseUses, before closing clears special prices.
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void trade(TradeWithVillagerEvent event) {
        if(!(event.getEntity() instanceof ServerPlayer player) || player instanceof FakePlayer
                || !(event.getAbstractVillager() instanceof Villager v) || v.getTradingPlayer()!=player
                || !(player.containerMenu instanceof MerchantMenu menu) || menu.getOffers()!=v.getOffers()
                || player.level()!=v.level())return;
        boolean resident=CareerOrders.resident(v);
        if(!resident && v.getClass()!=Villager.class)return;
        var offer=event.getMerchantOffer();
        if(offer==null || !menu.getOffers().contains(offer))return;
        var data=v.getVillagerData();
        var profession=net.minecraft.core.registries.BuiltInRegistries.VILLAGER_PROFESSION.getKey(data.getProfession());
        if(profession==null)return;
        var catalog=Exchange.catalog();
        String job=profession.toString();
        if(AtlasTrades.relevant(job)){
            AtlasTrades.learnedFrom(player,v,job,offer);
            return;
        }
        if(offer.getCostB().isEmpty()){
            if(!WorkshopPrices.enabled(catalog,job,resident)
                    || !WorkshopPrices.describe(offer,job,data.getLevel()).tracked())return;
        }else if(!resident || !TradeDesk.managed(catalog,offer,job,data.getLevel()))return;
        var a=offer.getCostA();
        var b=offer.getCostB();
        var out=offer.getResult();
        if(a.isEmpty() || out.isEmpty())return;
        var line=new Line(bundle(a),b.isEmpty()?null:bundle(b),bundle(out),offer.getBaseCostA().getCount(),
            b.isEmpty()?null:ArmorBench.masterMark(catalog,offer,job,data.getLevel()));
        var totals=visits.trade(player.getUUID(),menu,line);
        if((!line.nativeTrade() || job.equals(WorkshopPrices.IE+"electrician")) && line.mark()==null){
            try{
                if(WorkshopPrices.plain(a) && (b.isEmpty() || WorkshopPrices.plain(b)) && WorkshopPrices.plain(out)
                        && WireMarket.listed(catalog,WorkshopPrices.describe(offer,job,data.getLevel()),line.second()))
                    totals.compare(line,new FactoryRecipes(player.level()));
                else totals.production.remove(line);
            }catch(LinkageError|RuntimeException incompatible){
                totals.production.remove(line); // Keep the real transaction even when a mod recipe is unavailable.
            }
        }
        // Snapshot the recipe at trade time, never reprice after the merchant screen closes.
        if(!line.nativeTrade() && !line.buying() && line.mark()==null && totals.lines.size()<=10){
            if(!WorkshopPrices.plain(out))totals.craft.remove(line);
            else if(totals.lines.get(line)==1){
                var cost=OrderBench.lookup(player,line.result());
                if(cost!=null)totals.craft.put(line,cost.snapshot());
            }
        }
        var quote=StockQuote.after(line.base(),a.getMaxStackSize(),offer.getUses(),offer.getMaxUses(),
                offer.getDemand(),offer.getSpecialPriceDiff(),offer.getPriceMultiplier());
        if(quote!=null)totals.stock.put(line,quote);
        else totals.stock.remove(line);
    }
    @SubscribeEvent public static void close(PlayerContainerEvent.Close event) {
        if(event.getEntity() instanceof ServerPlayer player && event.getContainer() instanceof MerchantMenu menu){
            Totals totals=visits.take(player.getUUID(),menu);
            if(totals!=null && !player.isRemoved()) player.sendSystemMessage(totals.message());
        }
    }
    @SubscribeEvent public static void leave(PlayerEvent.PlayerLoggedOutEvent event) {
        if(event.getEntity() instanceof ServerPlayer p)visits.leave(p.getUUID());
    }
    @SubscribeEvent public static void stop(ServerStoppedEvent event){visits.clear();}
}
