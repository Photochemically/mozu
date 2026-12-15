package dev.expedition.bridge.content.wda;

import java.io.*;
import java.util.*;
import java.util.jar.JarFile;
import net.minecraft.nbt.*;
import org.junit.jupiter.api.Assumptions;
import static org.junit.jupiter.api.Assertions.*;

final class BicTestSource {
    static JarFile source() throws IOException {
        String file=System.getenv("MOZU_BIC_JAR");
        Assumptions.assumeTrue(file!=null && !file.isBlank(),"Requires pinned local BiC jar");
        return new JarFile(file);
    }

    static byte[] checked(JarFile jar,String path,String sha) throws IOException {
        try(var stream=jar.getInputStream(jar.getJarEntry("data/"+path))) {
            var data=stream.readAllBytes();
            assertTrue(BicResources.matches(data,sha),path);
            assertFalse(BicResources.matches(Arrays.copyOf(data,data.length-1),sha));
            return data;
        }
    }

    static List<Integer> ints(CompoundTag tag,String key) {
        var list=tag.getList(key,Tag.TAG_INT);
        return List.of(list.getInt(0),list.getInt(1),list.getInt(2));
    }
}
