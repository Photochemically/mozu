package verify;

import java.lang.reflect.*;
import java.util.*;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.items.*;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;

/** Define the exact transformed wrappers together, including the private IE record nest.
 * Test backing stores expose sizes only. Resolving a path must never read or modify an item. */
final class RouteExecution extends ClassLoader {
    RouteExecution(){super(RouteExecution.class.getClassLoader());}
    private final Map<String,byte[]> transformed=new HashMap<>();
    void add(ClassNode node){
        // ModLauncher recomputes frames after moving each method from the mixin to its target.
        var writer=new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        node.accept(writer);
        transformed.put(node.name.replace('/','.'),writer.toByteArray());
    }
    @Override protected Class<?> loadClass(String name,boolean resolve)throws ClassNotFoundException{
        byte[] code=transformed.get(name);
        if(code==null)return super.loadClass(name,resolve);
        var found=findLoadedClass(name);
        if(found==null)found=defineClass(name,code,0,code.length);
        if(resolve)resolveClass(found);
        return found;
    }
    private Class<?> actual(String name)throws Exception{
        var c=loadClass(name);
        if(c.getClassLoader()!=this)throw new AssertionError("Missing transform "+name);
        return c;
    }
    private record Slots(int getSlots) implements IItemHandlerModifiable {
        public int getSlotLimit(int slot){throw new AssertionError();}
        public void setStackInSlot(int i,ItemStack stack){throw new AssertionError();}
        public ItemStack getStackInSlot(int i){throw new AssertionError();}
        public boolean isItemValid(int i,ItemStack stack){throw new AssertionError();}
        public ItemStack insertItem(int i,ItemStack stack,boolean simulate){throw new AssertionError();}
        public ItemStack extractItem(int i,int count,boolean simulate){throw new AssertionError();}
    }
    private static void route(Object view,int index,Object backing,int local)throws Exception{
        var hop=view.getClass().getMethod("expedition$route",int.class).invoke(view,index);
        if(hop==null?backing!=null:hop.getClass().getMethod("handler").invoke(hop)!=backing ||
                (int)hop.getClass().getMethod("index").invoke(hop)!=local)
            throw new AssertionError("Wrong route "+view.getClass().getName()+" "+index);
    }
    void verify(boolean named)throws Exception{
        String forge="net.minecraftforge.items.wrapper.";
        var left=new Slots(27);var right=new Slots(27);
        var parts=new IItemHandlerModifiable[]{left,right};
        var joined=actual(forge+"CombinedInvWrapper").getConstructor(IItemHandlerModifiable[].class).newInstance((Object)parts);
        var range=actual(forge+"RangedWrapper").getConstructor(IItemHandlerModifiable.class,int.class,int.class)
                .newInstance(joined,26,29);
        var recipe=actual(forge+"RecipeWrapper").getConstructor(IItemHandlerModifiable.class).newInstance(range);
        route(recipe,0,range,0);
        route(range,-1,null,0);route(range,0,joined,26);route(range,1,joined,27);route(range,3,null,0);
        route(joined,26,left,26);route(joined,27,right,0);route(joined,54,null,0);
        if(named)return;
        var equal=actual("com.simibubi.create.foundation.utility.SameSizeCombinedInvWrapper")
                .getMethod("create",IItemHandlerModifiable[].class).invoke(null,(Object)parts);
        if(equal.getClass().getClassLoader()!=this || !equal.getClass().getName().endsWith("SameSizeCombinedInvWrapper"))
            throw new AssertionError("Equal size factory fell back");
        for(int i=0;i<54;i++)route(equal,i,i<27?left:right,i%27);
        var forward=actual("com.simibubi.create.foundation.item.ItemHandlerWrapper")
                .getConstructor(IItemHandlerModifiable.class).newInstance(equal);
        var version=actual("com.simibubi.create.foundation.blockEntity.behaviour.inventory.VersionedInventoryWrapper")
                .getConstructor(IItemHandlerModifiable.class).newInstance(forward);
        route(version,31,forward,31);route(forward,31,equal,31);
        var ie=actual("blusunrize.immersiveengineering.common.util.inventory.WrappingItemHandler");
        var type=actual(ie.getName()+"$IntRange");
        var limits=type.getConstructor(int.class,int.class).newInstance(4,6);
        for(boolean allow:new boolean[]{true,false}){
            var w=ie.getConstructor(IItemHandler.class,boolean.class,boolean.class,type).newInstance(version,allow,true,limits);
            route(w,3,null,0);route(w,4,version,4);route(w,5,version,5);route(w,6,null,0);
            if((boolean)ie.getMethod("expedition$insertable").invoke(w)!=allow)
                throw new AssertionError("Wrong IE write permission");
        }
        System.out.println("Verified custom transformed handler execution, all 54 equal-size slots and both IE permissions");
    }
}
