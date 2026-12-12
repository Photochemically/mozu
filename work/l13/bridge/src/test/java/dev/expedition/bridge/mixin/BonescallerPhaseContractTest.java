package dev.expedition.bridge.mixin;

import com.google.gson.JsonParser;
import java.nio.file.*;
import java.util.*;
import java.util.jar.JarFile;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.*;
import static org.junit.jupiter.api.Assertions.*;

class BonescallerPhaseContractTest {
    private static final String TARGET="net.mcreator.borninchaosv.procedures.SupremeBonecallerPriObnovlieniiTaktaSushchnostiProcedure";
    private static final String ARGS="(Lnet/minecraft/world/level/LevelAccessor;DDDLnet/minecraft/world/entity/Entity;";
    private static final String METHOD="execute"+ARGS+")V";

    @Test void optionalHookAndBoundariesMatchThePinnedProcedure() throws Exception {
        var config=JsonParser.parseString(Files.readString(Path.of("src/main/resources/expedition_bridge.mixins.json"))).getAsJsonObject();
        assertTrue(config.getAsJsonArray("mixins").asList().stream().anyMatch(s->s.getAsString().equals("BonescallerPhaseMixin")));
        var hook=new ClassNode();
        try(var in=getClass().getResourceAsStream("/dev/expedition/bridge/mixin/BonescallerPhaseMixin.class")) {
            new ClassReader(Objects.requireNonNull(in)).accept(hook,0);
        }
        var mixin=hook.invisibleAnnotations.stream().filter(a->a.desc.endsWith("/Mixin;")).findFirst().orElseThrow();
        assertTrue(mixin.values.toString().contains(TARGET));
        assertTrue(hook.invisibleAnnotations.stream().anyMatch(a->a.desc.endsWith("/Pseudo;")));
        var callback=hook.methods.stream().filter(m->m.name.equals("expedition$transition")).findFirst().orElseThrow();
        assertEquals(ARGS+"Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V",callback.desc);
        var inject=callback.visibleAnnotations.stream().filter(a->a.desc.endsWith("/Inject;")).findFirst().orElseThrow();
        assertTrue(inject.values.toString().contains(METHOD));
        assertEquals(Boolean.TRUE,inject.values.get(inject.values.indexOf("cancellable")+1));
        // Optional local bytecode check, without putting third-party jars in the repository or loading the game.
        String file=System.getenv("MOZU_BIC_JAR");
        if(file==null || file.isBlank())return;
        try(var jar=new JarFile(file)) {
            var node=new ClassNode();
            try(var stream=jar.getInputStream(jar.getJarEntry(TARGET.replace('.','/')+".class"))) {
                new ClassReader(stream).accept(node,0);
            }
            var method=node.methods.stream().filter(m->(m.name+m.desc).equals(METHOD)).findFirst().orElseThrow();
            boolean stage=false,discard=false,threshold=false;
            for(var i:method.instructions) {
                if(i instanceof FieldInsnNode f && f.name.equals("SUPREME_BONESCALLER_STAGE_2"))stage=true;
                if(i instanceof MethodInsnNode m && m.name.equals("m_146870_"))discard=true;
                if(i instanceof LdcInsnNode c && Float.valueOf(15).equals(c.cst))threshold=true;
            }
            assertTrue(stage && discard && threshold,"Re-audit phase transition on BiC upgrade");
        }
    }
}
