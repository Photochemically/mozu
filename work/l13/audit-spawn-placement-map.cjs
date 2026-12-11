// Read-only vanilla spawn placement map: resolves each EntityType field in the
// SpawnPlacements static registration to its predicate method and reports the condition
// families the predicate references (light, dimension, water, biome, time, structure).
// Never executes game code.
//
// Usage: node audit-spawn-placement-map.cjs <joinedJar> <srgToOfficialTsrg> [--all]
// Without --all only monster-category entities are reported.
const {execFileSync}=require('node:child_process');
const fs=require('node:fs');

const jarPath=process.argv[2];
const tsrgPath=process.argv[3];
const all=process.argv.includes('--all');
if(!jarPath||!tsrgPath){console.error('usage: node audit-spawn-placement-map.cjs <joinedJar> <srgToOfficialTsrg> [--all]');process.exit(2);}

function javap(args){try{return execFileSync('javap',args,{encoding:'utf8',maxBuffer:128*1024*1024,stdio:['ignore','pipe','ignore']});}catch(e){return '';}}
function javapc(cls){return javap(['-p','-c','-cp',jarPath,cls]);}
function javapv(cls){return javap(['-p','-v','-cp',jarPath,cls]);}

// 1. EntityType field map f_XXX -> official name from the tsrg file.
const fieldMap=new Map();
let inEntityType=false;
for(const line of fs.readFileSync(tsrgPath,'utf8').split(/\r?\n/)) {
  if(line.startsWith('\t')) {
    if(inEntityType){
      const m=line.match(/^\t(f_[0-9]+_) ([A-Z_]+)$/);
      if(m)fieldMap.set(m[1],m[2]);
    }
  } else {
    inEntityType=line==='net/minecraft/world/entity/EntityType net/minecraft/world/entity/EntityType';
  }
}

// 2. Parse SpawnPlacements <clinit>: pairs of getstatic EntityType.f_XXX + invokedynamic #N.
const c=javapc('net.minecraft.world.entity.SpawnPlacements');
const clinitStart=c.indexOf('static {}');
const clinitEnd=c.indexOf('\n  public',clinitStart)>0?c.indexOf('\n  public',clinitStart):c.length;
const clinit=c.slice(clinitStart,clinitEnd);
const v=javapv('net.minecraft.world.entity.SpawnPlacements');
const bmStart=v.indexOf('BootstrapMethods:');
const bmText=v.slice(bmStart);
const bootstrapRefs=new Map();
{
  let idx=0;
  const blocks=bmText.split(/\n  [0-9]+: /).slice(1);
  for(const block of blocks){
    const refs=[...block.matchAll(/REF_invokeStatic ([^ ]+)\.(m_[0-9]+_):/g)];
    if(refs.length)bootstrapRefs.set(idx,refs[refs.length-1][1]+'.'+refs[refs.length-1][2]);
    idx++;
  }
}
const pairs=[...clinit.matchAll(/getstatic\s+#\d+\s+\/\/ Field net\/minecraft\/world\/entity\/EntityType\.(f_[0-9]+_):/g)]
  .map(m=>({field:m[1],idx:m.index}));
const invokes=[...clinit.matchAll(/invokedynamic\s+#\d+,\s+\d+\s+\/\/ InvokeDynamic #(\d+):/g)].map(m=>({slot:+m[1],idx:m.index}));
const placements=[];
for(const p of pairs){
  const inv=invokes.filter(i=>i.idx>p.idx).sort((a,b)=>a.idx-b.idx)[0];
  if(!inv)continue;
  const ref=bootstrapRefs.get(inv.slot);
  placements.push({field:p.field,name:fieldMap.get(p.field)||p.field,target:ref||('slot'+inv.slot)});
}

// 3. Feature detection on the predicate body plus same-owner private static helpers it calls.
function features(ownerMethod){
  const dot=ownerMethod.lastIndexOf('.');
  const owner=ownerMethod.slice(0,dot),method=ownerMethod.slice(dot+1);
  const text=javapc(owner);
  const bodies=[];
  const seen=new Set();
  function addBody(mn){
    if(seen.has(mn))return;seen.add(mn);
    const start=text.indexOf(' '+mn+'(');
    if(start<0)return;
    const tail=text.slice(start);
    const next=tail.search(/\n  (?:public|private|protected|static)/);
    const slice=next>0?tail.slice(0,next):tail;
    bodies.push(slice);
    // one level of same-owner static helpers
    const helper=new RegExp('invokestatic\\s+#\\d+\\s+\\/\\/ Method (?:(?:'+owner.replace(/[.*+?^${}()|[\]\\]/g,'\\$&')+')\\.)?(m_[0-9]+_):','g');
    for(const m of slice.matchAll(helper))addBody(m[1]);
  }
  addBody(method);
  const body=bodies.join('\n');
  const f=[];
  if(/f_46428_/.test(body))f.push('DIM_OVERWORLD');
  if(/f_46429_/.test(body))f.push('DIM_NETHER');
  if(/f_46430_/.test(body))f.push('DIM_END');
  if(/m_45524_|m_45517_/.test(body))f.push('light');
  if(/m_46801_/.test(body))f.push('water');
  if(/m_204166_|TagKey|Biome/.test(body))f.push('biome');
  if(/m_46461_|m_46468_/.test(body))f.push('time');
  if(/Structure|m_20262_/.test(body))f.push('structure');
  if(/Difficulty/.test(body))f.push('difficulty');
  if(/m_46861_|LavaFluid|m_7474_/.test(body))f.push('fluid');
  return f;
}

const seen=new Set();
for(const p of placements){
  if(!p.target)continue;
  if(!all && !/monster\//.test(p.target) && p.name==='UNKNOWN')continue;
  const key=p.field+'|'+p.target;
  if(seen.has(key))continue;seen.add(key);
  console.log(p.name+' <- '+p.target+' ['+features(p.target).join(',')+']');
}
