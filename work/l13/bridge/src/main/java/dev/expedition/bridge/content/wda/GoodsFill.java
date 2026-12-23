package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.BuildingBudget;
import dev.expedition.bridge.domain.ExternalLoot;
import dev.expedition.bridge.domain.FoundryBudget;
import dev.expedition.bridge.domain.FoundrySite;
import dev.expedition.bridge.domain.BuildingBudget.*;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.registries.ForgeRegistries;
import java.util.*;
import java.util.function.BiPredicate;
import java.util.function.Predicate;

/** One short-lived receipt per LootContext. Never write to the container or inspect another box. */
final class GoodsFill {
    private final BitSet vacant=new BitSet();
    private final List<Portion<ItemStack>> offered=new ArrayList<>();
    private final Usage held;
    private final int removed,nuggets,restricted;

    static Offer quote(int tier,ItemStack stack,boolean extended) {
        String id=Objects.toString(ForgeRegistries.ITEMS.getKey(stack.getItem()),"");
        return quote(tier,id,stack.getTag(),extended,GoodsFill::treasure);
    }

    static boolean treasure(String key) {
        var name=ResourceLocation.tryParse(key);
        var enchant=name==null?null:ForgeRegistries.ENCHANTMENTS.getValue(name);
        return enchant!=null && enchant.isTreasureOnly();
    }

    static Offer quote(int tier,String id,CompoundTag tag,Predicate<String> isTreasure) {
        return quote(tier,id,tag,false,isTreasure);
    }
    static Offer quote(int tier,String id,CompoundTag tag,boolean extended,Predicate<String> isTreasure) {
        return quote(tier,id,tag,extended,isTreasure,true);
    }
    static Offer quote(int tier,String id,CompoundTag tag,boolean extended,Predicate<String> isTreasure,boolean includeAffix) {
        if(BuildingBudget.restricted(tier,id,extended))return Offer.BLOCK;
        if(!BuildingBudget.managed(id,extended))return Offer.PASS;
        int level=0;
        boolean treasure=false;
        String rarity=null;
        if(tag!=null) {
            if(tag.contains("BlockEntityTag") && !BuildingBudget.restricted(1,id,extended))return Offer.PASS;
            var affix=tag.getCompound("affix_data");
            if(includeAffix && affix.contains("rarity"))rarity=affix.getString("rarity");
            for(String key:List.of("StoredEnchantments","Enchantments")) {
                for(Tag raw:tag.getList(key,Tag.TAG_COMPOUND)) {
                    var entry=(CompoundTag)raw;
                    level=Math.max(level,entry.getInt("lvl"));
                    treasure|=isTreasure.test(entry.getString("id"));
                }
            }
        }
        return BuildingBudget.quote(tier,id,level,treasure,rarity,extended);
    }

