'use strict';
// Read-only price coverage for the natural WDA structures without selectable layouts.
// Do not add together tables: the graph is a union of possible pieces, not a generated building.
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {inputs}=require('../loot-budget/stages.cjs');
const {measure}=require('../loot-budget/budget.cjs');
const {pricing}=require('../loot-budget/large/pricing.cjs');
const {archive}=require('../audit-lib.cjs');
const catalog=require('../audit/content-catalog-audit.json');
const original=require('../bridge/src/main/resources/b4/settlement-v1.json');
const tiers=require('../bridge/src/main/resources/b4/tiers-v1.json');
const file=path.join(__dirname,'reserve-loot.json');
const estimates={};
function band(n,words){
  for(const key of words.split(' '))estimates['minecraft:'+key]=n;
}
// Proposal only. One point is 36 units. Use the existing iron and bone equivalents.
const iron=original.items['minecraft:iron_ingot'].cost;
band(3,'crimson_roots azalea_leaves rose_bush');
band(9,'granite blackstone basalt glow_lichen red_wool');
band(18,'cooked_porkchop crimson_nylium crimson_fungus pumpkin');
band(36,'sugar magma_block soul_sand glowstone');
band(72,'soul_lantern');
band(96,'spruce_wood'); // four logs per three, eight sticks per log
band(3*original.items['minecraft:bone'].cost,'bone_block');
band(iron+2*iron/9,'chain');
band(180,'blaze_rod');
band(207,'brewing_stand');
band(288,'piglin_banner_pattern skeleton_skull');
band(31*iron,'anvil');

function generate(observe){
  const jar=archive(path.join(__dirname,'../bridge/libs/DungeonsArise-1.20.x-2.1.58-release.jar'));
  assert.equal(jar.sha256,catalog.inputs.wda.sha256);
  const natural=new Set(jar.names.filter(k=>/^data\/dungeons_arise\/worldgen\/structure_set\/.*\.json$/.test(k))
    .flatMap(k=>JSON.parse(jar.read(k)).structures.map(e=>e.structure)));
  const dir=path.join(__dirname,'../bridge/src/main/resources/data/expedition_bridge/expedition_dungeons');
  const active=new Set(fs.readdirSync(dir).filter(f=>f.endsWith('.json'))
    .map(f=>JSON.parse(fs.readFileSync(path.join(dir,f),'utf8')).target));
  const economic=pricing().economic,seen=new Map();
  function value(id){
    const fixed=original.items[id]??tiers.items[id],prior=fixed?null:economic(id);
    // An old ornamental zero does not mean a delivered head costs nothing.
    const source=fixed?'runtimeDictionary':prior>0?'economicModel':'proposal';
    const units=fixed?.cost??(prior>0?prior*36:estimates[id]);
    assert.ok(Number.isFinite(units)&&units>0,id);
    seen.set(id,{source,price36:units});
    return units/36;
  }
  const variants=inputs().map(t=>measure(t,value)),round=x=>+x.toFixed(6);
  const maps={};
  for(const spec of catalog.structures){
    if(!natural.has(spec.id)||active.has(spec.id))continue;
    assert.ok(!tiers.targets[spec.id]);
    const entries={};
    for(const root of spec.lootTables){
      assert.ok(jar.names.includes('data/'+root.replace(':','/loot_tables/')+'.json'));
      const results=variants.map(m=>m(root));
      const possible=new Set(results.flatMap(r=>[...r.items.keys()]));
      if(observe)observe(spec.id,root,new Map([...possible].map(id=>[id,seen.get(id).price36])));
      const expected=results.map(v=>round(Object.values(v.points).reduce((sum,n)=>sum+n,0)));
      const groups=['apex','growth','artifact','gear'];
      const risks=[...possible].filter(id=>groups.includes((original.items[id]??tiers.items[id])?.group)
        ||tiers.restricted.includes(id)).sort();
      entries[root]={expectedBasePoints:expected,rareOrRestricted:risks,
        looseDiamonds:results.map(v=>round(v.items.get('minecraft:diamond')?.expected??0)),
        hitByClass:results.map(v=>Object.fromEntries(groups.map(key=>[key,round(v.hit[key])]))),
        proposed:[...possible].filter(k=>seen.get(k).source==='proposal').sort()};
    }
    maps[spec.id]=entries;
  }
  const used=Object.fromEntries([...seen].filter(([,v])=>v.source==='proposal').sort(([a],[b])=>a.localeCompare(b,'en'))
    .map(([id,v])=>[id,v.price36]));
  assert.deepEqual(used,estimates);
  const sources={};
  for(const {source} of seen.values())sources[source]=(sources[source]||0)+1;
  return {schema:1,installed:false,runtimeVerified:false,variants:['withoutOptionalTags','withOptionalTags'],
    sources,proposed36:used,maps};
}
module.exports={generate,file};
if(require.main===module){
  const report=generate();
  if(process.argv[2]==='--write')fs.writeFileSync(file,JSON.stringify(report,null,2)+'\n');
  console.log(report.sources,Object.keys(report.maps).length,Object.values(report.maps).flatMap(Object.keys).length);
}
