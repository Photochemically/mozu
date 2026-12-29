'use strict';
const {test}=require('node:test');
const assert=require('node:assert/strict');
const {createHash}=require('node:crypto');
const {release}=require('./asset-history.cjs');
const {audit,plans}=require('./relic-forging.cjs');
const {grid}=require('./shelf-workshop.cjs');
const src=require('./economy.cjs').sources();
const full=release(35);
const item=(key,pack=full)=>JSON.parse(pack.files.get('kubejs/data/enigmaticlegacy/recipes/'+key+'.json').content);
const eye=item('extradimensional_eye');
const aux=['create:precision_mechanism','silentgear:tyrian_steel_ingot','silentgear:crimson_steel_ingot','create:sturdy_sheet'];
function cells(r){return [...r.pattern.join('')].map(k=>r.key[k]?.item||'');}

test('all prior non-script payloads survive, including both recipe families, claims and maintenance',()=>{
  const prior=require('../../outputs/联动试用版-v0.34.0/文件清单.json').files;
  assert.deepEqual([...full.files.keys()].sort(),prior.map(e=>e.path).sort());
  for(const row of prior)if(!row.path.endsWith('.js'))
    assert.equal(createHash('sha256').update(full.files.get(row.path).content).digest('hex'),row.sha256,row.path);
  const names=full.files.get('kubejs/client_scripts/expedition_tooltips.js').content;
  for(const command of ['/mozu forge care','/mozu forge fill eye','/mozu service'])assert(names.includes(command));
});

test('the eight optional recipe combinations retain independent targets',()=>{
  for(let mask=0;mask<8;mask++){
    const pack=release(35,{relic_forging:!!(mask&1),advanced_crafting:!!(mask&2),shelf_workshop:!!(mask&4)});
    for(const slot of ['helmet','chestplate','leggings','boots'])
      assert.equal(pack.files.has('kubejs/data/enigmaticlegacy/recipes/etherium_'+slot+'.json'),!!(mask&1));
    assert.equal(pack.files.has('kubejs/data/enigmaticlegacy/recipes/extradimensional_eye.json'),!!(mask&2));
    for(const id of ['sightshelf','sightshelf_t2'])assert.equal(!!pack.recipes['workshop_'+id],!!(mask&4));
  }
});

test('independent bills from the actual 16 armor choices and four sight combinations',()=>{
  const jobs=audit(full,src);
  assert.deepEqual(jobs.map(r=>r.material),aux);
  assert.deepEqual(cells(eye),['','minecraft:phantom_membrane','',aux[2],'minecraft:ender_eye',aux[2],
    'minecraft:gold_nugget',aux[0],'minecraft:gold_nugget']);
  const sight=(id,industry)=>grid(industry?full.recipes['workshop_'+id]:src.read('data/apotheosis/recipes/'+id+'.json'));
  let runs=0;
  for(const job of plans(jobs))for(const lower of [0,1])for(const upper of [0,1]){
    const inputs=sight('sightshelf_t2',upper);
    assert.equal(inputs.splice(4,1,...sight('sightshelf',lower))[0].item,'apotheosis:sightshelf');
    const bill=[...job.craft,...job.consumed,...cells(eye).filter(Boolean),...inputs.map(x=>x.item||x.tag)];
    const count=id=>bill.filter(x=>x===id).length;
    assert.equal(bill.length,28);
    assert.equal(job.ingots,24);
    assert.equal(count('minecraft:ender_eye'),2);
    assert.equal(count('forge:ingots/netherite'),2);
    assert.equal(count('minecraft:potion'),3);
    assert.deepEqual(aux.map(count),[1+2*lower,2*upper,2,0].map((n,i)=>n+Number(job.craft.includes(aux[i]))));
    runs++;
  }
  assert.equal(runs,64);
});

test('every furnace and paired alloy route pays the pinned inputs and yields, with no presumed byproduct',()=>{
  const r=full.recipes;
  const ore='enigmaticlegacy:etherium_ore',metal='enigmaticlegacy:etherium_ingot';
  for(const [path,ticks] of [['etherium_ingot',400],['etherium_ingot_from_blasting',200]]){
    const f=src.read('data/enigmaticlegacy/recipes/'+path+'.json');
    assert.deepEqual(f.ingredient,{item:ore});
    assert.equal(f.result,metal);
    assert.equal(f.cookingtime,ticks);
  }
  const fixed=e=>{
    if(e.item)return e.item;
    const ids=src.tags[e.tag];
    assert.ok(ids?.length,e.tag);
    return ids.find(s=>s.startsWith('minecraft:'))||ids[0];
  };
  const expand=list=>list.flatMap(e=>Array(e.count||1).fill(fixed(e.base_ingredient||e)));
  const shell='silentgear:crushed_shulker_shell',azure='silentgear:azure_electrum_ingot';
  for(const [arc,basin,inputs,out,n,energy,time,heat] of [
    ['etherium_arc',null,[ore],metal,1,102400,200],
    ['tyrian_arc','tyrian_superheated',[shell,aux[2],azure,'minecraft:netherite_scrap'],aux[1],4,153600,200,'superheated'],
    ['crimson_steel_arc','crimson_steel_mixing',[...Array(4).fill('silentgear:crimson_iron_ingot'),'minecraft:blaze_rod','minecraft:blaze_rod','minecraft:magma_cream'],aux[2],1,51200,100,'heated'],
    ['azure_electrum_arc','azure_electrum_mixing',[...Array(4).fill('silentgear:azure_silver_ingot'),'minecraft:gold_ingot','minecraft:gold_ingot','minecraft:ender_pearl'],azure,1,51200,100,'heated']
  ]){
    const a=r[arc];
    assert.deepEqual(expand([a.input,...a.additives]),inputs);
    assert.deepEqual(expand(a.results),Array(n).fill(out));
    assert.deepEqual([a.energy,a.time,a.slag,a.secondaries],[energy,time,undefined,undefined]);
    if(!basin)continue;
    const mix=r[basin];
    assert.deepEqual(expand(mix.ingredients),inputs);
    assert.deepEqual(expand(mix.results),Array(n).fill(out));
    assert.equal(mix.heatRequirement,heat);
    assert.equal(mix.results[0].chance??1,1);
  }
  assert.deepEqual(expand(r.shell_compacting.ingredients),['minecraft:obsidian','minecraft:shulker_shell']);
  assert.deepEqual(expand(r.shell_compacting.results),[shell]);
});
