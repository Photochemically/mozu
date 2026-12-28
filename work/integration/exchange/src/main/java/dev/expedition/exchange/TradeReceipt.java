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

    record Line(Bundle first,Bundle second,Bundle result,int base) {
        boolean buying(){return result.item().equals(CURRENCY);}
        int delta(){return buying()?result.count():-(first.item().equals(CURRENCY)?first:second).count();}
        int paidDifference(){return first.item().equals(CURRENCY)?first.count()-base:0;}
    }
    static final class Totals {
        final Map<Line,Integer> lines=new LinkedHashMap<>();
        int sold,ordered,net,difference;
        void record(Line line) {
            if(line.buying())sold++; else ordered++;
            net+=line.delta();
            difference+=line.paidDifference();
            lines.merge(line,1,Integer::sum);
        }
        Component message() {
            var header=Component.literal("职业房 · 交货 "+sold+" 单，委托 "+ordered+" 单 · 绿宝石 "+
                (net>0?"+":"")+net).withStyle(ChatFormatting.GOLD);
            if(difference!=0)header.append("（委托比原价"+(difference>0?"多付 ":"少付 ")+Math.abs(difference)+"）");
            var hover=Component.literal("仅本次工坊交易，未折算材料价值");
            int shown=0;
            for(var pair:lines.entrySet()){
                if(++shown>10){hover.append("\n其余 "+(lines.size()-10)+" 种已计入合计");break;}
                Line row=pair.getKey();
                int count=pair.getValue();
                hover.append("\n").append(TradeDesk.total(row.first,count)).append(" + ").append(TradeDesk.total(row.second,count))
                    .append(" → ").append(TradeDesk.total(row.result,count));
            }
            return header.append(Component.literal(" [明细]").withStyle(s->s.withColor(ChatFormatting.AQUA)
                .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,hover))));
        }
    }
    static final class Visits<T> {
        private record Session<T>(WeakReference<T> menu,Totals totals) {}
        private final Map<UUID,Session<T>> active=new HashMap<>();
        void trade(UUID id,T menu,Line line) {
            var current=active.get(id);
            if(current==null || current.menu.get()!=menu){
                current=new Session<>(new WeakReference<>(menu),new Totals());
                active.put(id,current);
            }
            current.totals.record(line);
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
    private static Bundle bundle(ItemStack stack) {return new Bundle(CareerOrders.id(stack),stack.getCount());}

    // Forge posts after MerchantOffer.take and increaseUses, before closing clears special prices.
    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void trade(TradeWithVillagerEvent event) {
        if(!(event.getEntity() instanceof ServerPlayer player) || player instanceof FakePlayer
                || !(event.getAbstractVillager() instanceof Villager v) || v.getTradingPlayer()!=player
                || !(player.containerMenu instanceof MerchantMenu menu) || menu.getOffers()!=v.getOffers()
                || !v.getTags().contains(CareerOrders.RESIDENT)
                || !v.level().dimension().location().toString().equals(CareerOrders.POCKET))return;
        var offer=event.getMerchantOffer();
        if(offer==null || !menu.getOffers().contains(offer))return;
        var data=v.getVillagerData();
        var profession=net.minecraft.core.registries.BuiltInRegistries.VILLAGER_PROFESSION.getKey(data.getProfession());
        if(profession==null || !TradeDesk.managed(Exchange.catalog(),offer,profession.toString(),data.getLevel()))return;
        var a=offer.getCostA();
        var b=offer.getCostB();
        var out=offer.getResult();
        if(a.isEmpty() || b.isEmpty() || out.isEmpty())return;
        visits.trade(player.getUUID(),menu,new Line(bundle(a),bundle(b),bundle(out),offer.getBaseCostA().getCount()));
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
