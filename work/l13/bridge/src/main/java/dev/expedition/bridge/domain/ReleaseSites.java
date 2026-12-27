package dev.expedition.bridge.domain;

import java.util.*;
import java.util.function.Predicate;

/** Requirements of the complete v11 release only. Older catalogs and saved choices are not upgraded. */
public final class ReleaseSites {
    private ReleaseSites(){}
    public static boolean needsStock(String target) {
        return KayraSite.target(target)||SkySite.find(target)!=null||AviarySite.target(target)
                ||MiningSite.target(target)||FoundrySite.target(target);
    }
    public static boolean requiresSettlement(DungeonSpec content) {
        // The old perimeter-only keep fixture has no KayraRun or indexed stock.
        return needsStock(content.target()) && (!KayraSite.target(content.target()) || KayraSite.selected(content));
    }
    public static void validate(DungeonCatalog pool,boolean structures,int minY,int height,int logicalHeight,
                                Predicate<String> registered,Predicate<String> tierAccount) {
        if(!pool.routesPumpkin() || !pool.fields() || !pool.hasExclusivePools() || !structures
                || minY!=0 || height!=512 || logicalHeight!=512)
            throw new IllegalStateException("Full v11 needs grass_v1, exclusive pools, structures and a 0..511 pocket");
        // Giant mushroom and prairie house have registered definitions, but no structure-set draw.
        var origins=new HashSet<String>();
        var targets=new HashSet<String>();
        int wda=0,stock=0;
        for(var spec:pool.entries()){
            String target=spec.target();
            if(!targets.add(target))throw new IllegalStateException("Duplicate dungeon destination: "+target);
            if(spec.provider()==DungeonSpec.Provider.WDA){origins.add(target);wda++;}
            if(needsStock(target)){
                if(!requiresSettlement(spec))throw new IllegalStateException("Legacy keep in release pool");
                stock++;
                if(!ExternalLoot.supports(target))throw new IllegalStateException("Missing special building stock: "+target);
            }
            if(spec.provider()!=DungeonSpec.Provider.NATIVE && ExternalLoot.supports(target) && !tierAccount.test(target))
                throw new IllegalStateException("Missing external site settlement: "+target);
        }
        for(var route:TowerRoutes.values()){
            if(!targets.contains(route.destination.target()))throw new IllegalStateException("No pocket for "+route);
            origins.addAll(route.sources);
        }
        origins.add("born_in_chaos_v1:farm");
        for(var site:FieldTemplates.ALL.values())if(!site.house())origins.add("born_in_chaos_v1:"+site.id());
        if(targets.size()!=51 || wda!=39 || stock!=7 || origins.size()!=74)
            throw new IllegalStateException("Incomplete v11 building partition");
        for(String id:origins)if(!registered.test(id))throw new IllegalStateException("Missing registered start: "+id);
    }
}
