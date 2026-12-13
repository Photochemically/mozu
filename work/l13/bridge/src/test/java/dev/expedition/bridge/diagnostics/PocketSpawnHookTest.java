package dev.expedition.bridge.diagnostics;

import com.google.gson.JsonParser;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.*;
import static org.junit.jupiter.api.Assertions.*;

/** Check the pinned Forge bytecode, including the targets resolved in a reobfuscated runtime. */
class PocketSpawnHookTest {
    private static ClassNode read(String name) throws Exception {
        var node = new ClassNode();
        try (var input = Objects.requireNonNull(PocketSpawnHookTest.class.getResourceAsStream("/" + name + ".class"))) {
            new ClassReader(input).accept(node, 0);
        }
        return node;
    }

    @Test void observationHooksBindToRealMethodsInBothNamespaces() throws Exception {
        var config = JsonParser.parseString(Files.readString(Path.of("src/main/resources/expedition_bridge.mixins.json")))
                .getAsJsonObject().getAsJsonArray("mixins").asList();
        var mappings = Files.readAllLines(Path.of("build/createMcpToSrg/output.tsrg"));
        for (var pair : Map.of("NaturalSpawnObservationMixin", "net/minecraft/world/level/NaturalSpawner",
                "SpawnAdditionObservationMixin", "net/minecraft/server/level/ServerLevel").entrySet()) {
            assertTrue(config.stream().anyMatch(value -> value.getAsString().equals(pair.getKey())));
            var target = read(pair.getValue());
            var hook = read("dev/expedition/bridge/mixin/" + pair.getKey());
            for (var method : hook.methods) {
                if (!method.name.startsWith("expedition$")) continue;
                var inject = method.visibleAnnotations.stream().filter(a -> a.desc.endsWith("/Inject;")).findFirst().orElseThrow();
                int key = inject.values.indexOf("method");
                var names = (List<?>) inject.values.get(key+1);
                String mcp = names.get(0).toString().split("\\(")[0];
                String srg = names.get(1).toString().split("\\(")[0];
                var candidates = target.methods.stream().filter(m -> m.name.equals(mcp)
                        && (!names.get(0).toString().contains("(") || names.get(0).toString().equals(m.name + m.desc))).toList();
                assertEquals(1, candidates.size(), method.name + " must identify exactly one overload");
                var real = candidates.get(0);
                if (names.get(0).toString().contains("(")) assertEquals(srg + real.desc, names.get(1).toString());
                String args = real.desc.substring(0, real.desc.indexOf(')'));
                String callback = real.desc.endsWith(")V")
                        ? "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;"
                        : "Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable;";
                assertEquals(args + callback + ")V", method.desc);
                assertTrue(mappings.contains("\t" + mcp + " " + real.desc + " " + srg));
            }
        }
    }

    @Test void pinnedServerAdditionReturnsAfterEntityManagerAndAddedCallback() throws Exception {
        var method = read("net/minecraft/server/level/ServerLevel").methods.stream()
                .filter(m -> m.name.equals("addEntity") && m.desc.equals("(Lnet/minecraft/world/entity/Entity;)Z")).findFirst().orElseThrow();
        var calls = new ArrayList<String>();
        for (var insn : method.instructions) if (insn instanceof MethodInsnNode call) calls.add(call.name);
        var hook=read("dev/expedition/bridge/mixin/SpawnAdditionObservationMixin").methods.stream()
                .filter(m->m.name.equals("expedition$added")).findFirst().orElseThrow();
        var callsInHook=new ArrayList<String>();
        for(var insn:hook.instructions)if(insn instanceof MethodInsnNode m)callsInHook.add(m.name);
        assertTrue(callsInHook.contains("summonAdded"));
        assertEquals("getReturnValueZ",callsInHook.get(callsInHook.indexOf("summonAdded")-1));
        assertTrue(calls.contains("addNewEntity"));
        assertTrue(calls.indexOf("onAddedToWorld") > calls.indexOf("addNewEntity"));
    }

    @Test void controlsChangeOnlyTierTwoRosterAndShareOneBiomeInjection() throws Exception {
        var root = Path.of("../test-packs");
        var settings = Path.of("data/expedition_bridge/expedition_dungeons/settings.json");
        var allow = JsonParser.parseString(Files.readString(root.resolve("pocket-creeper-control").resolve(settings))).getAsJsonObject();
        var deny = JsonParser.parseString(Files.readString(root.resolve("pocket-creeper-deny").resolve(settings))).getAsJsonObject();
        var roster = allow.remove("respawn_roster").getAsJsonObject().getAsJsonObject("pocket_by_tier");
        var empty = deny.remove("respawn_roster").getAsJsonObject().getAsJsonObject("pocket_by_tier");
        assertEquals(Set.of("2"), roster.keySet());
        assertEquals(List.of("minecraft:creeper"), roster.getAsJsonArray("2").asList().stream().map(e -> e.getAsString()).toList());
        assertEquals(Set.of("2"), empty.keySet());
        assertTrue(empty.getAsJsonArray("2").isEmpty());
        assertEquals(allow, deny);
        assertFalse(allow.get("enabled").getAsBoolean());
        var modifier = Path.of("data/expedition_test/forge/biome_modifier/pocket_creeper.json");
        var injection = JsonParser.parseString(Files.readString(root.resolve("pocket-creeper-control").resolve(modifier))).getAsJsonObject();
        assertEquals("forge:add_spawns", injection.get("type").getAsString());
        assertEquals("dimdoors:dangerous_black_void", injection.get("biomes").getAsString());
        assertEquals("minecraft:creeper", injection.getAsJsonObject("spawners").get("type").getAsString());
        assertFalse(Files.exists(root.resolve("pocket-creeper-deny").resolve(modifier)));
    }
}
