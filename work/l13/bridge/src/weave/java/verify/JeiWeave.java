package verify;

import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;
import org.spongepowered.asm.mixin.MixinEnvironment;
import org.spongepowered.asm.mixin.transformer.IMixinTransformer;
import org.spongepowered.asm.service.IClassBytecodeProvider;

/** Inspect the locked jars after real Sponge transformation, without starting a client. */
final class JeiWeave {
    static final String SEARCH="mezz.jei.common.config.ClientConfig";
    static final String SMITH="mezz.jei.library.plugins.vanilla.anvil.SmithingRecipeCategory";
    static final String RECIPE="dev.shadowsoffire.apotheosis.adventure.socket.SocketingRecipe";

    static void verify(IClassBytecodeProvider provider,IMixinTransformer tx,MixinEnvironment env,String mode)throws Exception{
        boolean absent=mode.equals("jei-absent"),server=mode.equals("jei-server"),both=mode.equals("jei-client");
        var loader=JeiWeave.class.getClassLoader();
        if(present(loader,SEARCH)==absent || present(loader,RECIPE)!=(server||both))
            throw new AssertionError("Fixture classpath: "+mode);
        if(absent){
            // Force configuration selection even when neither optional mod is present.
            var name="net.minecraft.world.item.crafting.SmithingRecipe";
            tx.transformClass(env,name,provider.getClassNode(name,false));
        }else{
            check(provider,tx,env,SEARCH,"isLowMemorySlowSearchEnabled","()Z","expedition$linearSearch",!server);
            check(provider,tx,env,SMITH,"isHandled","(Lnet/minecraft/world/item/crafting/SmithingRecipe;)Z",
                    "expedition$dynamicSocketPreview",both);
            var filter=provider.getClassNode("mezz.jei.gui.ingredients.IngredientFilter",false);
            var factory=filter.methods.stream().filter(m->m.name.equals("createElementSearch")).findFirst().orElseThrow();
            StringBuilder order=new StringBuilder();
            for(var op:factory.instructions){
                if(op instanceof MethodInsnNode c && c.name.equals("isLowMemorySlowSearchEnabled"))order.append("config;");
                if(op instanceof TypeInsnNode t && t.getOpcode()==187)order.append(t.desc.substring(t.desc.lastIndexOf('/')+1)).append(';');
            }
            if(!order.toString().equals("config;ElementSearchLowMem;ElementSearch;")
                    ||present(loader,"net.mezzdev.bakedsubstring.BakedSubstringIndex"))
                throw new AssertionError("Search path changed: "+order);
            var manager=provider.getClassNode("mezz.jei.library.recipes.RecipeManagerInternal",false);
            var add=manager.methods.stream().filter(m->m.name.equals("addRecipe")).findFirst().orElseThrow();
            boolean handled=false,preview=false;
            for(var op:add.instructions)if(op instanceof MethodInsnNode call){
                if(call.name.equals("isHandled"))handled=true;
                if(call.name.equals("getIngredientSupplier"))preview=handled;
            }
            if(!preview)throw new AssertionError("Category no longer checked before preview");
        }
        System.out.println("Verified JEI client guards: "+mode);
    }
    static boolean present(ClassLoader loader,String name){return loader.getResource(name.replace('.','/')+".class")!=null;}
    static void check(IClassBytecodeProvider provider,IMixinTransformer tx,MixinEnvironment env,String target,
                      String name,String desc,String hook,boolean expected)throws Exception{
        var node=provider.getClassNode(target,false);
        tx.transformClass(env,target,node);
        int hits=0,handlers=0;
        for(var method:node.methods){
            boolean handler=method.name.endsWith(hook),id=false,type=false,ret=false;
            for(var op:method.instructions){
                if(op instanceof MethodInsnNode call){
                    if(call.owner.equals(node.name)&&call.name.endsWith(hook)){
                        if(!method.name.equals(name)||!method.desc.equals(desc))throw new AssertionError("Wrong JEI overload");
                        hits++;
                    }
                    if(call.name.equals("setReturnValue"))ret=true;
                    if(call.name.equals("getId") && handler)throw new AssertionError("Unmapped Minecraft recipe call");
                }
                if(op instanceof LdcInsnNode c){
                    if(RECIPE.equals(c.cst))type=true;
                    if("apotheosis:socketing".equals(c.cst))id=true;
                }
            }
            if(handler){
                handlers++;
                if(!ret || target.equals(SMITH)&&(!id||!type))throw new AssertionError("Incomplete JEI guard");
            }
            if(handler || method.name.equals(name))new Analyzer<BasicValue>(new BasicVerifier()).analyze(node.name,method);
        }
        int count=expected?1:0;
        if(hits!=count || handlers!=count)throw new AssertionError("Wrong hooks for "+target+": "+hits+"/"+handlers);
    }
}
