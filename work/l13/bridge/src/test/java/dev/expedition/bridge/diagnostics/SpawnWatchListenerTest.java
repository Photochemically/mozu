package dev.expedition.bridge.diagnostics;

import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.eventbus.ClassLoaderFactory;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class SpawnWatchListenerTest {
    private static class First {
        public static class Events { public void joining(EntityJoinLevelEvent event) {} }
    }
    private static class Second {
        public static class Events { public void joining(EntityJoinLevelEvent event) {} }
    }

    @Test void oldNestedNamesReproduceTheActualForgeCollision() throws Exception {
        var factory = new ClassLoaderFactory();
        var a = First.Events.class.getMethod("joining", EntityJoinLevelEvent.class);
        var b = Second.Events.class.getMethod("joining", EntityJoinLevelEvent.class);
        assertNotEquals(a.getDeclaringClass(), b.getDeclaringClass());
        assertEquals(factory.getUniqueName(a), factory.getUniqueName(b));
        assertTrue(factory.getUniqueName(a).endsWith(".__Events_joining_EntityJoinLevelEvent"));
    }

    @Test void forgeCanCreateAndInvokeAllInactiveWatchers() throws Exception {
        var factory = new ClassLoaderFactory();
        var wrappers = new HashMap<String, Method>();
        for (Object owner : List.of(new PocketSpawnWatch.PocketSpawnEvents(),
                                   new DimensionSpawnWatch.DimensionSpawnEvents(),new CageWatch.CageSpawnEvents())) {
            for (var method : owner.getClass().getDeclaredMethods()) {
                if (!method.isAnnotationPresent(SubscribeEvent.class)) continue;
                var name = factory.getUniqueName(method);
                assertNull(wrappers.putIfAbsent(name, method), () -> "Forge wrapper collision at " + method);
                // Exercise the generated receiver cast without a running game. With all
                // windows closed, the handler must short-circuit before reading the event.
                factory.create(method, owner).invoke(null);
            }
        }
        var counts = wrappers.values().stream().collect(Collectors.groupingBy(Method::getName, Collectors.counting()));
        for (var handler : Set.of("joining", "position", "reload", "stopped", "tick"))
            assertEquals("position".equals(handler)?2L:3L, counts.get(handler), handler);
        assertEquals(2L, counts.get("placement"));
    }
}
