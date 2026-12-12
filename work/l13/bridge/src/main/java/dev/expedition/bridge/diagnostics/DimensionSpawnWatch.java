package dev.expedition.bridge.diagnostics;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonNull;
import dev.expedition.bridge.ExpeditionBridge;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.LevelAccessor;
import net.minecraftforge.event.OnDatapackSyncEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.living.MobSpawnEvent;
import net.minecraftforge.event.level.LevelEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static dev.expedition.bridge.diagnostics.PocketSpawnTrace.Outcome;
import static dev.expedition.bridge.diagnostics.PocketSpawnTrace.Roster;

/**
 * One opt-in natural-spawn observation window across explicit dimensions (default the Nether
 * and the End). Reuses the pocket watch's per-attempt pipeline and outcome taxonomy, and adds
 * the pre-selection surface: category attempts, candidate-list snapshots with their actual
 * weights, selection events and empty rolls.
 *
 * <p>The window is always inactive unless started by a level-4 operator in an explicitly
 * marked development world. Every hook exits on one null check when no window is active, and
 * no listener ever mutates an event result or a spawn list, so observed runs behave exactly
 * like unobserved runs.</p>
 */
public final class DimensionSpawnWatch {
    private static DimensionSpawnWatch window;

    static final List<ResourceLocation> DEFAULT_DIMENSIONS = List.of(
            ResourceLocation.parse("minecraft:the_nether"), ResourceLocation.parse("minecraft:the_end"));

    record Scope(Set<ResourceLocation> dimensions, ResourceLocation biome, ResourceLocation entity) {
        boolean includes(ResourceLocation dimension, ResourceLocation biomeId, ResourceLocation entityId) {
            if (!dimensions.contains(dimension)) return false;
            if (biome != null && !biome.equals(biomeId)) return false;
            if (entity != null && !entity.equals(entityId)) return false;
            return true;
        }

        boolean includesDimensionBiome(ResourceLocation dimension, ResourceLocation biomeId) {
            if (!dimensions.contains(dimension)) return false;
            return biome == null || biome.equals(biomeId);
        }
    }

    private final MinecraftServer server;
    private final Scope scope;
    private final DimensionSpawnTrace trace = new DimensionSpawnTrace();
    private final DimensionSpawnTrace.ObservationDedupe listDedupe = new DimensionSpawnTrace.ObservationDedupe();
    private final long startTick;
    private Long endTick;
    private String stopReason;
    private Attempt current;
    private long attemptNumber;

    private static final class Attempt {
        final BlockPos pos;
        final String dimension;
        final String biome;
        final String category;
        final String entity;
        final JsonObject evidence = new JsonObject();
        MobSpawnEvent.SpawnPlacementCheck placement;
        MobSpawnEvent.PositionCheck position;
        EntityJoinLevelEvent join;
        Mob mob;
        boolean passedType, passedPosition;

        Attempt(BlockPos pos, long number, long tick, String dimension, String biome,
                String category, String entity, int brightness, boolean skyAbove) {
            this.pos = pos.immutable();
            this.dimension = dimension;
            this.biome = biome;
            this.category = category;
            this.entity = entity;
            evidence.addProperty("attempt", number);
            evidence.addProperty("tick", tick);
            evidence.addProperty("dimension", dimension);
            evidence.addProperty("biome", biome);
            evidence.addProperty("category", category);
            evidence.addProperty("entity", entity);
            evidence.addProperty("source", MobSpawnType.NATURAL.name());
            evidence.addProperty("x", pos.getX());
            evidence.addProperty("y", pos.getY());
            evidence.addProperty("z", pos.getZ());
            evidence.addProperty("maxLocalRawBrightness", brightness);
            evidence.addProperty("canSeeSkyAbove", skyAbove);
        }
    }

    private DimensionSpawnWatch(MinecraftServer server, Scope scope) {
        this.server = server;
        this.scope = scope;
        this.startTick = server.getTickCount();
    }

    // ---- command surface ------------------------------------------------------

