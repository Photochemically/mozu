package dev.expedition.bridge.domain;

import java.util.Set;

/** Natural starts only: the WDA provider's direct Structure.generate call never passes through this policy. */
public final class NaturalGenerationRules {
    private static final Set<String> DD_GATEWAYS=Set.of("enclosed_gateway","enclosed_endstone_gateway","enclosed_mud_gateway",
            "enclosed_prismarine_gateway","enclosed_quartz_gateway","enclosed_red_sandstone_gateway","enclosed_sandstone_gateway");
    // These three families have reachable NPC templates. Keep natural access even when
    // a separate expedition version is also selectable.
    private static final Set<String> FUNCTIONAL=Set.of("greenwood_pub","merchant_campsite","monastery");
    private NaturalGenerationRules(){}

    public static boolean deferred(String dimension,String namespace) {
        return SourceDimensions.OVERWORLD.equals(dimension) && "dungeons_arise".equals(namespace);
    }

    public static boolean functionalWda(String path){return FUNCTIONAL.contains(path);}

    public static boolean consumeValidDraw(boolean enabled,String dimension,String namespace,String path,DungeonCatalog catalog) {
        return enabled && deferred(dimension,namespace) && !functionalWda(path)
                && catalog.includesWda(namespace+":"+path);
    }
    public static boolean suppress(boolean enabled,String dimension,String namespace,String path) {
        if(!enabled || !SourceDimensions.isManagedEntrance(dimension))return false;
        if(namespace.equals("dungeons_arise"))return !deferred(dimension,namespace) || !functionalWda(path);
        return namespace.equals("dimdoors") && DD_GATEWAYS.contains(path);
    }
}
