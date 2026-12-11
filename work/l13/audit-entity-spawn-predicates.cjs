// Read-only entity spawn predicate audit: for each entity class in a JAR this script
// prints whether the entity registers a SpawnPlacements rule, which MCreator procedure the
// spawn predicate delegates to, and the condition features referenced by that predicate
// (dimension, time of day, light, biome tags, game rules, fluids). Never executes mod code.
//
// Usage: node audit-entity-spawn-predicates.cjs <jarPath> [--ids a,b,c]
// Without --ids it audits every entity class that registers SpawnPlacements.
const {execFileSync}=require('node:child_process');
const {archive}=require('./audit-lib.cjs');

const jarPath=process.argv[2];
if(!jarPath){console.error('usage: node audit-entity-spawn-predicates.cjs <jarPath> [--ids a,b,c]');process.exit(2);}
const idsArg=process.argv.indexOf('--ids');
const onlyIds=idsArg>=0?new Set(process.argv[idsArg+1].split(',')):null;

const jar=archive(jarPath);
const classes=jar.names.filter(n=>n.endsWith('.class')&&!n.includes('$'));
const entityClasses=classes.filter(n=>/\/entity\//.test(n));
const procedureClasses=classes.filter(n=>/\/procedures\//.test(n));

function clsName(entry){return entry.replace(/\//g,'.').replace(/\.class$/,'');}
function javap(cls){
  try{return execFileSync('javap',['-p','-c','-cp',jarPath,cls],{encoding:'utf8',maxBuffer:128*1024*1024,stdio:['ignore','pipe','ignore']});}
  catch(e){return '';}
}
function pascal(id){return id.split('_').map(s=>s[0].toUpperCase()+s.slice(1)).join('');}
function entityClassFor(id){
  const want=pascal(id)+'Entity';
  const hit=entityClasses.find(e=>clsName(e).endsWith('.'+want)||clsName(e).split('.').pop().toLowerCase()===want.toLowerCase());
  return hit?clsName(hit):null;
}
function features(text){
  const f=[];
  if(/f_46428_/.test(text))f.push('DIM_OVERWORLD');
  if(/f_46429_/.test(text))f.push('DIM_NETHER');
  if(/f_46430_/.test(text))f.push('DIM_END');
  if(/m_46461_/.test(text))f.push('isDay');
  if(/m_46468_/.test(text))f.push('dayTime');
  if(/m_45524_|m_45517_/.test(text))f.push('light');
  const biomes=[...new Set([...text.matchAll(/\/\/ String (minecraft:is_[a-z_]+|minecraft:has_structure\/[a-z_]+|minecraft:[a-z_]+)/g)].map(m=>m[1]))];
  if(biomes.length)f.push('biomeTags='+biomes.join('|'));
  if(/GameRules/.test(text))f.push('gameRule');
  if(/m_46801_|FluidState|LavaFluid|WaterFluid/.test(text))f.push('fluid');
  if(/m_8055_|BlockState/.test(text))f.push('blockState');
  return f;
}

const ids=onlyIds?[...onlyIds]:null;
const rows=[];
for(const entry of ids?[]:entityClasses){
  const cls=clsName(entry);
  const text=javap(cls);
  if(!text)continue;
  if(!/SpawnPlacements\.m_21754_/.test(text))continue;
  const procRefs=[...new Set([...text.matchAll(/invokestatic\s+#\d+\s+\/\/ Method net\/mcreator\/borninchaosv\/procedures\/([A-Za-z0-9_$]+)\.execute/g)].map(m=>m[1]))];
  const clsFeatures=features(text);
  rows.push({id:'class:'+cls.split('.').pop(),cls,proc:procRefs,features:clsFeatures,procFeatures:procRefs.map(p=>features(javap('net.mcreator.borninchaosv.procedures.'+p)))});
}
if(ids)for(const id of ids){
  const cls=entityClassFor(id);
  if(!cls){console.log(id+' => NO_CLASS');continue;}
  const text=javap(cls);
  const procRefs=[...new Set([...text.matchAll(/invokestatic\s+#\d+\s+\/\/ Method net\/mcreator\/borninchaosv\/procedures\/([A-Za-z0-9_$]+)\.execute/g)].map(m=>m[1]))];
  rows.push({id,cls,spawnPlacements:/SpawnPlacements\.m_21754_/.test(text),proc:procRefs,features:features(text),procFeatures:procRefs.map(p=>features(javap('net.mcreator.borninchaosv.procedures.'+p)))});
}

for(const r of rows){
  if(r.id&&r.id.startsWith('class:'))continue;
  const line=[
    r.id||r.cls.split('.').pop(),
    'SP='+(r.spawnPlacements===false?'NO':(r.spawnPlacements?'YES':'n/a')),
    'proc='+(r.proc.join(',')||'-'),
    'clsF=['+r.features.join(',')+']',
    ...r.procFeatures.map((pf,i)=>'proc'+i+'F=['+pf.join(',')+']')
  ].join('  ');
  console.log(line);
}
if(!ids)console.log('TOTAL with SpawnPlacements: '+rows.length);
