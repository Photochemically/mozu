package dev.expedition.bridge.worldgen;

import com.google.gson.stream.*;
import dev.expedition.bridge.diagnostics.DevelopmentWorldGate;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** A lab-only, per-save switch. Not an option in the published catalog or the common config. */
record RoutingPair(UUID id,boolean routed,boolean settlements) {
    RoutingPair(UUID id,boolean routed){this(id,routed,false);}
    static final String FILE="expedition-routing-pair.json";
    static RoutingPair read(Path root,long seed,boolean structures,boolean natural) throws IOException {
        root=root.toAbsolutePath().normalize();
        var file=root.resolve(FILE);
        if(Files.notExists(file,LinkOption.NOFOLLOW_LINKS))return null;
        DevelopmentWorldGate.require(root);
        if(natural || !structures || !Files.notExists(root.resolve(TowerTrial.FILE),LinkOption.NOFOLLOW_LINKS)
                || !Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS))
            throw new IllegalArgumentException("Comparison requires two isolated worlds without other routing switches");
        byte[] bytes;
        try(var input=Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS)){bytes=input.readNBytes(2049);}
        if(bytes.length>2048)throw new IllegalArgumentException("Oversize routing marker");
        var values=new HashMap<String,String>();
        try(var in=new JsonReader(new StringReader(new String(bytes,StandardCharsets.UTF_8)))){
            in.beginObject();
            while(in.hasNext()){
                var key=in.nextName();
                if(in.peek()!=JsonToken.STRING || values.putIfAbsent(key,in.nextString())!=null)
                    throw new IllegalArgumentException("Invalid comparison marker field");
            }
            in.endObject();
            if(in.peek()!=JsonToken.END_DOCUMENT)throw new IllegalArgumentException("Trailing comparison data");
        }
        if(!values.keySet().equals(Set.of("format","pair","world","seed","side"))
                || !Set.of("mozu_v11_pair_1","mozu_v11_pair_2").contains(values.get("format"))
                || !root.getFileName().toString().equals(values.get("world"))
                || !Long.toString(seed).equals(values.get("seed")))
            throw new IllegalArgumentException("The comparison marker does not belong to this save");
        UUID id=UUID.fromString(values.get("pair"));
        if(!id.toString().equals(values.get("pair")) || id.equals(new UUID(0,0)))
            throw new IllegalArgumentException("Invalid comparison pair");
        return new RoutingPair(id,switch(values.get("side")){
            case "control" -> false;
            case "routed" -> true;
            default -> throw new IllegalArgumentException("Unknown comparison side");
        },"mozu_v11_pair_2".equals(values.get("format")));
    }
}
