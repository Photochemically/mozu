package dev.expedition.exchange;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

public final class CareerOrders {
    static final String RESIDENT = "expedition_bridge.field_resident";
    static final String POCKET = "dimdoors:dungeon_pockets";

    static boolean eligible(String dimension, boolean tagged, boolean adult, boolean available) {
        return tagged && adult && available && POCKET.equals(dimension);
    }

    // Check the marker before touching getOffers(), which can itself roll vanilla stock.
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onTrade(PlayerInteractEvent.EntityInteract event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player instanceof FakePlayer
                || player.isSpectator() || player.isSecondaryUseActive()
                || !(event.getTarget() instanceof Villager villager)
                || villager.isBaby() || !villager.isAlive() || villager.isTrading() || villager.isSleeping())return;
        var data=villager.getVillagerData();
        String profession=BuiltInRegistries.VILLAGER_PROFESSION.getKey(data.getProfession()).toString();
        var catalog=Exchange.catalog();
        boolean pocket=resident(villager);
        if(AtlasTrades.requested(player,profession) && villager.getClass()==Villager.class){
            WorkshopPrices.expect(player,villager);
            return;
        }
        if(!WorkshopPrices.enabled(catalog,profession,pocket))return;
        if(!pocket){
            // No offer creation or inventory inspection outside the designated pocket residents.
            if(villager.getClass()==Villager.class)WorkshopPrices.expect(player,villager);
            return;
        }
        for (var order : catalog.orders()) {
            if (!order.matches(profession,data.getLevel())) continue;
            ItemStack ingredient=Exchange.stack(order.input()), product=ArmorBench.product(order);
            if (ingredient.isEmpty() || product.isEmpty()) continue;
            var offers=villager.getOffers();
            if (offers.size()>=100 || offers.stream().anyMatch(o -> order.present(
                    id(o.getBaseCostA()),id(o.getCostB()),id(o.getResult())))) continue;
            // Only slot A receives vanilla discounts. The full material bill stays in B.
            offers.add(new MerchantOffer(new ItemStack(Items.EMERALD,order.emeralds()),ingredient,product,
                order.uses(),order.xp(),0.05F));
        }
        for (var row : catalog.demand()) {
            if (!row.matches(profession,data.getLevel())) continue;
            ItemStack support=Exchange.stack(row.support()), goods=Exchange.stack(row.goods());
            if (support.isEmpty() || goods.isEmpty()) continue;
            var offers=villager.getOffers();
            if (offers.size()>=100 || offers.stream().anyMatch(o -> GradedMarket.present(row,o))) continue;
            // Goods in B are never discounted, even with Hero of the Village.
            offers.add(new MerchantOffer(support,goods,new ItemStack(Items.EMERALD,row.emeralds()),
                row.uses(),row.xp(),0.05F));
        }
        WorkshopPrices.expect(player,villager);
    }

    static boolean resident(Villager v){
        return eligible(v.level().dimension().location().toString(),v.getTags().contains(RESIDENT),!v.isBaby(),v.isAlive());
    }

    static String id(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }
}
