package dev.expedition.bridge.city;

import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import mcjty.lostcities.varia.QualityRandom;

/** Offline search hints for a disposable world. No world, chunk or registry
 * access. The simple single-building branch of LC 7.5.7 is only one possible
 * path. A result never proves that a building, roof or door was generated. */
public final class FindRooftops {
    private static final String LC="1a473ca9e7a1040d5e3b402a42eddd7b2fc34a5f270f9c6d0c604f0c0faa8009";
    record Hint(int x,int z,float factor) {
        long distance(){return (long)x*x+(long)z*z;}
    }

    static List<Hint> search(long seed,int radius) {
        if(radius<1||radius>768)throw new IllegalArgumentException("Use 1..768 chunks");
        int margin=(Skyline.MAX_RADIUS+15)/16,side=radius*2+1;
        var weight=new float[side][side];
        // City.isCityCenter and getCityRadius use coordinates, not the level
        // seed, on this branch. Include sources just outside the search area.
        for(int x=-radius-margin;x<=radius+margin;x++)for(int z=-radius-margin;z<=radius+margin;z++){
            if(new Random(z*797003437L+x*295075153L).nextDouble()>=Skyline.CHANCE)continue;
            int r=Skyline.MIN_RADIUS+new Random(z*100001653L+x*295075153L).nextInt(Skyline.MAX_RADIUS-Skyline.MIN_RADIUS);
            for(int dx=-margin;dx<=margin;dx++)for(int dz=-margin;dz<=margin;dz++){
                int i=x+dx+radius,j=z+dz+radius;
                if(i<0||j<0||i>=side||j>=side)continue;
                float d=(float)Math.sqrt(dx*dx+dz*dz)*16;
                if(d<r)weight[i][j]+=(r-d)/r;
            }
        }
        var result=new ArrayList<Hint>();
        for(int x=-radius;x<=radius;x++)for(int z=-radius;z<=radius;z++){
            float f=Math.min(1,weight[x+radius][z+radius]);
            int bound=(int)(Skyline.MIN_ROLL+(f+0.1f)*(Skyline.MAX_ROLL-Skyline.MIN_ROLL));
            if(bound<Skyline.MAX_FLOORS||!Skyline.eligible(seed,x,z))continue;
            // Single tower, default building chance, four neighbours that do
            // not veto it, hierarchical street mode with no fountain draw.
            var roll=new QualityRandom(seed+z*341873128712L+x*132897987541L);
            if(roll.nextFloat()>=0.3f)continue;
            for(int i=1;i<4;i++)roll.nextFloat();
            if(roll.nextFloat()<0.05f||roll.nextInt(bound)+1!=Skyline.MAX_FLOORS)continue;
            result.add(new Hint(x*16+8,z*16+8,f));
        }
        result.sort(Comparator.comparingLong(Hint::distance));
        return result;
    }

    public static void main(String[] args) throws Exception {
        var source=Path.of(QualityRandom.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        if(!LC.equals(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(source)))))
            throw new IllegalArgumentException("Use the reviewed Lost Cities 7.5.7 jar");
        if(args.length<1||args.length>2)throw new IllegalArgumentException("FindRooftops <numeric seed> [radius in chunks]");
        long seed=Long.parseLong(args[0]);
        var hints=search(seed,args.length==2?Integer.parseInt(args[1]):384);
        System.out.println("Offline hints only. Confirm with /expedition city skyline. Candidates: "+hints.size());
        for(var hint:hints.stream().limit(12).toList())
            System.out.printf(Locale.ROOT,"X %d  Z %d  factor %.3f%n",hint.x(),hint.z(),hint.factor());
    }
}
