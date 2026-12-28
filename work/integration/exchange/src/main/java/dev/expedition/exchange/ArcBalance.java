package dev.expedition.exchange;

import blusunrize.immersiveengineering.api.crafting.IngredientWithSize;
import com.mojang.datafixers.util.Pair;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.util.Lazy;
import net.minecraftforge.registries.ForgeRegistries;
import blusunrize.immersiveengineering.common.crafting.ArcRecyclingRecipe;
import java.util.function.Supplier;
import net.minecraft.core.RegistryAccess;

/** Called once while IE builds a dynamic recipe, before its caches or network payload exist. */
public final class ArcBalance {
    private ArcBalance() {}

    public static ArcRecyclingRecipe balance(ResourceLocation key, Supplier<RegistryAccess> access,
            List<Pair<Lazy<ItemStack>,Double>> outputs, IngredientWithSize input, int time, int energy) {
        var rule=ArcRates.lookup(key.toString());
        if(rule!=null && eligible(key.toString(),rule,outputs,input)){
            outputs=List.of(Pair.of(outputs.get(0).getFirst(),rule.amount()));
            if(rule.batch()!=1)input=input.withSize(rule.batch());
        }
        return new ArcRecyclingRecipe(key,access,outputs,input,time,energy);
    }

    private static boolean eligible(String id,ArcRates rule,List<Pair<Lazy<ItemStack>,Double>> outputs,
            IngredientWithSize input) {
        if(outputs.size()!=1 || input.getCount()!=1)return false;
        var candidates=input.getMatchingStacks();
        if(candidates.length!=1 || candidates[0].isEmpty() || candidates[0].hasTag())return false;
        var output=outputs.get(0);
        var metal=output.getFirst().get();
        return !metal.isEmpty() && !metal.hasTag() && rule.accepts(id,item(candidates[0]),item(metal),
                input.getCount(),outputs.size(),output.getSecond());
    }

    private static String item(ItemStack stack) {
        return String.valueOf(ForgeRegistries.ITEMS.getKey(stack.getItem()));
    }
}
