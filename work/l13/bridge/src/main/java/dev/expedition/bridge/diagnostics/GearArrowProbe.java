package dev.expedition.bridge.diagnostics;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.ArrowItem;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.entries.TagEntry;
import net.minecraft.world.level.storage.loot.functions.SetItemCountFunction;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.providers.number.ConstantValue;
import net.minecraftforge.registries.ForgeRegistries;
import java.util.HashMap;
import java.util.Map;

/** Development-only. Expand a real tag once, without querying a chest or running a full loot table. */
final class GearArrowProbe {
    private static final String GEAR="silentgear:arrow";
    private static final String VANILLA="minecraft:arrow";
    private GearArrowProbe() {}

    // Count stored records only. Material resolution belongs to Silent Gear.
    static int parts(CompoundTag root) {
        if(root==null)return 0;
        var current=root;
        for(var key:new String[]{"SGear_Data","Construction"}) {
            if(!current.contains(key))return 0;
            if(!current.contains(key,Tag.TAG_COMPOUND))return -1;
            current=current.getCompound(key);
        }
        if(!current.contains("Parts"))return 0;
        if(!(current.get("Parts") instanceof ListTag list))return -1;
        return list.isEmpty() || list.getElementType()==Tag.TAG_COMPOUND?list.size():-1;
    }

    static String inspect(ServerPlayer player,boolean held) {
        if(held) {
            // Do not call the arrow factory on a real stack, even on a copy with the same UUID.
            var stack=player.getMainHandItem();
            if(stack.isEmpty() || !GEAR.equals(String.valueOf(ForgeRegistries.ITEMS.getKey(stack.getItem()))))
                throw new IllegalArgumentException("请主手持有寂静装备箭");
            return "主手寂静装备箭，"+describe(stack.copy())+"。仅查已存数据，未试射。";
        }
        var params=new LootParams.Builder(player.serverLevel()).create(LootContextParamSets.EMPTY);
        var context=new LootContext.Builder(params).withOptionalRandomSeed(1L).create(null);
        var expanded=TagEntry.expandTag(ItemTags.ARROWS)
                .apply(SetItemCountFunction.setCount(ConstantValue.exactly(4))).build();
        var samples=new HashMap<String,ItemStack>();
        expanded.expand(context,entry->entry.createItemStack(stack->{
            var id=String.valueOf(ForgeRegistries.ITEMS.getKey(stack.getItem()));
            if((GEAR.equals(id) || VANILLA.equals(id)) && samples.putIfAbsent(id,stack)!=null)
                throw new IllegalStateException("箭标签中出现重复样本");
        },context));
        return "箭标签对照，父条目设为4。"+sample(player,samples,VANILLA,"原版")+"。"
                +sample(player,samples,GEAR,"寂静装备")+"。未发射，未模拟命中。";
    }

    private static String describe(ItemStack stack) {
        int n=parts(stack.getTag());
        return "数量"+stack.getCount()+"，部件记录"+(n<0?"格式异常":n)
                +"，损耗"+stack.getDamageValue()+"/"+stack.getMaxDamage();
    }

    private static String sample(ServerPlayer player,Map<String,ItemStack> samples,String key,String label) {
        var stack=samples.get(key);
        if(stack==null || !(stack.getItem() instanceof ArrowItem arrow))
            throw new IllegalStateException("箭标签中缺少可检查的 "+key);
        var bow=new ItemStack(Items.BOW);
        var info=describe(stack);
        boolean accepts=((BowItem)Items.BOW).getAllSupportedProjectiles().test(stack);
        boolean infinite=arrow.isInfinite(stack,bow,player);
        // Only synthetic items reach this point. Never add the projectile to the level.
        var projectile=arrow.createArrow(player.serverLevel(),stack,player);
        return label+" "+info+"，弓匹配"+(accepts?"是":"否")+"，基础伤害参数"+projectile.getBaseDamage()
                +"，免减栈"+(infinite?"是":"否")+"，构造后损耗"+stack.getDamageValue()
                +(player.getAbilities().instabuild?"（创造能力）":"");
    }
}
