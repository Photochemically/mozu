package dev.expedition.exchange;

import java.util.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.MerchantOffer;
import static dev.expedition.exchange.FieldAtlas.*;
import static dev.expedition.exchange.DepotRules.MC;

/** Match the offer in the real menu. Never add offers, alter prices, or simulate a successful trade. */
final class AtlasTrades {
    private AtlasTrades(){}
    static final String CART=MC+"cartographer",LIB=MC+"librarian",EM=MC+"emerald",BOOK=MC+"book",
        PAPER=MC+"paper",COMPASS=MC+"compass",INK=MC+"ink_sac",QUILL=MC+"writable_book",MAP=MC+"map";
    static boolean relevant(String job){return CART.equals(job) || LIB.equals(job);}
    record Deal(String first,int cost,String second,int extra,String product,int count,int remaining){
        Lesson match(String job){
            if(cost<1 || cost>64 || count!=1 || remaining<0 || remaining>1024)return null;
            if(second.isEmpty()){
                if(extra!=0)return null;
                if(EM.equals(product)){
                    if(CART.equals(job) && Set.of(PAPER,COMPASS,MC+"glass_pane").contains(first))return Lesson.TILES;
                    if(LIB.equals(job) && Set.of(PAPER,BOOK,INK,QUILL).contains(first))return Lesson.RETURN;
                }
                if(CART.equals(job) && EM.equals(first) && MAP.equals(product))return Lesson.TILES;
                if(LIB.equals(job) && EM.equals(first) && (MC+"bookshelf").equals(product))return Lesson.RETURN;
            }else if(EM.equals(first) && extra==1){
                if(CART.equals(job) && COMPASS.equals(second) && (MC+"filled_map").equals(product))return Lesson.TILES;
                if(LIB.equals(job) && BOOK.equals(second) && (MC+"enchanted_book").equals(product))return Lesson.RETURN;
            }
            return null;
        }
        int batches(Map<String,Integer> stock){
            int n=Math.min(remaining,stock.getOrDefault(first,0)/cost);
            return extra==0?n:Math.min(n,stock.getOrDefault(second,0)/extra);
        }
    }
    static Map<String,Integer> reserve(Map<String,Integer> bag){
        var spare=new HashMap<>(bag);
        // Keep one blank map and one unused notebook, or the materials to make them.
        if(bag.getOrDefault(MAP,0)==0){take(spare,PAPER,8);take(spare,COMPASS,1);}
        if(bag.getOrDefault(QUILL,0)==0){
            if(bag.getOrDefault(BOOK,0)>0)take(spare,BOOK,1);else take(spare,PAPER,3);
            take(spare,INK,1);
            take(spare,MC+"feather",1);
        }else take(spare,QUILL,1);
        return spare;
    }
    private static void take(Map<String,Integer> bag,String id,int count){
        bag.computeIfPresent(id,(k,n)->Math.max(0,n-count));
    }
    private static boolean ordinary(ItemStack s){return !s.isEmpty() && blank(s.getTag());}
    private static Deal describe(MerchantOffer offer){
        var a=offer.getCostA();var b=offer.getCostB();var out=offer.getResult();
        if(!ordinary(a) || !b.isEmpty() && !ordinary(b) || out.isEmpty())return null;
        String product=CareerOrders.id(out);
        if(!ordinary(out) && !product.equals(MC+"enchanted_book") && !product.equals(MC+"filled_map"))return null;
        return new Deal(CareerOrders.id(a),a.getCount(),b.isEmpty()?"":CareerOrders.id(b),b.getCount(),
            product,out.getCount(),offer.getMaxUses()-offer.getUses());
    }
    static void learnedFrom(ServerPlayer p,Villager v,String job,MerchantOffer offer){
        if(!AtlasDesk.allowed(p) || !relevant(job) || v.getClass()!=Villager.class || v.isBaby()
                || !v.isAlive() || offer.getUses()<1 || offer.getUses()>offer.getMaxUses())return;
        try{
            var deal=describe(offer);
            if(deal==null)return;
            var skill=deal.match(job);
            if(skill==null)return;
            var root=Exchange.ledger(p);
            if(!learn(root,p.getUUID(),skill))return;
            p.getPersistentData().put(net.minecraft.world.entity.player.Player.PERSISTED_NBT_TAG,root);
            p.sendSystemMessage(Component.literal("从"+skill.job+"学会了"+skill.title+"。")
                .append(Exchange.action("查看手记","atlas")));
        }catch(RuntimeException unavailable){ /* Do not replace invalid player data or affect the transaction. */ }
    }
    static boolean requested(ServerPlayer p,String job){
        if(!relevant(job) || !AtlasDesk.allowed(p))return false;
        var hand=p.getMainHandItem();
        return !hand.isEmpty() && Set.of(PAPER,INK,MC+"feather",BOOK,QUILL,MAP,COMPASS,MC+"filled_map",MC+"glass_pane")
            .contains(CareerOrders.id(hand));
    }
    static void opened(ServerPlayer p,MerchantMenu menu,String job){
        if(!requested(p,job))return;
        try{
            var bag=new HashMap<String,Integer>();
            for(var stack:p.getInventory().items)if(ordinary(stack))
                bag.merge(CareerOrders.id(stack),stack.getCount(),Integer::sum);
            var spare=reserve(bag);
            var line=Component.literal("测绘 · 余料可做的交易（各行单算）");
            int shown=0;
            for(var offer:menu.getOffers()){
                var d=describe(offer);
                if(d==null || d.match(job)==null)continue;
                var detail=Component.literal("第 "+(menu.getOffers().indexOf(offer)+1)+" 项 · ")
                    .append(offer.getCostA().getHoverName()).append(" ×"+d.cost);
                if(d.extra>0)detail.append(" + ").append(offer.getCostB().getHoverName()).append(" ×"+d.extra);
                detail.append(" → ").append(offer.getResult().getItem().getDescription())
                    .append(d.remaining==0?" · 已售罄":" · 可做 "+d.batches(spare)+" 次");
                line.append("\n").append(detail);
                if(++shown>=8)break;
            }
            if(shown>0)p.sendSystemMessage(line.append("\n按主背包和快捷栏估算，先留一图一册或对应纸、指南针、书和墨囊。")
                .append("自动填充不受此限制，写过的书请另存。"));
        }catch(RuntimeException unavailable){ /* An unsupported quote must not interfere with the menu. */ }
    }
}
