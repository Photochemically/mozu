package dev.expedition.bridge.diagnostics;

import net.minecraft.resources.ResourceLocation;
import java.util.LinkedHashSet;

/**
 * Parses the optional tail of {@code /expedition test natural start [dimension ...]
 * [--biome id] [--entity id]}. Pure string parsing so it can be pinned by unit tests
 * without a server. Unknown flags, duplicate flags and missing flag values are rejected
 * instead of being silently interpreted as dimension ids.
 */
final class NaturalObservationArgs {
    record Parsed(LinkedHashSet<ResourceLocation> dimensions, ResourceLocation biome, ResourceLocation entity) {}

    static Parsed parse(String tail) {
        var dimensions = new LinkedHashSet<ResourceLocation>();
        ResourceLocation biome = null;
        ResourceLocation entity = null;
        if (tail != null && !tail.trim().isEmpty()) {
            var tokens = tail.trim().split("\\s+");
            for (int i = 0; i < tokens.length; i++) {
                var token = tokens[i];
                switch (token) {
                    case "--biome" -> {
                        if (biome != null) throw new IllegalArgumentException("--biome 只能出现一次");
                        if (i + 1 >= tokens.length || tokens[i + 1].startsWith("--")) throw new IllegalArgumentException("--biome 需要群系 ID");
                        biome = ResourceLocation.parse(tokens[++i]);
                    }
                    case "--entity" -> {
                        if (entity != null) throw new IllegalArgumentException("--entity 只能出现一次");
                        if (i + 1 >= tokens.length || tokens[i + 1].startsWith("--")) throw new IllegalArgumentException("--entity 需要实体 ID");
                        entity = ResourceLocation.parse(tokens[++i]);
                    }
                    default -> {
                        if (token.startsWith("--")) throw new IllegalArgumentException("未知参数 " + token);
                        dimensions.add(ResourceLocation.parse(token));
                    }
                }
            }
        }
        return new Parsed(dimensions, biome, entity);
    }
}
