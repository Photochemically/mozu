package dev.expedition.exchange;

import java.util.*;
import java.util.function.Predicate;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** Synchronous main-inventory commits only. No drop fallback, scoreboard or server-global claim flags. */
final class Claims {
    static final String KEY = "expedition_exchange:choices";
    enum Status { LOCKED, READY, CLAIMED, FULL, INVALID, PAID }
    interface Inventory<T> {
        int size();
        T get(int i);
        boolean empty(T slot);
        int capacity(T slot);
        T fill(T before, int added);
        void set(int i, T stack);
    }
    private record Change<T>(int slot, T before, T after) {}
    static Status status(CompoundTag persisted, Catalog.Node node, Predicate<String> completed) {
        if (persisted.contains(KEY) && !persisted.contains(KEY,Tag.TAG_COMPOUND)) return Status.INVALID;
        var records = persisted.getCompound(KEY);
        if (records.contains(node.id())) {
            var value = records.getString(node.id());
            return value.equals("gear") || value.equals("materials") ? Status.CLAIMED : Status.INVALID;
        }
        return node.unlocked(completed) ? Status.READY : Status.LOCKED;
    }
    // The first getCompound() on a new player returns a detached compound. Attach it before
    // writing any stacks, so an interrupted rollback cannot leave a second payable reward.
    static <T> Status deliverTo(CompoundTag root,String key,Catalog.Node node,String option,
                                Predicate<String> completed,Inventory<T> slots) {
        if (root.contains(key) && !root.contains(key,Tag.TAG_COMPOUND)) return Status.INVALID;
        boolean fresh=!root.contains(key);
        var persisted=root.getCompound(key);
        try {
            return deliver(persisted,node,option,completed,slots,()->{
                if(fresh)root.put(key,persisted);
            });
        } finally {
            if(fresh && persisted.isEmpty() && root.get(key)==persisted)root.remove(key);
        }
    }
    static <T> Status deliver(CompoundTag persisted, Catalog.Node node, String option,
                              Predicate<String> completed, Inventory<T> slots) {
        return deliver(persisted,node,option,completed,slots,()->{});
    }
    private static <T> Status deliver(CompoundTag persisted, Catalog.Node node, String option,
                                      Predicate<String> completed, Inventory<T> slots, Runnable attach) {
        var state = status(persisted,node,completed);
        if (state != Status.READY) return state;
        int remaining = node.reward(option).count();
        List<Change<T>> plan = new ArrayList<>();
        // Compatible stacks first. Construct all replacement stacks without mutating any live slot.
        for (int pass=0; pass<2 && remaining>0; pass++) {
            for (int i=0; i<slots.size() && remaining>0; i++) {
                T before = slots.get(i);
                if (slots.empty(before) != (pass==1)) continue;
                int n = Math.min(remaining,slots.capacity(before));
                if (n <= 0) continue;
                plan.add(new Change<>(i,before,slots.fill(before,n)));
                remaining -= n;
            }
        }
        if (remaining != 0) return Status.FULL;
        var records = persisted.getCompound(KEY);
        boolean hadLedger = persisted.contains(KEY);
        records.putString(node.id(),"pending_"+option);
        persisted.put(KEY,records);
        attach.run();
        int writes = 0;
        try {
            for (var change : plan) {
                writes++;
                slots.set(change.slot(),change.after());
                if(!Objects.equals(change.after(),slots.get(change.slot())))
                    throw new IllegalStateException("Reward slot rejected the write");
            }
            records.putString(node.id(),option);
        } catch (RuntimeException failure) {
            // Attempt every touched slot, including one that threw after mutating.
            boolean restored=true;
            while (writes>0) {
                var change=plan.get(--writes);
                try {
                    slots.set(change.slot(),change.before());
                    if(!Objects.equals(change.before(),slots.get(change.slot())))
                        throw new IllegalStateException("Reward slot rejected rollback");
                } catch(RuntimeException rollback) {
                    restored=false;
                    if(rollback!=failure) failure.addSuppressed(rollback);
                }
            }
            if(restored) {
                records.remove(node.id());
                if(!hadLedger && records.isEmpty())persisted.remove(KEY);
            }
            throw failure;
        }
        return Status.PAID;
    }
    private Claims() {}
}