    static String start(MinecraftServer server, Set<ResourceLocation> dimensions,
                        ResourceLocation biome, ResourceLocation entity) {
        if (window != null && window.endTick == null)
            throw new IllegalStateException("已有进行中的自然刷怪观察窗口，请先 stop 或 export");
        var dims = dimensions.isEmpty() ? DEFAULT_DIMENSIONS : List.copyOf(dimensions);
        for (var dim : dims) {
            if (server.getLevel(net.minecraft.resources.ResourceKey.create(Registries.DIMENSION, dim)) == null)
                throw new IllegalArgumentException("维度未加载：" + dim);
        }
        if (biome != null && !server.registryAccess().registryOrThrow(Registries.BIOME).containsKey(biome))
            throw new IllegalArgumentException("未注册群系 " + biome);
        if (entity != null && !BuiltInRegistries.ENTITY_TYPE.containsKey(entity))
            throw new IllegalArgumentException("未注册实体 " + entity);
        window = new DimensionSpawnWatch(server, new Scope(Set.copyOf(dims), biome, entity));
        return "自然刷怪观察已开始：维度 " + dims + (biome == null ? "" : "，群系 " + biome)
                + (entity == null ? "" : "，实体 " + entity) + "。停止用 /expedition test natural stop，导出用 export。";
    }

    static String stop(MinecraftServer server) {
        var w = window;
        if (w == null || w.server != server) throw new IllegalStateException("没有进行中的自然刷怪观察窗口");
        w.close("command");
        return "观察已结束，可用 /expedition test natural export 导出。";
    }

    static com.google.gson.JsonElement status(MinecraftServer server) {
        var w = window;
        if (w == null || w.server != server) return JsonNull.INSTANCE;
        var json = new JsonObject();
        json.addProperty("active", w.endTick == null);
        json.addProperty("startServerTick", w.startTick);
        json.addProperty("throughServerTick", w.endTick == null ? server.getTickCount() : w.endTick);
        if (w.stopReason != null) json.addProperty("stopReason", w.stopReason);
        else json.add("stopReason", JsonNull.INSTANCE);
        json.addProperty("pendingAttempt", w.current != null);
        var scope = new JsonObject();
        var dims = new JsonArray();
        w.scope.dimensions().stream().sorted().forEach(d -> dims.add(d.toString()));
        scope.add("dimensions", dims);
        if (w.scope.biome() == null) scope.add("biome", JsonNull.INSTANCE);
        else scope.addProperty("biome", w.scope.biome().toString());
        if (w.scope.entity() == null) scope.add("entity", JsonNull.INSTANCE);
        else scope.addProperty("entity", w.scope.entity().toString());
        json.add("scope", scope);
        var totals = w.trace.snapshot().getAsJsonArray("entities");
        long typeChecks = 0, spawned = 0;
        for (var element : totals) {
            var row = element.getAsJsonObject();
            typeChecks += row.get("typeChecks").getAsLong();
            spawned += row.getAsJsonObject("outcomes").get("SPAWNED").getAsLong();
        }
        json.addProperty("totalTypeChecks", typeChecks);
        json.addProperty("totalSpawned", spawned);
        return json;
    }

    /** Writes the full report next to the other expedition_reports artifacts. */
    static Path export(MinecraftServer server) throws Exception {
        var w = window;
        if (w == null || w.server != server) throw new IllegalStateException("没有进行中的自然刷怪观察窗口");
        var report = w.snapshot(server);
        var dir = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("expedition_reports");
        Files.createDirectories(dir);
        var target = dir.resolve("natural-spawn-" + UUID.randomUUID() + ".json");
        var temp = Files.createTempFile(dir, ".natural-spawn-", ".tmp");
        try {
            Files.writeString(temp, new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(report),
                    StandardCharsets.UTF_8);
            try { Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException unavailable) { Files.move(temp, target); }
        } finally { Files.deleteIfExists(temp); }
        return target;
    }

    // ---- mixin / event callbacks ----------------------------------------------

    private boolean accepting(ServerLevel level) {
        return endTick == null && level.getServer() == server && server.isSameThread();
    }