    GoodsFill(Container box,List<ItemStack> generated,GemLedger.Receipt claim) {
        var rows=new ArrayList<Line>();
        var indices=new ArrayList<Integer>();
        int blocked=0,trimmed=0;
        var balance=claim.quota()==null?null:new FoundryBudget.Balance(claim.quota());
        for(int i=0;i<generated.size();i++) {
            var stack=generated.get(i);
            if(stack.isEmpty())continue;
            var offer=quote(claim.account.tier,stack,claim.account.extended);
            if(claim.career())offer=FieldStock.career(Objects.toString(ForgeRegistries.ITEMS.getKey(stack.getItem()),""),offer);
            if(ExternalLoot.supports(claim.account.target)) {
                var id=Objects.toString(ForgeRegistries.ITEMS.getKey(stack.getItem()),"");
                var tag=stack.getTag();
                var affix=tag==null?null:tag.getCompound("affix_data");
                String rarity=affix!=null&&affix.contains("rarity")?affix.getString("rarity"):null;
                if(!id.equals("apotheosis:gem"))offer=dev.expedition.bridge.domain.KayraSite.target(claim.account.target)
                        ?dev.expedition.bridge.domain.KayraSite.price(claim.account.tier,id,rarity,offer)
                        :dev.expedition.bridge.domain.SkySite.find(claim.account.target)!=null
                        ?dev.expedition.bridge.domain.SkySite.price(claim.account.tier,id,rarity,offer)
                        :dev.expedition.bridge.domain.AviarySite.target(claim.account.target)
                        ?dev.expedition.bridge.domain.AviarySite.price(claim.account.tier,id,rarity,offer)
                        :balance!=null
                        ?FoundrySite.price(claim.account.tier,id,rarity,offer)
                        :dev.expedition.bridge.domain.MiningSite.target(claim.account.target)
                        ?dev.expedition.bridge.domain.MiningSite.price(claim.account.tier,id,rarity,offer)
                        :dev.expedition.bridge.domain.DarkSite.target(claim.account.target)
                        ?ExternalLoot.dark(claim.account.tier,id,rarity,offer)
                        :dev.expedition.bridge.domain.FleetSite.find(claim.account.target)!=null
                        ?ExternalLoot.fleet(claim.account.tier,id,rarity,offer)
                        :ExternalLoot.adjust(claim.account.tier,id,rarity,offer);
            }
            if(balance!=null&&offer!=Offer.BLOCK){
                var itemId=Objects.toString(ForgeRegistries.ITEMS.getKey(stack.getItem()),"");
                int n=dev.expedition.bridge.domain.KayraSite.target(claim.account.target)
                        ?dev.expedition.bridge.domain.KayraSite.take(balance,itemId,stack.getCount())
                        :dev.expedition.bridge.domain.SkySite.find(claim.account.target)!=null
                        ?dev.expedition.bridge.domain.SkySite.take(balance,itemId,stack.getCount())
                        :balance.take(itemId,stack.getCount());
                if(n==0||n>64)offer=Offer.BLOCK;
                else if(n<stack.getCount()){
                    trimmed+=stack.getCount()-n;
                    stack=stack.copyWithCount(n);
                    generated.set(i,stack);
                }
            }
            if(stack.getCount()>64 && offer!=Offer.BLOCK)continue;
            if(claim.account.extended && claim.account.tier<3 && offer==Offer.BLOCK) {
                var id=ForgeRegistries.ITEMS.getKey(stack.getItem());
                if(id!=null && (ExternalLoot.supports(claim.account.target)||BuildingBudget.restricted(claim.account.tier,id.toString(),true)))
                    blocked+=stack.getCount();
            }
            // Include pass-through stacks in the plan so they count toward coverage.
            indices.add(i);
            rows.add(new Line(offer,Math.min(64,stack.getCount())));
        }
        var plan=claim.hold(rows,blocked);
        held=plan.held();
        int withheld=trimmed;
        for(int i=rows.size()-1;i>=0;i--) {
            if(rows.get(i).offer()==Offer.PASS)continue;
            int index=indices.get(i),count=plan.kept()[i];
            withheld+=generated.get(index).getCount()-count;
            if(count==0)generated.remove(index);
            else {
                var stack=generated.get(index).copyWithCount(count);
                offered.add(new Portion<>(stack,rows.get(i).offer(),count));
                if(count!=rows.get(i).count())generated.set(index,stack.copy());
            }
        }
        // One incidental stick only when the whole original roll was removed at zero balance.
        if(plan.consolation() && generated.isEmpty())
            generated.add(new ItemStack(net.minecraft.world.item.Items.STICK));
        if(plan.nuggets()>0) {
            var gold=new ItemStack(net.minecraft.world.item.Items.GOLD_NUGGET,plan.nuggets());
            var rate=BuildingBudget.quote(1,"minecraft:gold_nugget",0,false,null);
            offered.add(new Portion<>(gold.copy(),rate,plan.nuggets()));
            generated.add(gold);
        }
        removed=withheld;
        nuggets=plan.nuggets();
        restricted=blocked;
        if(!offered.isEmpty())for(int i=0;i<box.getContainerSize();i++)if(box.getItem(i).isEmpty())vacant.set(i);
    }

    record Portion<T>(T stack,Offer offer,int count) {}
    record Slot<T>(T stack,int count) {}

    // Vanilla may split or clone stacks. Match at most the quantity offered, once per newly filled slot.
    static <T> Usage delivered(List<Portion<T>> offers,List<Slot<T>> slots,BiPredicate<T,T> same) {
        return delivered(offers,slots,same,null);
    }
    static <T> Usage delivered(List<Portion<T>> offers,List<Slot<T>> slots,BiPredicate<T,T> same,int[] matched) {
        if(matched!=null && matched.length!=offers.size())throw new IllegalArgumentException("Receipt size mismatch");
        int[] available=offers.stream().mapToInt(Portion::count).toArray();
        var result=Usage.ZERO;
        for(var slot:slots) {
            int left=slot.count();
            for(int i=0;i<available.length && left>0;i++) {
                var portion=offers.get(i);
                if(available[i]==0 || !same.test(portion.stack(),slot.stack()))continue;
                int n=Math.min(left,available[i]);
                result=result.plus(portion.offer().charge(n));
                if(matched!=null)matched[i]+=n;
                available[i]-=n;
                left-=n;
            }
        }
        return result;
    }

    Usage actual(Container box) {
        var slots=new ArrayList<Slot<ItemStack>>();
        for(int i=vacant.nextSetBit(0);i>=0 && i<box.getContainerSize();i=vacant.nextSetBit(i+1)) {
            var stack=box.getItem(i);
            if(!stack.isEmpty())slots.add(new Slot<>(stack,stack.getCount()));
        }
        return delivered(offered,slots,ItemStack::isSameItemSameTags);
    }
    int heldUnits(){return held.units();}
    int removed(){return removed;}
    int nuggets(){return nuggets;}
    int restricted(){return restricted;}
}
