package dev.expedition.exchange;

import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Separate capacity simulation from a single paid roll. No shared state or cached result. */
public final class Dismantling {
    private Dismantling() {}

    public static <T> List<T> outputs(boolean simulate,Supplier<List<T>> maximum,
                                     BooleanSupplier fits,Supplier<List<T>> actual) {
        if(simulate) return maximum.get();
        if(!fits.getAsBoolean()) return List.of();
        return actual.get();
    }

    public static int remaining(int count,boolean accepted) {
        return accepted && count>0?count-1:count;
    }
}
