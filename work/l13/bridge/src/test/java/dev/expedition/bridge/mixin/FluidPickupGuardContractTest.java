package dev.expedition.bridge.mixin;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import java.nio.file.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the fluid-pickup bypass surface: the FluidUtil entry point, the FillBucketEvent
 * player path and the exact hook signatures, without bootstrapping a Minecraft world.
 */
class FluidPickupGuardContractTest {
    private ClassNode read(String owner) throws Exception {
        var n=new ClassNode();
        try(var in=Objects.requireNonNull(getClass().getClassLoader().getResourceAsStream(owner+".class"),owner)) {
            new ClassReader(in).accept(n,ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
        }
        return n;
    }

    @Test void pinnedFluidUtilPickupSignatureAndFailureConstant() throws Exception {
        String descriptor="(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/entity/player/Player;" +
                "Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)" +
                "Lnet/minecraftforge/fluids/FluidActionResult;";
        var util=read("net/minecraftforge/fluids/FluidUtil");
        assertEquals(1,util.methods.stream().filter(m->m.name.equals("tryPickUpFluid")&&m.desc.equals(descriptor)).count(),
                "FluidUtil.tryPickUpFluid(ItemStack,Player,Level,BlockPos,Direction) must exist");
        var action=read("net/minecraftforge/fluids/FluidActionResult");
        assertTrue(action.fields.stream().anyMatch(f->f.name.equals("FAILURE")&&f.desc.equals("Lnet/minecraftforge/fluids/FluidActionResult;")),
                "FluidActionResult.FAILURE constant must exist");
    }

    @Test void pinnedMixinHookAndRegistration() throws Exception {
        var mixin=read("dev/expedition/bridge/mixin/FluidPickupGuardMixin");
        var hook=mixin.methods.stream().filter(m->m.name.equals("expedition$refuseProtectedPickup")).findFirst().orElseThrow();
        var inject=hook.visibleAnnotations.stream().filter(a->a.desc.endsWith("/Inject;")).findFirst().orElseThrow();
        var values=new HashMap<String,Object>();
        for(int i=0;i<inject.values.size();i+=2)values.put((String)inject.values.get(i),inject.values.get(i+1));
        Object method=values.get("method");
        assertEquals(List.of("tryPickUpFluid"),method instanceof List<?>?method:List.of(method),
                "Forge classes keep dev names in production; single method name must be pinned");
        assertEquals(1,values.get("require"));
        assertEquals(1,values.get("allow"));
        assertEquals(Boolean.FALSE,values.get("remap"));
        var config=com.google.gson.JsonParser.parseString(Files.readString(Path.of("src/main/resources/expedition_bridge.mixins.json"))).getAsJsonObject().getAsJsonArray("mixins");
        assertEquals(1,config.asList().stream().filter(e->e.getAsString().equals("FluidPickupGuardMixin")).count());
    }

    @Test void pinnedBucketEventSurfaceAndSubscribedGuard() throws Exception {
        var bucket=read("net/minecraftforge/event/entity/player/FillBucketEvent");
        assertTrue(bucket.visibleAnnotations.stream().anyMatch(a->a.desc.equals("Lnet/minecraftforge/eventbus/api/Cancelable;")),
                "FillBucketEvent must stay cancelable");
        assertTrue(bucket.methods.stream().anyMatch(m->m.name.equals("getLevel")&&m.desc.equals("()Lnet/minecraft/world/level/Level;")));
        assertTrue(bucket.methods.stream().anyMatch(m->m.name.equals("getTarget")&&m.desc.equals("()Lnet/minecraft/world/phys/HitResult;")));
        var listener=read("dev/expedition/bridge/portal/ManagedDoorProtection");
        var handlers=listener.methods.stream().filter(m->m.desc.equals("(Lnet/minecraftforge/event/entity/player/FillBucketEvent;)V")).toList();
        assertEquals(1,handlers.size(),"bucket guard must be subscribed once");
        assertTrue(handlers.get(0).visibleAnnotations.stream().anyMatch(a->a.desc.equals("Lnet/minecraftforge/eventbus/api/SubscribeEvent;")));
        boolean readsBlockPos=false;
        for(var insn:handlers.get(0).instructions)
            if(insn instanceof MethodInsnNode call&&call.owner.equals("net/minecraft/world/phys/BlockHitResult")&&call.name.equals("getBlockPos"))
                readsBlockPos=true;
        assertTrue(readsBlockPos,"bucket guard must resolve the hit position through BlockHitResult.getBlockPos()");
    }
}
