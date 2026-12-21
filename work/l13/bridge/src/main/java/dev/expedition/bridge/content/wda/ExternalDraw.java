package dev.expedition.bridge.content.wda;

import java.lang.ref.WeakReference;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.items.IItemHandler;
import static dev.expedition.bridge.content.wda.RewardReceipts.*;

/** Match one native extractor invocation to its own drop, without probing
 * capabilities or extracting a test item. Nested/ambiguous callbacks abstain. */
public final class ExternalDraw {
    private Object owner;
    private ServerLevel level;
    private Action path;
    private BasinFreight.Snapshot before;
    private ItemEntity drop;
    private boolean blocked;
    private int selections;
    private IItemHandler target;

    void reset(){
        owner=null;level=null;path=null;before=null;target=null;drop=null;blocked=false;selections=0;
    }
    // Never call getStackInSlot on a loot-backed inventory or unknown proxy.
    private static boolean machine(IItemHandler inv,int index,int depth){
        if(inv==null||depth>4)return false;
        String name=inv.getClass().getName();
        if(name.equals("com.simibubi.create.content.processing.basin.BasinInventory")
                ||name.equals("com.simibubi.create.foundation.item.SmartInventory")
                ||name.equals("com.simibubi.create.content.processing.recipe.ProcessingInventory")
                ||name.equals("net.minecraftforge.items.ItemStackHandler"))return true;
        if(!(inv instanceof HandlerPath.Layer link))return false;
        var kind=HandlerPath.link(name);
        if(!"combined".equals(kind)&&!"version".equals(kind)&&!"create".equals(kind))return false;
        var next=link.expedition$route(index);
        return next!=null&&next.index()>=0&&machine(next.handler(),next.index(),depth+1);
    }
    private void select(Freight f,IItemHandler handler){
        if(blocked||handler==null||target!=null&&handler!=target){blocked=true;return;}
        target=handler;
        try{
            if(++selections>(path==Action.DRAW_IE?1:2)){blocked=true;return;}
            if(before!=null)return;
            if(!machine(handler,0,0)||handler.getSlots()<1||handler.getSlots()>64){blocked=true;return;}
            for(int i=1;i<handler.getSlots();i++)if(!machine(handler,i,0)){blocked=true;return;}
            if(!BasinFreight.tracked(f,handler)){blocked=true;return;}
            before=new BasinFreight.Snapshot(f,handler);
        }catch(RuntimeException|LinkageError bad){blocked=true;}
    }
    private static void begin(Object source,Level world,IItemHandler handler,Action path){
        if(!(world instanceof ServerLevel l))return;
        var f=NaturalBuildings.freight();if(f==null||f.rides.isEmpty())return;
        var p=f.draws;if(p.owner!=null){p.blocked=true;return;}
        p.owner=source;p.level=l;p.path=path;
        if(path==Action.DRAW_IE)p.select(f,handler);
    }
    public static void engineering(Object source,Level level,IItemHandler handler){
        begin(source,level,handler,Action.DRAW_IE);
    }
    public static void funnel(Object source){
        if(source instanceof BlockEntity tile)begin(source,tile.getLevel(),null,Action.DRAW_CREATE);
    }
    public static void selected(IItemHandler handler){
        var f=NaturalBuildings.freight();
        if(f!=null&&f.draws.path==Action.DRAW_CREATE)f.draws.select(f,handler);
    }
    public static void emitted(Object source,ItemEntity item){
        var f=NaturalBuildings.freight();if(f==null||f.draws.owner!=source)return;
        if(f.draws.drop!=null)f.draws.blocked=true;
        f.draws.drop=item;
    }
    public static void finish(Object source){
        var f=NaturalBuildings.freight();if(f==null||f.draws.owner!=source)return;
        var p=f.draws;
        try{if(p.before!=null)p.complete(f);}
        catch(RuntimeException|LinkageError bad){p.quarantine(f);}
        finally{p.reset();}
    }
    private void quarantine(Freight f){
        for(var s:before.slots)if(s.ride()!=null)try{
            if(s.original()==before.now(s)&&ItemStack.matches(s.before(),s.original()))continue;
            var d=NaturalBuildings.tracking(level);
            if(d!=null&&d.freight==f&&f.rides.remove(s.original(),s.ride())
                    &&d.rewards.receipts.trail.onBelt(s.ride().g().number())==s.ride().g())
                NativeTransfers.review(d,level,s.ride().g().ref());
        }catch(RuntimeException|LinkageError bad){f.rides.remove(s.original(),s.ride());}
    }
    private void complete(Freight f){
        if(blocked){quarantine(f);return;}
        BasinFreight.Slot taken=null;
        for(var s:before.slots){
            int n=s.delta(before.now(s));
            if(n==0)continue;
            if(n>0||taken!=null){quarantine(f);return;}
            taken=s;
        }
        if(taken==null||taken.ride()==null)return;
        var d=NaturalBuildings.tracking(level);if(d==null||d.freight!=f)return;
        var g=taken.verify(d,level);var rest=before.now(taken);int n=taken.size()-rest.getCount();
        if(drop==null||!GroundSensors.present(level,drop)||!GroundSensors.same(g,drop.getItem(),n)
                ||path==Action.DRAW_IE&&n!=1||path==Action.DRAW_CREATE&&selections!=2
                ||!rest.isEmpty()&&rest!=taken.original()&&f.rides.containsKey(rest)){
            quarantine(f);return;
        }
        var r=d.rewards.receipts;
        r.add(new Event(g.ref(),path,0,level.getGameTime(),null,drop.getUUID(),null,
                new GroundTrail.Motion(g.number(),r.size()+1,n,rest.getCount(),g.host())));
        f.rides.remove(taken.original());
        if(!rest.isEmpty())f.rides.put(rest,new Freight.Ride(g,new WeakReference<>(rest),taken.ride().level()));
        d.rewardChanged();
    }
}
