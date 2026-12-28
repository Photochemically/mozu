package dev.expedition.exchange;

import java.util.IdentityHashMap;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.common.util.NonNullConsumer;

/** One cache per physical part, never per dimension or per position. */
final class LineLinks {
    private final IdentityHashMap<LazyOptional<?>, Link<?>> cache = new IdentityHashMap<>();
    private boolean closing;

    <T> LazyOptional<T> view(LazyOptional<T> parent, Function<BooleanSupplier, ?> factory) {
        if (closing || !parent.isPresent()) return LazyOptional.empty();
        var found = cache.get(parent);
        if (found != null) return found.child.cast();
        var link = new Link<>(parent, factory);
        cache.put(parent, link);
        parent.addListener(link);
        return link.child.cast();
    }

    void clear() {
        if (closing) return;
        closing = true;
        try {
            var entries = cache.values().toArray(Link<?>[]::new);
            cache.clear();
            for (var link : entries) link.close();
        } finally {
            closing = false;
        }
    }

    private final class Link<T> implements NonNullConsumer<LazyOptional<T>> {
        final LazyOptional<T> parent;
        final LazyOptional<?> child;

        Link(LazyOptional<T> parent, Function<BooleanSupplier, ?> factory) {
            this.parent = parent;
            child = LazyOptional.of(() -> factory.apply(this::active));
        }

        private boolean active() {
            return !closing && parent.isPresent() && child.isPresent() && cache.get(parent) == this;
        }

        void close() {
            if (parent.isPresent()) parent.removeListener(this);
            child.invalidate();
        }

        @Override public void accept(LazyOptional<T> invalidated) {
            cache.remove(parent, this);
            child.invalidate();
        }
    }
}
