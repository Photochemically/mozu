'use strict';
// Verify against local originals. The optional resource pack stays in build/
// and must not be distributed with the integration scripts.
const fs=require('node:fs'), path=require('node:path'), os=require('node:os');
const assert=require('node:assert/strict');
const {spawnSync}=require('node:child_process');
const {checkedJar,manifest}=require('../localization/assemble-module.cjs');
const folder='assets/born_in_chaos_v1/animations/';
const tail=[['tail','4.0',1,0]];
const targets=new Map([
  ['babyskeleton',['idle',tail]],['babyskeletondeamon',['idle',tail]],
  ['boneimp',['idle',tail]],
  ['scarletpersecutor',['attack',[['right_arm','0.8333',0,-81],['left_arm','0.8333',0,-85]]]]
]);

function repair(name,raw) {
  const [clip,points]=targets.get(name);
  const source=JSON.parse(raw), expected=structuredClone(source);
  for(const [bone,time,axis,pose] of points) {
    const rotation=expected.animations[clip].bones[bone].rotation;
    assert.equal(rotation[time].vector[axis],'-');
    assert.equal(rotation['0.0'].vector[axis],pose);
    if(clip==='attack')assert.equal(rotation['0.5'].vector[axis],pose);
    rotation[time].vector[axis]=pose;
  }
  // Preserve original whitespace and all other values, including expressions.
  let index=0;
  const text=raw.replace(/"-"/g,()=>String(points[index++][3]));
  assert.equal(index,points.length);
  assert.deepEqual(JSON.parse(text),expected,'unexpected replacement location or order');
  return {name,clip,text,before:source.animations,after:expected.animations};
}

function compare(gecko,geckoFile,rows) {
  const libs=process.env.MOZU_MC_LIBRARIES||path.join(process.env.APPDATA,'.minecraft/libraries');
  const srg=process.env.MOZU_FORGE_SRG_JAR||path.resolve(__dirname,'../../l13/gradle-cache/caches/forge_gradle/minecraft_user_repo/net/minecraftforge/forge/1.20.1-47.4.10/forge-1.20.1-47.4.10-srg.jar');
  const cp=[geckoFile,srg,...[
    'com/google/code/gson/gson/2.10/gson-2.10.jar',
    'it/unimi/dsi/fastutil/8.5.9/fastutil-8.5.9.jar',
    'com/google/guava/guava/31.1-jre/guava-31.1-jre.jar',
    'org/apache/commons/commons-lang3/3.12.0/commons-lang3-3.12.0.jar',
    'org/joml/joml/1.10.5/joml-1.10.5.jar',
    'com/mojang/datafixerupper/6.0.8/datafixerupper-6.0.8.jar',
    'com/mojang/logging/1.1.1/logging-1.1.1.jar',
    'org/slf4j/slf4j-api/2.0.1/slf4j-api-2.0.1.jar'
  ].map(p=>path.join(libs,p))];
  for(const f of cp)assert(fs.statSync(f).isFile(),f);
  const temp=fs.mkdtempSync(path.join(os.tmpdir(),'mozu-gecko-'));
  const lib=path.join(temp,'mclib-20.jar');
  try {
    fs.writeFileSync(lib,gecko.read('META-INF/jarjar/mclib-20.jar'),{flag:'wx'});
    const command=process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin','java'):'java';
    const probe=spawnSync(command,['-cp',[...cp,lib].join(path.delimiter),path.join(__dirname,'VerifyGecko.java')],
      {cwd:temp,input:JSON.stringify(rows.map(({name,clip,before,after})=>({name,clip,before,after}))),encoding:'utf8'});
    if(probe.error)throw probe.error;
    // The pinned math parser prints a stack trace before throwing each expected exception.
    assert.equal(probe.status,0,probe.stderr);
    assert.equal((probe.stderr.match(/Given object couldn't be converted to value! -\r?$/gm)||[]).length,rows.length,probe.stderr);
    const result=probe.stdout;
    assert.deepEqual(result.trim().split(/\r?\n/),rows.map(r=>r.name+' '+r.clip+' MolangException -> '+Object.keys(r.before).length));
    return result.trim();
  } finally {
    fs.rmSync(lib,{force:true});
    fs.rmdirSync(temp);
  }
}
function prepare(rows) {
  const build=path.resolve(__dirname,'../../l13/bridge/build');
  fs.mkdirSync(build,{recursive:true});
  const root=fs.mkdtempSync(path.join(build,'mozu-gecko-'));
  fs.mkdirSync(path.join(root,folder),{recursive:true});
  for(const row of rows) {
    const file=path.join(root,folder,row.name+'.animation.json');
    fs.writeFileSync(file,row.text,{flag:'wx'});
    assert.equal(fs.readFileSync(file,'utf8'),row.text);
  }
  fs.writeFileSync(path.join(root,'pack.mcmeta'),JSON.stringify({pack:{
    pack_format:15,description:'混沌诞生 1.7.5 动画末帧修复 · 本地验证'
  }}),{flag:'wx'});
  return root;
}
if(require.main===module) {
  const action=process.argv[2]||'check';
  assert(['check','prepare'].includes(action),'use check or prepare');
  assert(process.env.MOZU_MODS_DIR,'set MOZU_MODS_DIR to the pinned mods directory');
  const dir=path.resolve(process.env.MOZU_MODS_DIR);
  const pin=prefix=>manifest.find(k=>k.file.startsWith(prefix));
  const geo=pin('geckolib-'), gecko=checkedJar(dir,geo), bic=checkedJar(dir,pin('born_in_chaos_'));
  const rows=Array.from(targets.keys(),name=>repair(name,bic.read(folder+name+'.animation.json').toString('utf8')));
  console.log(compare(gecko,path.join(dir,geo.file),rows));
  if(action==='prepare')console.log(prepare(rows));
}
module.exports={repair};
