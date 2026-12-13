package dev.expedition.bridge.portal;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.*;
import static org.junit.jupiter.api.Assertions.*;

/** The mechanic runtime must stay hooked to the hurt and attack events the decisions rely on. */
class MechanicEventsContractTest {
    @Test void subscribesToHurtAndAttackEventsOnTheForgeBus() throws Exception {
        var node=new ClassNode();
        try(var in=MechanicEvents.class.getResourceAsStream("MechanicEvents.class")) {
            new ClassReader(java.util.Objects.requireNonNull(in)).accept(node,0);
        }
        boolean hurt=false,attack=false,stopped=false;
        for(var method:node.methods) {
            if(method.visibleAnnotations==null)continue;
            for(var annotation:method.visibleAnnotations) {
                String desc=annotation.desc;
                if(desc.endsWith("/SubscribeEvent;")) {
                    if(method.name.equals("hurt"))hurt=true;
                    if(method.name.equals("attackWarning"))attack=true;
                    if(method.name.equals("stopped"))stopped=true;
                }
            }
        }
        assertTrue(hurt,"LivingHurtEvent subscription is the armor/guard/frenzy/strong entry point");
        assertTrue(attack,"LivingAttackEvent subscription is the strong pre-attack warning");
        assertTrue(stopped,"server stop must clear the sound cooldowns");
    }
}