    private static ResourceLocation biomeAt(ServerLevel level, BlockPos pos) {
        return level.getBiome(pos).unwrapKey().map(key -> key.location()).orElse(null);
    }

    private static ResourceLocation entityId(EntityType<?> type) {
        return BuiltInRegistries.ENTITY_TYPE.getKey(type);
    }

    private boolean matchesAttempt(ServerLevel level, EntityType<?> type, BlockPos pos) {
        var w = window;
        if (w == null || !w.accepting(level)) return false;
        return w.current != null && w.current.pos.equals(pos)
                && w.current.entity.equals(entityId(type).toString());
    }

    public static void categoryAttempt(ServerLevel level, net.minecraft.world.entity.MobCategory category, BlockPos pos) {
        var w = window;
        if (w == null || !w.accepting(level)) return;
        var dim = level.dimension().location();
        var biome = biomeAt(level, pos);
        if (biome == null || !w.scope.includesDimensionBiome(dim, biome)) return;
        w.trace.categoryAttempt(dim.toString(), biome.toString(), category.getName());
    }

    public static void selection(ServerLevel level, net.minecraft.world.entity.MobCategory category, BlockPos pos,
                                 Optional<net.minecraft.world.level.biome.MobSpawnSettings.SpawnerData> selected) {
        var w = window;
        if (w == null || !w.accepting(level)) return;
        var dim = level.dimension().location();
        var biome = biomeAt(level, pos);
        if (biome == null || !w.scope.includesDimensionBiome(dim, biome)) return;
        if (selected.isEmpty()) {
            if (w.scope.entity() == null) w.trace.emptySelection(dim.toString(), biome.toString(), category.getName());
            return;
        }
        var data = selected.get();
        var id = entityId(data.type);
        if (!w.scope.includes(dim, biome, id)) return;
        w.trace.selected(dim.toString(), biome.toString(), id.toString(), category.getName(),
                data.getWeight().asInt(), data.minCount, data.maxCount);
    }

    public static void candidate(ServerLevel level, EntityType<?> type, BlockPos pos) {
        var w = window;
        if (w == null || !w.accepting(level)) return;
        var dim = level.dimension().location();
        var biome = biomeAt(level, pos);
        var id = entityId(type);
        if (biome == null || !w.scope.includes(dim, biome, id)) return;
        w.finishPending();
        w.current = new Attempt(pos, ++w.attemptNumber, level.getGameTime(), dim.toString(), biome.toString(),
                type.getCategory().getName(), id.toString(),
                level.getMaxLocalRawBrightness(pos), level.canSeeSkyFromBelowWater(pos.above()));
        w.trace.typeCheck(dim.toString(), biome.toString(), id.toString(), type.getCategory().getName());
    }

    /** SpawnPlacementCheck carries the entity's own placement-predicate result as its default. */
    public static void placement(MobSpawnEvent.SpawnPlacementCheck event) {
        var w = window;
        if (w == null) return;
        var level = event.getLevel().getLevel();
        if (!w.accepting(level)) return;
        var a = w.current;
        if (a == null || a.passedType || !a.pos.equals(event.getPos()) || !a.entity.equals(entityId(event.getEntityType()).toString()))
            return;
        a.placement = event;
        a.evidence.addProperty("placementDefault", event.getDefaultResult());
        a.evidence.addProperty("placementSpawnType", event.getSpawnType().name());
        a.evidence.addProperty("roster", Roster.UNCONFIGURED.name());
    }

    public static void typeResult(ServerLevel level, EntityType<?> type, BlockPos pos, boolean passed) {
        var w = window;
        if (w == null || !w.matchesAttempt(level, type, pos)) return;
        var a = w.current;
        var event = a.placement;
        String vote = event == null ? "UNREACHED" : event.getResult().name();
        a.evidence.addProperty("finalPlacementVote", vote);
        if (passed) a.passedType = true;
        else w.finish(PocketSpawnTrace.failedTypeCheck(event != null,
                event != null && event.getDefaultResult(), vote, Roster.UNCONFIGURED));
    }

