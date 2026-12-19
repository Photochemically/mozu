package dev.expedition.bridge.content.wda;

import dev.expedition.bridge.domain.BuildingBudget;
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
    private final int removed;

    private static Offer quote(int tier,ItemStack stack) {
        String id=Objects.toString(ForgeRegistries.ITEMS.getKey(stack.getItem()),"");
        return quote(tier,id,stack.getTag(),key->{
            var name=ResourceLocation.tryParse(key);
            var enchant=name==null?null:ForgeRegistries.ENCHANTMENTS.getValue(name);
            return enchant!=null && enchant.isTreasureOnly();
        });
    }

    static Offer quote(int tier,String id,CompoundTag tag,Predicate<String> isTreasure) {
        if(!BuildingBudget.managed(id))return Offer.PASS;
        int level=0;
        boolean treasure=false;
        String rarity=null;
        if(tag!=null) {
            if(tag.contains("BlockEntityTag"))return Offer.PASS;
            var affix=tag.getCompound("affix_data");
            if(affix.contains("rarity"))rarity=affix.getString("rarity");
            for(String key:List.of("StoredEnchantments","Enchantments")) {
                for(Tag raw:tag.getList(key,Tag.TAG_COMPOUND)) {
                    var entry=(CompoundTag)raw;
                    level=Math.max(level,entry.getInt("lvl"));
                    treasure|=isTreasure.test(entry.getString("id"));
                }
            }
        }
        return BuildingBudget.quote(tier,id,level,treasure,rarity);
    }

    GoodsFill(Container box,List<ItemStack> generated,GemLedger.Receipt claim) {
        var rows=new ArrayList<Line>();
        var indices=new ArrayList<Integer>();
        for(int i=0;i<generated.size();i++) {
            var stack=generated.get(i);
            if(stack.isEmpty() || stack.getCount()>64)continue;
            var offer=quote(claim.account.tier,stack);
            // Include pass-through stacks in the plan so they count toward coverage.
            indices.add(i);
            rows.add(new Line(offer,stack.getCount()));
        }
        var plan=claim.hold(rows);
        held=plan.held();
        int withheld=0;
        for(int i=rows.size()-1;i>=0;i--) {
            if(rows.get(i).offer()==Offer.PASS)continue;
            int index=indices.get(i),count=plan.kept()[i];
            withheld+=rows.get(i).count()-count;
            if(count==0)generated.remove(index);
            else {
                var stack=generated.get(index).copyWithCount(count);
                offered.add(new Portion<>(stack,rows.get(i).offer(),count));
                if(count!=rows.get(i).count())generated.set(index,stack.copy());
            }
        }
        removed=withheld;
        if(!offered.isEmpty())for(int i=0;i<box.getContainerSize();i++)if(box.getItem(i).isEmpty())vacant.set(i);
    }

    record Portion<T>(T stack,Offer offer,int count) {}
    record Slot<T>(T stack,int count) {}

    // Vanilla may split or clone stacks. Match at most the quantity offered, once per newly filled slot.
    static <T> Usage delivered(List<Portion<T>> offers,List<Slot<T>> slots,BiPredicate<T,T> same) {
        int[] available=offers.stream().mapToInt(Portion::count).toArray();
        var result=Usage.ZERO;
        for(var slot:slots) {
            int left=slot.count();
            for(int i=0;i<available.length && left>0;i++) {
                var portion=offers.get(i);
                if(available[i]==0 || !same.test(portion.stack(),slot.stack()))continue;
                int n=Math.min(left,available[i]);
                result=result.plus(portion.offer().charge(n));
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
}
