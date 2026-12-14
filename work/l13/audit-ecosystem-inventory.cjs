// Ecosystem template inventory for the 2026-12-14 monster-ecology extension batch.
// Read-only: parses the locked WDA JAR (structure template entities) and the committed
// content-catalog audit (spawner types). Never executes embedded commands or writes worlds.
// Usage: node work/l13/audit-ecosystem-inventory.cjs
// Output: work/l13/audit/ecosystem-template-inventory-20261214.json
const fs=require('node:fs');
const path=require('node:path');
const {archive,readNbt}=require('./audit-lib.cjs');

const BRIDGE=path.join(__dirname,'bridge');
const JAR=path.join(BRIDGE,'libs','DungeonsArise-1.20.x-2.1.58-release.jar');
const CATALOG=path.join(__dirname,'audit','content-catalog-audit.json');
const OUT=path.join(__dirname,'audit','ecosystem-template-inventory-20261214.json');

// Mirror of EncounterPolicy.NON_HOSTILE (Java): ids that hostile_only drops at II..V.
// Unknown ids are KEPT by the bridge; the same conservative classification applies here.
const NON_HOSTILE=new Set([
  'minecraft:villager','minecraft:wandering_trader','minecraft:iron_golem','minecraft:snow_golem',
  'minecraft:turtle','minecraft:cat','minecraft:ocelot','minecraft:wolf','minecraft:parrot',
  'minecraft:fox','minecraft:panda','minecraft:rabbit','minecraft:horse','minecraft:donkey',
  'minecraft:mule','minecraft:llama','minecraft:trader_llama','minecraft:chicken','minecraft:cow',
  'minecraft:pig','minecraft:sheep','minecraft:goat','minecraft:bee','minecraft:bat',
  'minecraft:axolotl','minecraft:cod','minecraft:salmon','minecraft:pufferfish','minecraft:tropical_fish',
  'minecraft:squid','minecraft:glow_squid','minecraft:dolphin','minecraft:strider','minecraft:mooshroom',
  'minecraft:allay','minecraft:camel','minecraft:frog','minecraft:tadpole','minecraft:sniffer']);
// Vanilla hostile approximation for retained-threat classification; the runtime counts
// net.minecraft.world.entity.Enemy instances, which this static audit approximates.
const HOSTILE=new Set([
  'minecraft:zombie','minecraft:skeleton','minecraft:spider','minecraft:cave_spider','minecraft:creeper',
  'minecraft:witch','minecraft:enderman','minecraft:husk','minecraft:stray','minecraft:drowned',
  'minecraft:zombie_villager','minecraft:illusioner','minecraft:evoker','minecraft:vindicator',
  'minecraft:pillager','minecraft:ravager','minecraft:vex','minecraft:wither_skeleton','minecraft:blaze',
  'minecraft:ghast','minecraft:magma_cube','minecraft:hoglin','minecraft:zoglin','minecraft:piglin',
  'minecraft:piglin_brute','minecraft:guardian','minecraft:elder_guardian','minecraft:slime',
  'minecraft:phantom','minecraft:silverfish','minecraft:endermite','minecraft:shulker']);

const zip=archive(JAR);
const catalog=JSON.parse(fs.readFileSync(CATALOG,'utf8'));
const structures=new Map();
for(const s of catalog.structures){
  if(!s.id.startsWith('dungeons_arise:'))continue;
  if(structures.has(s.id)||!Array.isArray(s.spawnerTypes))throw new Error('Invalid or duplicate WDA catalog entry '+s.id);
  structures.set(s.id,{spawnerTypes:s.spawnerTypes});
}
if(!structures.size)throw new Error('No WDA structures in catalog');
const out={generated:'2026-12-14',schema:1,
  inputs:{wda:zip.sha256,catalog:'content-catalog-audit.json'},
  notes:[
    'Per-template counts: each template counted once across the whole structure folder, NOT per generated assembly. Assemblies repeat/omit templates.',
    'Hostile/droppable classification approximates the runtime keepEntity predicate (NON_HOSTILE mirror + vanilla hostile set); unknown modded ids are kept by the bridge.',
    'Spawner types come from the committed content catalog (unique types per structure, not per-assembly counts).',
    'Planning sweep results are pure planning; runtime placement, assembly composition and natural respawn need the isolated field batches.'
  ],
  structures:{}};
const prefix='data/dungeons_arise/structures/';
for(const name of zip.names){
  if(!name.startsWith(prefix)||!name.endsWith('.nbt'))continue;
  const parts=name.slice(prefix.length).split('/');
  if(parts.length!==2)continue;
  const [structure,file]=parts;
  const nbt=readNbt(zip.read(name));
  const entities={};
  for(const e of nbt.entities||[]){
    const id=(e.nbt&&e.nbt.id)||'unknown';
    entities[id]=(entities[id]||0)+1;
  }
  let node=out.structures[structure];
  if(!node){node={templates:{},totals:{},droppableSlots:{},hostileThreats:{},spawnerTypes:[]};out.structures[structure]=node;}
  if(Object.keys(entities).length)node.templates[file.replace('.nbt','')]=entities;
  for(const [id,count] of Object.entries(entities)){
    node.totals[id]=(node.totals[id]||0)+count;
    if(NON_HOSTILE.has(id))node.droppableSlots[id]=(node.droppableSlots[id]||0)+count;
    else if(HOSTILE.has(id))node.hostileThreats[id]=(node.hostileThreats[id]||0)+count;
  }
}
// Template directories are bare paths. Join by full ID, and reject partial evidence too.
const matched=new Set();
for(const [name,profile] of Object.entries(out.structures)){
  const id='dungeons_arise:'+name;
  const meta=structures.get(id);
  if(!meta)continue; // Auxiliary template folders have no standalone structure ID.
  profile.spawnerTypes=meta.spawnerTypes;
  matched.add(id);
}
const missing=[...structures.keys()].filter(id=>!matched.has(id));
if(missing.length)throw new Error('Missing WDA template folders: '+missing.join(', '));
out.coverage={catalogStructures:matched.size,withSpawnerTypes:[...matched].filter(id=>structures.get(id).spawnerTypes.length).length};
if(!out.coverage.withSpawnerTypes)throw new Error('Locked catalog has no spawner evidence');
fs.writeFileSync(OUT,JSON.stringify(out,null,1));
const slots=Object.entries(out.structures).filter(([,s])=>Object.keys(s.droppableSlots).length).map(([k,s])=>k+' '+JSON.stringify(s.droppableSlots));
console.log('structures:',Object.keys(out.structures).length,'with droppable slots:',slots.length);
console.log(slots.join('\n'));
console.log('wrote',OUT);
