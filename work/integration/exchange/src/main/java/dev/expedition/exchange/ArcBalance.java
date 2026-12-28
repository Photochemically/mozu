package dev.expedition.exchange;

import blusunrize.immersiveengineering.api.crafting.IngredientWithSize;
import com.mojang.datafixers.util.Pair;
import java.util.List;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.common.util.Lazy;
import net.minecraftforge.registries.ForgeRegistries;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

/** Called once while IE builds a dynamic recipe, before its caches or network payload exist. */
public final class ArcBalance {
    private ArcBalance() {}

    public static void balance(Args args) {
        ResourceLocation key=args.get(0);
        String id=key.toString();
        var rule=ArcRates.lookup(id);
        if(rule==null)return;
        List<Pair<Lazy<ItemStack>,Double>> outputs=args.get(2);
        IngredientWithSize input=args.get(3);
        if(outputs.size()!=1 || input.getCount()!=1)return;
        var candidates=input.getMatchingStacks();
        if(candidates.length!=1 || candidates[0].isEmpty() || candidates[0].hasTag())return;
        var output=outputs.get(0);
        var metal=output.getFirst().get();
        if(metal.isEmpty() || metal.hasTag() || !rule.accepts(id,item(candidates[0]),item(metal),
                input.getCount(),outputs.size(),output.getSecond()))return;
        // IE passes the same ingredient to the matcher, queue and network serializer.
        // Keep the original metal supplier, duration, power and nugget rounding.
        args.set(2,List.of(Pair.of(output.getFirst(),rule.amount())));
        if(rule.batch()!=1)args.set(3,input.withSize(rule.batch()));
    }

    private static String item(ItemStack stack) {
        return String.valueOf(ForgeRegistries.ITEMS.getKey(stack.getItem()));
    }
}
