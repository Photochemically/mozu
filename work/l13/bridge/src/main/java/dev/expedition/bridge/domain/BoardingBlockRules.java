package dev.expedition.bridge.domain;

/** Conservative vanilla deck supports, shared by real-world inspection and the original-NBT audit. */
public final class BoardingBlockRules {
    private BoardingBlockRules(){}
    public static BoardingRouteSearch.Block classify(String id,String slabType,boolean waterlogged,boolean blockEntity) {
        if(blockEntity)return BoardingRouteSearch.Block.BLOCKED;
        if(id.equals("minecraft:air") || id.equals("minecraft:cave_air") || id.equals("minecraft:void_air"))return BoardingRouteSearch.Block.AIR;
        if(id.equals("minecraft:water"))return BoardingRouteSearch.Block.WATER;
        if(waterlogged || !id.startsWith("minecraft:"))return BoardingRouteSearch.Block.BLOCKED;
        // This runs for each floor probe. Keep the original vanilla-only grammar
        // without a substring, a compiled pattern or a matcher for each block.
        return switch(id) {
            case "minecraft:coal_block","minecraft:quartz_block","minecraft:stone","minecraft:cobblestone",
                 "minecraft:stone_bricks","minecraft:iron_block","minecraft:terracotta","minecraft:bone_block"
                    -> BoardingRouteSearch.Block.SUPPORT;
            default -> family(id) || id.endsWith("_slab") && ("top".equals(slabType) || "double".equals(slabType))
                    ? BoardingRouteSearch.Block.SUPPORT : BoardingRouteSearch.Block.BLOCKED;
        };
    }

    private static boolean family(String id) {
        int split=id.lastIndexOf('_');
        if(split<=10 || !(id.endsWith("_planks") || id.endsWith("_log") || id.endsWith("_wood")
                || id.endsWith("_hyphae") || id.endsWith("_stem") || id.endsWith("_concrete")
                || id.endsWith("_terracotta") || id.endsWith("_wool")))return false;
        for(int i=10;i<split;i++){
            char c=id.charAt(i);
            if(c!='_' && (c<'a' || c>'z'))return false;
        }
        return true;
    }
}
