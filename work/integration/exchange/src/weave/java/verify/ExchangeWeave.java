package verify;

import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.analysis.*;
import org.spongepowered.asm.launch.MixinBootstrap;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.transformer.IMixinTransformerFactory;
import org.spongepowered.asm.service.MixinService;

/** Reuse the project's standalone bytecode service. No class under test is initialized. */
public final class ExchangeWeave extends P2Weave {
    public static void main(String[] args) throws Exception {
        MixinBootstrap.init();
        var provider=(ExchangeWeave)MixinService.getService();
        var transition=MixinEnvironment.class.getDeclaredMethod("gotoPhase",MixinEnvironment.Phase.class);
        transition.setAccessible(true);
        transition.invoke(null,MixinEnvironment.Phase.DEFAULT);
        var env=MixinEnvironment.getCurrentEnvironment();
        env.setSide(MixinEnvironment.Side.SERVER);
        var tx=provider.getInternal(IMixinTransformerFactory.class).createTransformer();
        Mixins.addConfiguration("expedition_exchange.mixins.json");
        for(String suffix:new String[]{"GearPartSwapRecipe","ModKitRemovePartRecipe",
                "smithing.CoatingSmithingRecipe","smithing.UpgradeSmithingRecipe","ArcRecyclingRecipe","EnchantmentTrait"}) {
            boolean arc=suffix.equals("ArcRecyclingRecipe");
            boolean rebuild=suffix.equals("EnchantmentTrait");
            String name=(rebuild?"net.silentchaos512.gear.gear.trait.":arc?"blusunrize.immersiveengineering.common.crafting.":"net.silentchaos512.gear.crafting.recipe.")+suffix;
            var cls=provider.getClassNode(name);
            boolean smith=suffix.startsWith("smithing.");
            String method=rebuild?"setEnchantmentsOnGear":arc?"matches":smith?"applyUpgrade":"assemble";
            String hook=rebuild?"exchange$rebuild":arc?"exchange$kit":smith?"exchange$upgrade":"exchange$swap";
            if(!tx.transformClass(env,name,cls)) throw new AssertionError("Missing transformation "+name);
            int hooks=0,checks=0;
            for(var m:cls.methods) {
                if(!m.name.equals(method)&&!m.name.contains(hook)) continue;
                new Analyzer<BasicValue>(new BasicVerifier()).analyze(cls.name,m);
                for(var insn:m.instructions) if(insn instanceof MethodInsnNode call) {
                    if(m.name.equals(method)&&call.owner.equals(cls.name)&&call.name.contains(hook)) hooks++;
                    if(m.name.contains(hook)&&call.owner.equals("dev/expedition/exchange/"+(arc?"KitStorage":"PartContinuity"))
                            &&call.name.equals(rebuild?"rebuild":arc?"occupied":smith?"check":"fromGrid")) checks++;
                }
            }
            int expected=arc||rebuild?1:suffix.equals("GearPartSwapRecipe")?4:2;
            if(hooks!=expected || checks!=1) throw new AssertionError(name+" hooks="+hooks+" checks="+checks);
            System.out.println("WOVEN "+suffix+" hooks="+hooks);
        }
    }
}
