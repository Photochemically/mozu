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
            new Target("blusunrize.immersiveengineering.common.crafting.ArcRecyclingCalculator","makeRecipe","rates",1,"balance"),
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
        verifyFeedback(provider);
    }

    // Compare bytecode only. Target jar lacks the game runtime and must never be initialized here.
    static void verifyFeedback(ExchangeWeave provider) throws Exception {
        var bindings=new java.util.HashSet<String>();
        var namespaces=java.util.List.of("blusunrize/immersiveengineering/","com/simibubi/create/",
                "dev/shadowsoffire/apotheosis/","dev/shadowsoffire/placebo/");
        var used=new java.util.HashSet<String>();
        for(String helper:java.util.List.of("GearFeedback$Apoth","YieldPreview$Wheel","YieldPreview$Arc","ArcBalance","ServiceAnvil$Apoth","ProductionCost")){
            var cls=provider.getClassNode("dev.expedition.exchange."+helper);
            for(var m:cls.methods){
                new Analyzer<BasicValue>(new BasicVerifier()).analyze(cls.name,m);
                for(var insn:m.instructions){
                    String owner,name,desc;
                    boolean field,stat;
                    if(insn instanceof MethodInsnNode call){
                        owner=call.owner;name=call.name;desc=call.desc;field=false;
                        stat=call.getOpcode()==org.objectweb.asm.Opcodes.INVOKESTATIC;
                    }else if(insn instanceof org.objectweb.asm.tree.FieldInsnNode f){
                        owner=f.owner;name=f.name;desc=f.desc;field=true;
                        stat=f.getOpcode()==org.objectweb.asm.Opcodes.GETSTATIC;
                    }else continue;
                    for(var ns:namespaces)if(owner.startsWith(ns)){
                        used.add(ns);
                        var signature=owner+"."+name+desc;
                        if(bindings.add(signature) && !provider.resolves(owner,name,desc,field,stat))
                            throw new AssertionError("Missing or incompatible mod API: "+signature);
                    }
                }
            }
        }
        if(!used.containsAll(namespaces))throw new AssertionError("Missing expected providers "+used);
        System.out.println("CHECKED feedback native bindings="+bindings.size());

        String root="net.minecraft.world.";
        provider.sequence(root+"inventory.MerchantResultSlot","onTake","take","notifyTrade");
        provider.sequence(root+"item.trading.MerchantOffer","take","satisfiedBy","getCostA","shrink","getCostB","shrink");
        provider.sequence(root+"entity.npc.AbstractVillager","notifyTrade","increaseUses","TradeWithVillagerEvent.<init>","post");
        provider.sequence("net.minecraft.server.level.ServerPlayer","doCloseContainer","removed","PlayerContainerEvent$Close.<init>","post");
        provider.sequence(root+"item.ItemStack","getAttributeModifiers","ForgeHooks.getAttributeModifiers");
        provider.sequence("dev.shadowsoffire.apotheosis.mixin.AnvilMenuMixin","apoth_chargeOptimalLevels",
                "getTotalExperienceForLevel","chargeExperience");
        String ie="blusunrize.immersiveengineering.common.";
        provider.sequence(ie+"crafting.ArcRecyclingRecipe","matches","test");
        provider.sequence(ie+"blocks.multiblocks.logic.arcfurnace.ArcFurnaceLogic","enqueueProcesses",
                "addProcessToQueue","getConsumedAdditives","getCount");
        String serializer=ie+"crafting.serializers.ArcFurnaceRecipeSerializer";
        provider.sequence(serializer,"toNetwork","IngredientWithSize.write","getOutputs","writeDouble");
        provider.sequence(serializer,"fromNetwork","IngredientWithSize.read","readDouble","ArcRecyclingRecipe.<init>");
        provider.sequence(root+"entity.npc.Villager","startTrading","updateSpecialPrices","setTradingPlayer","openTradingScreen");
        provider.sequence(root+"item.trading.Merchant","openTradingScreen","openMenu","getOffers","sendMerchantOffers");
        provider.sequence("net.minecraft.server.level.ServerPlayer","openMenu","initMenu","PlayerContainerEvent$Open.<init>","post");
        provider.sequence(root+"entity.npc.Villager","stopTrading","resetSpecialPrices");
        provider.sequence(root+"entity.npc.Villager","restock","updateDemand","resetUses","resendOffersToTradingPlayer");
        provider.sequence(root+"item.trading.MerchantOffer","getCostA","floor","max","clamp","copyWithCount");
        provider.sequence(ie.replace("common.","api.")+"crafting.MetalPressRecipe","findRecipe","getRecipesByMold","matches","getActualRecipe");
        System.out.println("CHECKED trade, anvil, arc, press and attribute call order=17");
        // Invoke only Placebo's pure cost helper from the locked jar, not a menu or a running world.
        var xp=Class.forName("dev.shadowsoffire.placebo.util.EnchantmentUtils")
                .getMethod("getTotalExperienceForLevel",int.class);
        int total=0;
        for(int n=1;n<=39;n++){
            total+=n<=15?7+2*(n-1):n<=30?37+5*(n-16):112+9*(n-31);
            if(!Integer.valueOf(total).equals(xp.invoke(null,n)))throw new AssertionError("Unexpected XP at "+n);
        }
        System.out.println("CHECKED native experience costs=39");
    }

    private boolean resolves(String owner,String name,String desc,boolean field,boolean stat) throws Exception {
        if(owner==null || owner.startsWith("java/"))return false;
        var cls=getClassNode(owner);
        for(var member:field?cls.fields:cls.methods){
            if(member instanceof org.objectweb.asm.tree.FieldNode f && f.name.equals(name) && f.desc.equals(desc))
                return visible(f.access,stat);
            if(member instanceof org.objectweb.asm.tree.MethodNode m && m.name.equals(name) && m.desc.equals(desc))
                return visible(m.access,stat);
        }
        for(String parent:cls.interfaces)if(resolves(parent,name,desc,field,stat))return true;
        return resolves(cls.superName,name,desc,field,stat);
    }
    private static boolean visible(int flags,boolean stat){
        return java.lang.reflect.Modifier.isPublic(flags) && java.lang.reflect.Modifier.isStatic(flags)==stat;
    }
    private void sequence(String owner,String name,String... calls) throws Exception {
        var cls=getClassNode(owner);
        for(var m:cls.methods)if(m.name.equals(name)){
            int index=0;
            for(var insn:m.instructions)if(insn instanceof MethodInsnNode call){
                String signature=call.owner+"."+call.name;
                if((call.name.equals(calls[index]) || signature.endsWith("/"+calls[index])) && ++index==calls.length)return;
            }
        }
        throw new AssertionError(owner+"."+name+" missing "+String.join(", ",calls));
    }
}
