package dev.expedition.exchange;

import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.EnchantedBookItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.AnvilUpdateEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import static dev.expedition.exchange.Catalog.*;
import static dev.expedition.exchange.Tempering.*;

/** One output builder for previews, live anvil results and the five master trades. */
public final class ArmorBench {
    private ArmorBench() {}
    private static Enchantment find(String key) {
        return BuiltInRegistries.ENCHANTMENT.getOptional(ResourceLocation.parse(key)).orElse(null);
    }
    static Component label(Mark mark) {
        var effect=find(mark.enchantment());
        return effect==null?Component.literal("附魔未加载"):effect.getFullname(mark.rank());
    }

    private static boolean allowed(ItemStack item,Enchantment effect,int rank,Map<String,Integer> stored) {
        if(effect==null || rank>effect.getMaxLevel() || !effect.canEnchant(item)
                || !item.canApplyAtEnchantingTable(effect)
                || !item.isBookEnchantable(EnchantedBookItem.createForEnchantment(new EnchantmentInstance(effect,rank))))
            return false;
        Set<Enchantment> all=new HashSet<>(item.getAllEnchantments().keySet());
        for(String key:stored.keySet())all.add(find(key));
        return Tempering.compatible(effect,all,Enchantment::isCompatibleWith);
    }

    private static ItemStack make(ItemStack original,Mark mark,Integer penalty) {
        if(original.getCount()!=1 || !(original.getItem() instanceof ArmorItem))return ItemStack.EMPTY;
        var item=original.copy();
        if(!item.isDamageableItem() || item.getDamageValue()>=item.getMaxDamage())return ItemStack.EMPTY;
        var stored=ArmorTags.read(original.getTag());
        var effect=find(mark.enchantment());
        if(stored==null || !allowed(item,effect,mark.rank(),stored)
                || item.getEnchantmentLevel(effect)!=stored.getOrDefault(mark.enchantment(),0)
                || item.getAllEnchantments().getOrDefault(effect,0).intValue()!=item.getEnchantmentLevel(effect))return ItemStack.EMPTY;
        var next=ArmorTags.apply(original.getTag(),mark,penalty);
        if(next==null)return ItemStack.EMPTY;
        var out=original.copy();
        out.setTag(next.copy());
        if(out.getEnchantmentLevel(effect)!=mark.rank() || out.getAllEnchantments().getOrDefault(effect,0)!=mark.rank()
                || !next.equals(out.getTag()))return ItemStack.EMPTY;
        return out;
    }

    // A conservative shortlist, not a substitute for the actual anvil result or its price.
    static boolean bookCandidate(ItemStack hand,Mark mark) {
        if(mark==null || hand.getCount()!=1)return false;
        var sample=hand.copy();
        if(!sample.isDamageableItem() || sample.getDamageValue()>=sample.getMaxDamage())return false;
        var stored=ArmorTags.read(sample.getTag());
        var effect=find(mark.enchantment());
        if(stored==null || !allowed(sample,effect,mark.rank(),stored))return false;
        int active=sample.getEnchantmentLevel(effect);
        return sample.getAllEnchantments().getOrDefault(effect,0)==active
            && MasterBooks.improves(stored.getOrDefault(mark.enchantment(),0),active,mark.rank(),effect.getMaxLevel());
    }

    static ItemStack product(Order order) {
        return product(order.result(),order.mark());
    }
    static ItemStack product(Bundle result,Mark mark) {
        if(MasterBooks.BOOK.equals(result.item()) && mark!=null) {
            var effect=find(mark.enchantment());
            if(effect==null || result.count()!=1 || mark.rank()<1 || mark.rank()>effect.getMaxLevel()
                    || !effect.isTradeable() || !effect.isAllowedOnBooks() || effect.isTreasureOnly() || effect.isCurse())
                return ItemStack.EMPTY;
            return EnchantedBookItem.createForEnchantment(new EnchantmentInstance(effect,mark.rank()));
        }
        var product=Exchange.stack(result);
        return mark==null?product:make(product,mark,null);
    }
    static Mark masterMark(Catalog catalog,MerchantOffer offer,String profession,int level) {
        if(level!=5 || offer.getCostB().isEmpty() || offer.getPriceMultiplier()!=0.05F)return null;
        var a=offer.getBaseCostA();
        var b=offer.getCostB();
        var out=offer.getResult();
        if(!WorkshopPrices.plain(a) || !WorkshopPrices.plain(b) || !CURRENCY.equals(CareerOrders.id(a)))return null;
        for(var row:catalog.orders()) {
            if(row.mark()==null || !row.matches(profession,level) || !row.input().item().equals(CareerOrders.id(b))
                    || !row.result().item().equals(CareerOrders.id(out)) || row.input().count()!=b.getCount()
                    || row.emeralds()!=a.getCount() || row.uses()!=offer.getMaxUses() || row.xp()!=offer.getXp())continue;
            if(out.getCount()==1 && ItemStack.isSameItemSameTags(out,product(row)))return row.mark();
        }
        return null;
    }

