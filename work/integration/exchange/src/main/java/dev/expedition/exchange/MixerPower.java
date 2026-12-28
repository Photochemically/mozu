package dev.expedition.exchange;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

/** Namespaced extension to the mixer's save only. Never add a saved balance to a live one. */
public final class MixerPower {
    static final String KEY = "expedition_exchange:mixer_energy";
    private MixerPower() {}

    public static void write(CompoundTag state, Tag serialized) {
        if (serialized instanceof CompoundTag data) state.put(KEY, data.copy());
    }

    public static CompoundTag read(CompoundTag state, int capacity) {
        if (!state.contains(KEY, Tag.TAG_COMPOUND)) return null;
        var saved = state.getCompound(KEY);
        if (!saved.contains("energy", Tag.TAG_INT)) return null;
        int charge = saved.getInt("energy");
        if (charge < 0 || charge > capacity) return null;
        var data = new CompoundTag();
        data.putInt("energy", charge);
        for (var key : new String[]{"averageInsertion", "averageExtraction"}) {
            int average = saved.contains(key, Tag.TAG_INT) ? saved.getInt(key) : 0;
            data.putInt(key, average < 0 || average > capacity ? 0 : average);
        }
        return data;
    }
}
