package dev.expedition.bridge.domain;

import java.util.Iterator;
import java.util.NoSuchElementException;

/** Separate solid/fluid passes ensure every basin boundary exists before filling water. No giant block list. */
public final class IslandCursor implements Iterator<IslandCursor.Cell> {
    public record Cell(int x,int y,int z) {}
    public record Chunk(int x,int z) {}
    private Chunk chunk;
    private final IslandPlan plan;
    private final boolean fluids;
    private final boolean stoneFirst;
    private int stoneTop;
    private final int minChunkX,maxChunkX,maxChunkZ;
    private int chunkX,chunkZ,column=256,x,y,z,top,bottom;
    private boolean active;
    private final long totalColumns;
    private long scanned;

    // Read-only counters, never advance the cursor or count a partially written column.
    public long totalColumns() { return totalColumns; }
    public long completedColumns() { return scanned - (active && y<=top ? 1 : 0); }
    public IslandPlan.Material material(Cell cell) { return plan.layer(cell.y(), fluids); }
    public IslandCursor(IslandPlan plan) {
        this(plan,false);
    }
    public IslandCursor(IslandPlan plan,boolean fluids) {
        this(plan,fluids,false);
    }
    /** Finish the opaque stone core top down. Keep the dirt, grass and separate fluid pass in support order. */
    public static IslandCursor foundation(IslandPlan plan){
        return new IslandCursor(plan,false,true);
    }
    private IslandCursor(IslandPlan plan,boolean fluids,boolean stoneFirst) {
        this.plan=plan;this.fluids=fluids;this.stoneFirst=stoneFirst;var b=plan.terrainBounds();
        minChunkX=Math.floorDiv(b.minX(),16);maxChunkX=Math.floorDiv(b.maxX(),16);
        maxChunkZ=Math.floorDiv(b.maxZ(),16);chunkX=minChunkX-1;chunkZ=Math.floorDiv(b.minZ(),16);
        totalColumns=plan.hasTerrain() && (!fluids || plan.waterDepth()>0)
                ? ((long)maxChunkX-minChunkX+1)*((long)maxChunkZ-chunkZ+1)*256 : 0;
    }
    @Override public boolean hasNext() {
        if(!plan.hasTerrain())return false;
        if(fluids && plan.waterDepth()==0)return false;
        if(active && y<=top)return true;
        active=false;
        while(true) {
            if(column==256) {
                if(++chunkX>maxChunkX){chunkX=minChunkX;chunkZ++;}
                if(chunkZ>maxChunkZ)return false;
                column=0;
                chunk=new Chunk(chunkX,chunkZ);
            }
            x=chunkX*16+(column&15);z=chunkZ*16+(column>>>4);column++;scanned++;
            var c=fluids?plan.fluidColumn(x,z):plan.solidColumn(x,z);
            if(c!=null){
                y=bottom=c.bottom();top=c.top();
                stoneTop=plan.surface()==IslandPlan.Surface.GRASS?top-3:top;
                active=true;return true;
            }
        }
    }
    public Chunk peekChunk() {
        if(!hasNext())throw new NoSuchElementException();
        return chunk;
    }
    /** Only the look-ahead cursor skips cells. The writer consumes every cell with next(). */
    public Chunk skipChunk() {
        var next=peekChunk();
        scanned+=256-column;
        active=false;
        column=256;
        return next;
    }
    @Override public Cell next() {
        if(!hasNext())throw new NoSuchElementException();
        int height=stoneFirst && y<=stoneTop?stoneTop-(y-bottom):y;
        y++;
        return new Cell(x,height,z);
    }
}