    record Attempt(Quote quote,ItemStack output,String unavailable) {}
    private static Attempt unavailable(String why) {return new Attempt(null,ItemStack.EMPTY,why);}
    static Attempt plan(ItemStack left,Rule rule,int initial) {
        var part=Exchange.stack(new Bundle(rule.material(),1));
        var levels=ArmorTags.read(left.getTag());
        if(levels==null || part.isEmpty())return unavailable("材料或装备数据异常");
        if(left.getItem().isValidRepairItem(left,part))return unavailable("已有原生维修方式");
        int current=levels.getOrDefault(rule.enchantment(),0);
        if(current>=rule.cap())return unavailable("已达工艺上限");
        var quote=rule.quote(current,left.getBaseRepairCost(),initial);
        if(quote==null)return unavailable("费用超出工艺范围");
        var output=make(left,quote.mark(),quote.newPrior());
        return output.isEmpty()?unavailable("装备限制或附魔冲突"):new Attempt(quote,output,null);
    }

    static int supported(Tempering data) {
        int count=0;
        for(var group:data.targets().entrySet())
            for(var rule:group.getValue()){
                var left=Exchange.stack(new Bundle(group.getKey(),1));
                if(!left.isEmpty() && plan(left,rule,0).quote()!=null)count++;
            }
        return count;
    }

    @SubscribeEvent(priority=EventPriority.LOWEST)
    public static void update(AnvilUpdateEvent event) {
        if(!(event.getPlayer() instanceof ServerPlayer player) || player instanceof FakePlayer || player.isSpectator()
                || !event.getOutput().isEmpty() || event.getLeft().getCount()!=1 || event.getRight().isEmpty())return;
        var rules=Exchange.loaded.tempering().targets().get(CareerOrders.id(event.getLeft()));
        if(rules==null || event.getRight().hasTag())return;
        for(var rule:rules) {
            if(!rule.material().equals(CareerOrders.id(event.getRight())))continue;
            var left=event.getLeft().copy();
            if(!ServiceAnvil.unchangedName(event.getName(),left.getHoverName().getString(),left.hasCustomHoverName()))return;
            var attempt=plan(left,rule,event.getCost());
            if(attempt.quote()==null || event.getRight().getCount()<attempt.quote().units())return;
            // Forge takes both charges only when its output slot is collected.
            event.setMaterialCost(attempt.quote().units());
            event.setCost(attempt.quote().cost());
            event.setOutput(attempt.output());
            return;
        }
    }

    static int preview(ServerPlayer player) {
        var hand=player.getMainHandItem();
        if(hand.isEmpty()||!RepairWatch.safe(hand))return Exchange.fail(player,"请主手拿一件数据正常的防具。");
        var left=hand.copy();
        var rules=Exchange.loaded.tempering().targets().get(CareerOrders.id(left));
        if(rules==null || left.getCount()!=1)return Exchange.fail(player,"主手请拿一件可强化的工业防具、维度门织甲或以太防具。");
        var header=Component.literal("铁砧 · 左放防具，右放材料，不同时改名。每次提升一级。")
                .append(Exchange.action("记录","gear mark"));
        StudyUse.Stock inventory=null;
        if(MasterDesk.available(player)){
            header.append(StudyUseDesk.link());
            if(JourneyDesk.clearHands(player)&&!player.isSpectator()){
                try{inventory=StudyUseProbe.materials(player).stock();}
                catch(RuntimeException|LinkageError unavailable){header.append(" · 留料未核");}
            }
        }
        player.sendSystemMessage(header);
        for(var rule:rules) {
            var attempt=plan(left,rule,0);
            var q=attempt.quote();
            if(q==null) {
                var effect=find(rule.enchantment());
                player.sendSystemMessage(Component.empty().append(effect==null?Component.literal("未加载"):
                    Component.translatable(effect.getDescriptionId())).append(" · "+attempt.unavailable()));
                continue;
            }
            var text=Component.empty().append(label(q.mark())).append(" · ")
                .append(Exchange.offerLabel(new Bundle(rule.material(),q.units())));
            if(inventory==null){
                int count=StudyUseProbe.count(player,rule.material(),false);
                text.append("（主背包 "+count+"，未扣留料）");
            }else{
                var split=inventory.split(rule.material(),q.units());
                if(split.repair()+split.work()>0)text.append(" · 急修留 "+split.repair()+" · 目标留 "+split.work());
                if(split.uncertain())text.append(" · 留料待核");
                else if(split.register())text.append(" · 先登记");
                else text.append(" · 可用 "+split.free()+(split.shortage()>0?"，缺 "+split.shortage():"，用后余 "+split.left()));
            }
            player.sendSystemMessage(text.append(" · "+ServiceAnvil.fee(player,q.cost())+" · 下次基础费 "+q.newPrior()));
        }
        return 1;
    }
}