    public static void checkingMob(ServerLevel level, Mob mob, double distanceToPlayerSquared) {
        var w = window;
        if (w == null || !w.accepting(level)) return;
        var a = w.current;
        if (a != null && a.passedType && a.mob == null && a.pos.equals(mob.blockPosition())
                && a.entity.equals(entityId(mob.getType()).toString())) {
            a.mob = mob;
            a.evidence.addProperty("uuid", mob.getUUID().toString());
            a.evidence.addProperty("distanceToPlayerSquared", distanceToPlayerSquared);
        }
    }

    public static void positionResult(ServerLevel level, Mob mob, boolean passed) {
        var w = window;
        if (w == null || !w.accepting(level) || w.current == null || w.current.mob != mob) return;
        var a = w.current;
        String vote = a.position == null ? "UNREACHED" : a.position.getResult().name();
        a.evidence.addProperty("finalPositionVote", vote);
        if (passed) a.passedPosition = true;
        else w.finish("DENY".equals(vote) ? Outcome.OTHER_POSITION_DENIAL : Outcome.POSITION_RULES);
    }

    /** ServerLevel.addEntity returns after the entity manager accepts/rejects this exact object. */
    public static void addition(ServerLevel level, Entity entity, boolean added) {
        var w = window;
        if (w == null || !w.accepting(level) || w.current == null || w.current.mob != entity || !w.current.passedPosition)
            return;
        var a = w.current;
        if (added) w.finish(a.pos.equals(entity.blockPosition()) ? Outcome.SPAWNED : Outcome.ADDED_OUTSIDE);
        else if (a.join != null && a.join.isCanceled()) w.finish(Outcome.JOIN_CANCELLED);
        else w.finish(a.mob.isSpawnCancelled() ? Outcome.FINALIZE_CANCELLED : Outcome.ADD_FAILED);
    }

    private void finish(Outcome outcome) {
        trace.finish(current.dimension, current.biome, current.entity, current.category,
                outcome, current.evidence, outcome == Outcome.SPAWNED ? current.mob.getUUID() : null);
        current = null;
    }

    private void finishPending() {
        if (current == null) return;
        if (current.mob != null && current.mob.isSpawnCancelled()) finish(Outcome.FINALIZE_CANCELLED);
        else finish(current.passedType && current.mob == null ? Outcome.BEFORE_POSITION : Outcome.ADD_UNCONFIRMED);
    }

    private void close(String reason) {
        if (endTick != null) return;
        finishPending();
        stopReason = reason;
        endTick = (long) server.getTickCount();
    }

    private JsonObject snapshot(MinecraftServer server) {
        var json = trace.snapshot();
        json.addProperty("reportSchema", 1);
        json.addProperty("active", endTick == null);
        json.addProperty("startServerTick", startTick);
        json.addProperty("throughServerTick", endTick == null ? server.getTickCount() : endTick);
        if (stopReason != null) json.addProperty("stopReason", stopReason);
        else json.add("stopReason", JsonNull.INSTANCE);
        json.addProperty("pendingAttempt", current != null);
        json.addProperty("capturedAtUtc", java.time.Instant.now().toString());
        var scope = new JsonObject();
        var dims = new JsonArray();
        this.scope.dimensions().stream().sorted().forEach(d -> dims.add(d.toString()));
        scope.add("dimensions", dims);
        scope.add("biome", this.scope.biome() == null ? JsonNull.INSTANCE : new com.google.gson.JsonPrimitive(this.scope.biome().toString()));
        scope.add("entity", this.scope.entity() == null ? JsonNull.INSTANCE : new com.google.gson.JsonPrimitive(this.scope.entity().toString()));
        json.add("scope", scope);
        var limitations = new JsonArray();
        limitations.add("Selection gap counts attempts that died before the candidate-list roll; the vanilla position search, "
                + "local energy budget, mob cap, absent player, distance and natural-spawning rules are not separable without deeper hooks");
        limitations.add("candidateLists count distinct (tick, position, category) list lookups; mobsAt runs twice per selection and once for "
                + "chunk-generation structure spawns, deduplicated per tick+position+category; a capped dedupe may rarely drop a distinct list");
        limitations.add("list snapshots and weights are the table at observation time; they are not spawn probabilities");
        limitations.add("POSITION_RULES covers the despawn-distance and obstruction fallbacks that run after the position event vote; "
                + "OTHER_PLACEMENT_DENIAL / OTHER_POSITION_DENIAL cannot attribute the denying listener");
        limitations.add("With an --entity filter, list/selection/outcome stats cover only that entity and empty rolls are not counted, "
                + "so selectionGap is an upper bound for the gap before the filtered entity could be chosen");
        limitations.add("nonNaturalPositionChecks counts position checks with other spawn reasons (spawners, structures, raids, "
                + "conversions, commands) seen in watched dimensions; only NATURAL attempts receive per-attempt evidence");
        limitations.add("Light is sampled once at the type-check hook; the entity predicate runs on the same tick and position but "
                + "its exact reads are not observed");
        json.add("limitations", limitations);
        return json;
    }

