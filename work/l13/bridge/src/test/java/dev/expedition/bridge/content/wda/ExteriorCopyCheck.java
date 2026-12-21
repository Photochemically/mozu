package dev.expedition.bridge.content.wda;

import com.google.gson.*;
import net.minecraft.nbt.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.GZIPInputStream;

/** Test classpath only. Read one SavedData copy and optionally one player or single-player level copy. */
public final class ExteriorCopyCheck {
    private ExteriorCopyCheck(){}
    private static final int LIMIT=32<<20;
    static CompoundTag read(Path file)throws IOException {
        if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS) || Files.size(file)>LIMIT)
            throw new IOException("Unexpected input");
        try(var stream=new GZIPInputStream(Files.newInputStream(file))){
            var bytes=stream.readNBytes(LIMIT+1);
            if(bytes.length>LIMIT)throw new IOException("Oversize NBT");
            try(var data=new DataInputStream(new ByteArrayInputStream(bytes))){
                var root=NbtIo.read(data,new NbtAccounter(128L<<20));
                if(root==null || data.read()!=-1)throw new IOException("Invalid root");
                return root;
            }
        }
    }
    static JsonObject inspect(CompoundTag saved,CompoundTag ownerFile){
        var ledger=ExteriorLedger.load(saved.getCompound("data"));
        UUID owner=null;
        CompoundTag journal=null;
        if(ownerFile!=null){
            var player=ownerFile.hasUUID("UUID")?ownerFile:ownerFile.getCompound("Data").getCompound("Player");
            owner=player.getUUID("UUID");
            if(player.contains("ForgeData") && !player.contains("ForgeData",Tag.TAG_COMPOUND))
                throw new IllegalArgumentException("Bad player data");
            journal=player.getCompound("ForgeData");
        }
        var report=new JsonObject();report.addProperty("scope","exterior_backup_only");
        report.addProperty("entries",ledger.entries().size());
        var cases=new JsonArray();
        var seen=new HashSet<String>();
        for(var e:ledger.entries()){
            if(!seen.add(e.label()))throw new IllegalArgumentException("Duplicate sample");
            var flags=new JsonArray();
            if(e.interrupted)flags.add(e.menu==null?"FROZEN_FILL":"FROZEN_MENU");
            for(var g:e.deliveries.values())switch(g.state()){
                case STOPPED,UNCERTAIN,FULL,PARTIAL,DETACHED -> flags.add("GRANT_"+g.state());
                default -> {}
            }
            if(e.parcel!=null){
                var p=e.parcel;
                flags.add("PARCEL_"+p.status());
                if(owner!=null && p.owns(owner)){
                    int stamp=ExteriorRecovery.stamp(journal,e.ticket);
                    flags.add(switch(stamp){
                        case 2 -> p.status()==PersonalParcel.Status.CLAIMED?"MATCHED":"RECONCILE_ONLY";
                        case 1 -> "PLAYER_WRITE_UNCERTAIN";
                        default -> p.status()==PersonalParcel.Status.READY?"NO_STAMP":"SAVE_SKEW_OR_MISSING_STAMP";
                    });
                }else flags.add("NO_MATCHING_PLAYER_COPY");
            }else if(e.sources!=null && e.sources.missingPersonal()>0)flags.add("NO_PROVEN_PARCEL");
            if(flags.size()>0){
                var item=new JsonObject();item.addProperty("sample",e.label());item.add("flags",flags);
                cases.add(item);
            }
        }
        report.add("cases",cases);return report;
    }
    public static void main(String[] args) {
        try{
            if(args.length<1 || args.length>2)throw new IllegalArgumentException();
            System.out.println(inspect(read(Path.of(args[0])),args.length==2?read(Path.of(args[1])):null));
        }catch(Exception | StackOverflowError invalid){
            throw new IllegalArgumentException("Cannot verify copied ledger/player data. Do not claim, reset or edit the source.");
        }
    }
}
