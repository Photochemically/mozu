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
        String sg="net.silentchaos512.gear.",craft=sg+"crafting.recipe.";
        String ap="dev.shadowsoffire.apotheosis.adventure.affix.",salvage=ap+"salvaging.";
        record Target(String owner,String method,String hook,int sites,String check) {}
        Target[] targets={
            new Target(craft+"GearPartSwapRecipe","assemble","swap",4,"fromGrid"),
            new Target(craft+"ModKitRemovePartRecipe","assemble","swap",2,"fromGrid"),
            new Target(craft+"smithing.CoatingSmithingRecipe","applyUpgrade","upgrade",2,"check"),
            new Target(craft+"smithing.UpgradeSmithingRecipe","applyUpgrade","upgrade",2,"check"),
            new Target(sg+"gear.trait.EnchantmentTrait","setEnchantmentsOnGear","rebuild",1,"rebuild"),
            new Target("blusunrize.immersiveengineering.common.crafting.ArcRecyclingRecipe","matches","kit",1,"protectedInput"),
            new Target(sg+"block.salvager.SalvagerTileEntity","getRecipe","gearSalvage",1,"protectedInput"),
            new Target(ap+"reforging.ReforgingMenu","m_6199_","preview",1,"preview"),
            new Target(ap+"reforging.ReforgingMenu$ReforgingResultSlot","m_8010_","take",1,"preview"),
            new Target(salvage+"SalvagingMenu","findMatch","match",1,"protectedInput"),
            new Target(salvage+"SalvagingMenu","m_6366_","batch",1,"protectedInput"),
            new Target(salvage+"SalvagingTableTile$SalvagingItemHandler","insertItem","single",1,"remaining"),
            new Target(salvage+"SalvagingTableTile$SalvagingItemHandler","insertItem","roll",1,"outputs")
        };
        var classes=new java.util.HashMap<String,org.objectweb.asm.tree.ClassNode>();
        for(var target:targets) {
            var name=target.owner();
            var cls=classes.get(name);
            if(cls==null) {
                cls=provider.getClassNode(name);
                if(!tx.transformClass(env,name,cls)) throw new AssertionError("Missing transformation "+name);
                classes.put(name,cls);
                for(var m:cls.methods) if(m.name.contains("exchange$") || m.name.startsWith("lambda$exchange"))
                    new Analyzer<BasicValue>(new BasicVerifier()).analyze(cls.name,m);
            }
            String hook="exchange$"+target.hook();
            int hooks=0,checks=0;
            for(var m:cls.methods) {
                if(!m.name.equals(target.method())&&!m.name.contains(hook)) continue;
                new Analyzer<BasicValue>(new BasicVerifier()).analyze(cls.name,m);
                for(var insn:m.instructions) if(insn instanceof MethodInsnNode call) {
                    if(m.name.equals(target.method()) && call.owner.equals(cls.name) && call.name.contains(hook)) hooks++;
                    if(m.name.contains(hook) && call.owner.startsWith("dev/expedition/exchange/")
                            &&call.name.equals(target.check())) checks++;
                }
            }
            if(hooks!=target.sites() || checks!=1) throw new AssertionError(target+" hooks="+hooks+" checks="+checks);
            System.out.println("WOVEN "+target.hook()+" sites="+hooks);
        }
    }
}
