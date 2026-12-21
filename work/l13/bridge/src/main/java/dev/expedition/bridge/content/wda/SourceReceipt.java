package dev.expedition.bridge.content.wda;

import com.google.gson.JsonObject;
import dev.expedition.bridge.domain.CityReward;
import dev.expedition.bridge.domain.ExteriorStructure.Risk;
import dev.expedition.bridge.domain.ExteriorStructure.Row;
import dev.expedition.bridge.content.wda.ExteriorLedger.*;
import net.minecraft.nbt.*;
import java.util.*;

/** Per-fill attribution. Counts describe actual list transitions, not theoretical mod probabilities. */
final class SourceReceipt {
    enum Child { NONE, VERIFIED, UNPROVEN }
    private static final List<String> FIELDS=List.of("added","removed","eyesAdded","fruitAdded","bottlesRemoved",
            "personal","gearItems","childRaw36","childLimit36","childKept36","dust","keptDust");
    final String openedIn;
    final Child child;
    final boolean observed;
    private final int[] amounts;
    private int paidPersonal=-1,paidDust=-1;
    private SourceReceipt(String openedIn,Child child,boolean observed,int[] amounts) {
        this.openedIn=openedIn;this.child=child;this.observed=observed;this.amounts=amounts;
    }
    static SourceReceipt capture(String host,boolean targeted,RawLoot.Delta delta,CityReward.Window window,
                                 BitSet high,List<Row> rows,Set<String> protect,int[] keep) {
        int personal=0,gear=0,kept=0,dust=0;
        for(int i=0;i<rows.size();i++){
            Row r=rows.get(i);
            if(protect.contains(r.id()))personal+=r.count();
            if(r.id().startsWith("silentgear:"))gear+=r.count();
            if(window.maxima()!=null && high.get(i)){
                kept+=r.base36()*keep[i];
                if(r.id().equals(CityReward.DUST))dust+=keep[i];
            }
        }
        var d=delta==null?new RawLoot.Delta(0,0,0,0,0):delta;
        return new SourceReceipt(host,!targeted?Child.NONE:window.maxima()!=null?Child.VERIFIED:Child.UNPROVEN,delta!=null,
                new int[]{d.added(),d.removed(),d.eyes(),d.fruits(),d.bottles(),personal,gear,window.raw36(),window.limit36(),kept,window.dust(),dust});
    }
    int missingPersonal(){return paidPersonal<0?0:amounts[5]-paidPersonal;}
    void delivered(Mode mode,int personal,int dust){
        if(personal<0 || personal>amounts[5] || dust<0 || dust>amounts[mode==Mode.SURVEY?10:11] || paidPersonal>=0)
            throw new IllegalStateException("Invalid source settlement");
        paidPersonal=personal;paidDust=dust;
    }
    boolean valid(Site site,Risk risk,int allowed,int protectedCost,State state,Mode mode,boolean player,int raw,int planned) {
        if(state==State.PENDING || amounts.length!=FIELDS.size() || !Cargo.vanilla(openedIn)
                || (!site.host().equals(openedIn) && !site.kind().equals("cart")))return false;
        boolean targeted=risk!=null && !CityReward.child(site.table()).isEmpty();
        if((child!=Child.NONE)!=targeted || (child==Child.VERIFIED && !observed))return false;
        for(int i=0;i<amounts.length;i++)if(amounts[i]<0 || amounts[i]>(i>=7 && i<=9?512*64*720*36:32768)
                || (i>=7 && child!=Child.VERIFIED && amounts[i]!=0) || (i<5 && !observed && amounts[i]!=0))return false;
        if(amounts[2]+amounts[3]>amounts[0] || amounts[4]>amounts[1] || amounts[7]>raw ||
                amounts[9]>Math.min(planned,Math.min(amounts[7],amounts[8])) || amounts[11]>amounts[10]
                || (amounts[5]>0 && (!player || !site.table().startsWith("minecraft:chests/"))))return false;
        if(child==Child.VERIFIED && (amounts[11]>CityReward.maxDust(risk)
                || amounts[8]>Math.max(protectedCost,CityReward.ceiling(risk,allowed))))return false;
        return state==State.FINAL ? paidPersonal>=0 && paidPersonal<=amounts[5] && paidDust>=0 && paidDust<=amounts[mode==Mode.SURVEY?10:11]
                : paidPersonal==-1 && paidDust==-1;
    }
    JsonObject report(){
        var obj=new JsonObject();obj.addProperty("openedIn",openedIn);obj.addProperty("child",child.name());
        obj.addProperty("observed",observed);
        for(int i=0;i<FIELDS.size();i++)obj.addProperty(FIELDS.get(i),amounts[i]);
        if(paidPersonal>=0){obj.addProperty("paidPersonal",paidPersonal);obj.addProperty("paidDust",paidDust);}
        return obj;
    }
    CompoundTag save(){
        var tag=new CompoundTag();tag.putInt("Version",1);tag.putString("OpenedIn",openedIn);tag.putString("Child",child.name());
        tag.putBoolean("Observed",observed);tag.putIntArray("Amounts",amounts);
        tag.putIntArray("Delivered",new int[]{paidPersonal,paidDust});return tag;
    }
    static SourceReceipt load(CompoundTag tag){
        int[] paid=tag.getIntArray("Delivered");
        if(tag.getInt("Version")!=1 || !tag.contains("Observed",Tag.TAG_BYTE) || paid.length!=2)
            throw new IllegalArgumentException("Corrupt source receipt");
        var x=new SourceReceipt(tag.getString("OpenedIn"),Child.valueOf(tag.getString("Child")),tag.getBoolean("Observed"),
                tag.getIntArray("Amounts"));
        x.paidPersonal=paid[0];x.paidDust=paid[1];return x;
    }
}
