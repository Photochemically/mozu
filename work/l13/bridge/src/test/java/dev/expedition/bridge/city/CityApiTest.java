package dev.expedition.bridge.city;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.jar.JarFile;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class CityApiTest {
    private static final String INFO="worldgen/lost/BuildingInfo";
    private static ClassNode type(JarFile jar,String path) throws Exception {
        var cn=new ClassNode();
        try(var in=jar.getInputStream(jar.getJarEntry("mcjty/lostcities/"+path+".class"))){
            new ClassReader(in).accept(cn,ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
        }
        assertNotEquals(0,cn.access&Opcodes.ACC_PUBLIC,path);
        return cn;
    }
    private static MethodNode require(ClassNode type,String name,String desc){
        return type.methods.stream().filter(m->m.name.equals(name)&&m.desc.equals(desc)&&(m.access&Opcodes.ACC_PUBLIC)!=0)
                .findFirst().orElseThrow(()->new AssertionError(type.name+"."+name+desc));
    }
    private static boolean calls(MethodNode node,String name) {
        return Arrays.stream(node.instructions.toArray()).anyMatch(i->i instanceof MethodInsnNode m&&name.equals(m.name));
    }
    @Test void realOptionalJarExposesAllReflectedDescriptorsAndColumnHeights() throws Exception {
        var path=System.getenv("MOZU_LOSTCITIES_JAR");
        assumeTrue(path!=null&&!path.isBlank(),"Set MOZU_LOSTCITIES_JAR to audit the optional integration");
        assertEquals("1a473ca9e7a1040d5e3b402a42eddd7b2fc34a5f270f9c6d0c604f0c0faa8009",
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(Path.of(path)))));
        try(var jar=new JarFile(path)){
            var cities=type(jar,"LostCities");
            assertTrue(cities.methods.stream().flatMap(m->Arrays.stream(m.instructions.toArray()))
                    .anyMatch(i->i instanceof LdcInsnNode c&&"getLostCities".equals(c.cst)));
            require(type(jar,"api/ILostCities"),"getLostInfo","(Lnet/minecraft/world/level/Level;)Lmcjty/lostcities/api/ILostCityInformation;");
            var info=type(jar,"LostCitiesImp$LostCityInformation");
            require(info,"dimensionInfo","()Lmcjty/lostcities/worldgen/IDimensionInfo;");
            assertTrue(calls(require(info,"getChunkInfo","(II)Lmcjty/lostcities/api/ILostChunkInfo;"),"getBuildingInfo"));
            var source=type(jar,"worldgen/DefaultDimensionInfo");
            require(source,"getSeed","()J");require(source,"getType","()Lnet/minecraft/resources/ResourceKey;");
            require(source,"getWorld","()Lnet/minecraft/world/level/WorldGenLevel;");
            var chunk=type(jar,INFO);
            for(String name:List.of("getCityLevel","getNumFloors","getNumCellars","getRuinLevel","getRailLevel","getHighwayXLevel","getHighwayZLevel"))
                require(chunk,name,"()I");
            var ground=require(chunk,"getCityGroundLevel","()I");
            assertTrue(Arrays.stream(ground.instructions.toArray()).anyMatch(i->i instanceof IntInsnNode c&&c.operand==6));
            assertTrue(calls(require(chunk,"getMaxHeight","()I"),"getCityGroundLevel"));
            require(chunk,"isCity","()Z");require(chunk,"doesRoadExtendTo","()Z");
            require(chunk,"getBuildingId","()Lnet/minecraft/resources/ResourceLocation;");
            require(chunk,"getRailType","()Lmcjty/lostcities/api/RailChunkType;");
            require(chunk,"getMultiBuildingInfo","()Lmcjty/lostcities/api/ILostChunkInfo$MultiBuildingInfo;");
            var multi=type(jar,"api/ILostChunkInfo$MultiBuildingInfo");
            for(String name:List.of("offsetX","offsetZ","w","h"))require(multi,name,"()I");
            require(multi,"buildingType","()Lnet/minecraft/resources/ResourceLocation;");
            assertTrue(chunk.fields.stream().anyMatch(f->f.name.equals("streetType")&&(f.access&Opcodes.ACC_PUBLIC)!=0
                    &&f.desc.equals("Lmcjty/lostcities/"+INFO+"$StreetType;")));
            var streets=type(jar,INFO+"$StreetType");
            for(var key:List.of("PARK","NORMAL","FULL"))assertTrue(streets.fields.stream().anyMatch(f->f.name.equals(key)));
        }
    }
    @Test void noDirectLostCitiesLinkOrChunkRequestOrInventoryRead() throws Exception {
        for(var type:List.of(CityMetadata.class,CityBlocks.class,CitySurvey.class,CityCommands.class,
                CityTiming.class,SkylineReport.class,SkylineHooks.class,RoofBook.class,RoofPriority.class,RoofSite.class,
                RoofCoverage.class,CityRoofs.Inbox.class,CityRoofs.Recent.class,CityRoofs.class,
                dev.expedition.bridge.worldgen.EntranceRetries.class)){
            var cls=new ClassNode();
            try(var in=type.getResourceAsStream("/"+type.getName().replace('.','/')+".class")){
                new ClassReader(in).accept(cls,ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
            }
            for(var method:cls.methods)for(var step:method.instructions)if(step instanceof MethodInsnNode call){
                assertFalse(call.owner.startsWith("mcjty/lostcities/"));
                assertFalse(Set.of("getChunk","getChunkAt","getBlockEntity","getItem","setBlock","setItem","addFreshEntity")
                        .contains(call.name),call.owner+"."+call.name);
                if(call.name.equals("getBlockState"))assertEquals("net/minecraft/world/level/chunk/LevelChunk",call.owner);
            }
        }
    }
}