    public static final class Events {
        @SubscribeEvent public void potentialSpawns(LevelEvent.PotentialSpawns event) {
            var w = window;
            if (w == null) return;
            if (!(event.getLevel() instanceof ServerLevel level) || !w.accepting(level)) return;
            var dim = level.dimension().location();
            var pos = event.getPos();
            var biome = biomeAt(level, pos);
            if (biome == null || !w.scope.includesDimensionBiome(dim, biome)) return;
            var category = event.getMobCategory().getName();
            var entries = new java.util.ArrayList<DimensionSpawnTrace.ListEntry>();
            var signature = new StringBuilder();
            var sorted = event.getSpawnerDataList().stream()
                    .sorted(Comparator.comparing(d -> entityId(d.type).toString())).toList();
            for (var data : sorted) {
                var id = entityId(data.type).toString();
                entries.add(new DimensionSpawnTrace.ListEntry(id, data.getWeight().asInt(), data.minCount, data.maxCount));
                if (signature.length() > 0) signature.append(';');
                signature.append(id).append(':').append(data.getWeight().asInt());
            }
            String key = dim + "|" + pos.getX() + "," + pos.getY() + "," + pos.getZ() + "|" + category;
            if (!w.listDedupe.mark(level.getGameTime(), key)) return;
            w.trace.listSnapshot(dim.toString(), biome.toString(), category, entries, signature.toString());
        }

        @SubscribeEvent public void placement(MobSpawnEvent.SpawnPlacementCheck event) {
            DimensionSpawnWatch.placement(event);
        }

        @SubscribeEvent public void position(MobSpawnEvent.PositionCheck event) {
            var w = window;
            if (w == null) return;
            var level = event.getLevel().getLevel();
            if (!w.accepting(level)) return;
            var dim = level.dimension().location();
            if (!w.scope.dimensions().contains(dim)) return;
            if (event.getSpawnType() == MobSpawnType.NATURAL) {
                if (w.current != null && w.current.mob == event.getEntity()) w.current.position = event;
            } else {
                w.trace.nonNaturalPosition(dim.toString(), entityId(event.getEntity().getType()).toString(),
                        event.getSpawnType().name());
            }
        }

        @SubscribeEvent(priority = EventPriority.LOWEST, receiveCanceled = true)
        public void joining(EntityJoinLevelEvent event) {
            var w = window;
            if (w == null || w.current == null || w.current.mob != event.getEntity()) return;
            if (event.getLevel() instanceof ServerLevel level && level.getServer() == w.server)
                w.current.join = event;
        }

        @SubscribeEvent public void tick(TickEvent.ServerTickEvent event) {
            if (window != null && event.phase == TickEvent.Phase.END) window.finishPending();
        }

        @SubscribeEvent public void reload(OnDatapackSyncEvent event) {
            if (window != null && event.getPlayer() == null && event.getPlayerList().getServer() == window.server)
                window.close("datapack_reload");
        }

        @SubscribeEvent public void stopped(ServerStoppedEvent event) {
            if (window != null && window.server == event.getServer()) window = null;
        }
    }
}
