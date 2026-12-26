package dev.expedition.bridge.content.wda;

import com.google.gson.Gson;
import dev.expedition.bridge.domain.FieldGarrison;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import net.minecraft.core.BlockPos;

/** Replay only the real Java survey. A terrain mask cannot prove final hitbox fit or mob registration. */
public final class FieldReplay {
    private record Input(String target,int retained,int[][] seeds,int[][] cells,int street,int[][] fixtures){}
    private record Result(int probed,int passableOnly,int clear,int sites,int possible,int levels,int yard){}
    private record Comparison(String target,int wanted,int seeds,Result fixed,Result grounded,Result connected,Result reserve){}
    private static BlockPos at(int[] xyz){return new BlockPos(xyz[0],xyz[1],xyz[2]);}
    public static void main(String[] args){
        var gson=new Gson();
        var rows=gson.fromJson(new InputStreamReader(System.in,StandardCharsets.UTF_8),Input[].class);
        if(rows==null||rows.length==0)throw new IllegalArgumentException("Missing terrain masks");
        for(var row:rows){
            var ranks=FieldGarrison.forMap(row.target,2).ranks();
            var seeds=Arrays.stream(row.seeds).map(FieldReplay::at).distinct().toList();
            var terrain=new HashMap<BlockPos,Integer>();
            for(var cell:row.cells)if(terrain.put(at(cell),cell[3])!=null)throw new IllegalArgumentException("Repeated cell");
            int wanted=Math.max(0,ranks.size()-row.retained);
            var result=new ArrayList<Result>();
            for(int mode=0;mode<=3;mode++){
                boolean project=mode>0,connect=mode>1;
                var survey=new FieldPositions(List.of(),seeds,ranks.size());
                if(mode==3&&row.target.equals("dungeons_arise:greenwood_pub"))
                    survey.pubReserve(Arrays.stream(row.fixtures).map(FieldReplay::at).toList(),
                            row.street,row.retained,p->(terrain.getOrDefault(p,0)&8)!=0);
                while(!survey.step(System.nanoTime(),Long.MAX_VALUE,
                        p->(terrain.getOrDefault(p,0)&1)!=0,
                        p->project&&(terrain.getOrDefault(p,0)&2)!=0,
                        p->connect&&(terrain.getOrDefault(p,0)&4)!=0)){}
                var groups=survey.sectors();
                int sites=groups.stream().mapToInt(s->s.feet().size()).sum();
                var levels=new HashSet<Integer>();
                int placed=LargeEncounterSites.place(groups,ranks.subList(0,wanted),(slot,p)->{
                    if((terrain.getOrDefault(p,0)&1)==0)throw new AssertionError("passage used");
                    levels.add(p.getY());return true;
                }).size();
                result.add(new Result(survey.probes(),survey.passages(),survey.clearCells(),sites,placed,levels.size(),survey.yardSites()));
            }
            System.out.println(gson.toJson(new Comparison(row.target,wanted,seeds.size(),result.get(0),result.get(1),result.get(2),result.get(3))));
        }
    }
}
