package dev.expedition.exchange;

import blusunrize.immersiveengineering.api.crafting.IngredientWithSize;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.NonNullList;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/** A detached, refillable slot plan. A held primary can be a dedicated mixer ingredient. */
final class FeedPlan {
    private final NonNullList<ItemStack> feed;
    private final int[] available, required, capacity;
    private final int n;

    private FeedPlan(int length, int slots) {
        feed = NonNullList.withSize(slots, ItemStack.EMPTY);
        n = length;
        available = new int[n];
        capacity = new int[n];
        required = new int[slots];
    }

    // Main hand is the only primary feed. One item type per additive position, in refillable lots.
    // Copy even plain stacks: IE temporarily shrinks its arguments during recipe matching.
    record Stock(ItemStack kind, int count) {}
    static List<Stock> stock(ServerPlayer player) {
        var totals = new ArrayList<Stock>();
        var bag = player.getInventory();
        for (int i = 0; i < bag.items.size(); i++) {
            var s = bag.items.get(i);
            if (i == bag.selected || !WorkshopPrices.plain(s) || s.getCount() > s.getMaxStackSize()) continue;
            int j = 0;
            while (j < totals.size() && !ItemStack.isSameItemSameTags(s, totals.get(j).kind())) j++;
            if (j == totals.size()) totals.add(new Stock(s.copyWithCount(1), s.getCount()));
            else {
                var prior = totals.get(j);
                totals.set(j, new Stock(prior.kind(), Math.addExact(prior.count(), s.getCount())));
            }
        }
        return totals;
    }

    static FeedPlan plan(List<Stock> bag, IngredientWithSize[] parts, int slots, ItemStack held) {
        if (parts.length > slots) return null;
        var plan = new FeedPlan(parts.length, slots);
        boolean assigned = false;
        for (int i = 0; i < parts.length; i++) {
            var part = parts[i];
            int unit = part.getCount();
            if (unit <= 0) return null;
            if (!held.isEmpty() && part.getBaseIngredient().test(held)) {
                if (assigned || unit > held.getMaxStackSize()) return null;
                assigned = true;
                plan.feed.set(i, held.copyWithCount(unit));
                plan.available[i] = held.getCount();
            } else if (!plan.select(i, part, bag)) return null;
            for (int j = 0; j < i; j++) {
                // Decline overlaps even if two stacks are different. Slot order could change the actual bill.
                if (parts[j].getBaseIngredient().test(plan.feed.get(i)) ||
                        part.getBaseIngredient().test(plan.feed.get(j))) return null;
            }
            plan.capacity[i] = plan.available[i] / unit;
            plan.required[i] = unit;
        }
        return held.isEmpty() || assigned ? plan : null;
    }

    private boolean select(int i, IngredientWithSize part, List<Stock> bag) {
        int unit = part.getCount();
        for (var s : bag) {
            if (unit > s.kind().getMaxStackSize() || !part.getBaseIngredient().test(s.kind())) continue;
            if (s.count() > available[i]) {
                feed.set(i, s.kind().copyWithCount(unit));
                available[i] = s.count();
            }
        }
        if (feed.get(i).isEmpty()) {
            for (var example : part.getMatchingStacks()) {
                if (WorkshopPrices.plain(example) && unit <= example.getMaxStackSize()) {
                    feed.set(i, example.copyWithCount(unit));
                    break;
                }
            }
        }
        return !feed.get(i).isEmpty();
    }

    NonNullList<ItemStack> inputs() {
        var detached = NonNullList.withSize(feed.size(), ItemStack.EMPTY);
        for (int i = 0; i < n; i++) detached.set(i, feed.get(i).copy());
        return detached;
    }

    int[] capacity() { return capacity.clone(); }
    int[] required() { return required.clone(); }
    int batches() { return java.util.Arrays.stream(capacity).min().orElse(0); }

    void describe(MutableComponent info, int runs) {
        for (int i = 0; i < n; i++) {
            int need = required[i] * runs;
            var kind = feed.get(i).getItem().getDescription();
            info.append("\n").append(kind).append(" 每批 ×" + required[i] + "，共用 " + need + "，余 " + (available[i] - need));
            if (available[i] < required[i]) info.append("，首批差 " + (required[i] - available[i]));
        }
    }
}
