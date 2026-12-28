'use strict';
const {test}=require('node:test'),assert=require('node:assert/strict');
const {createHash}=require('node:crypto'),path=require('node:path'),fs=require('node:fs');
const {assemble}=require('./build.cjs'), config=require('./config.json');
const {sources,contract}=require('./economy.cjs');
const {archive}=require('../l13/audit-lib.cjs');
const built=assemble(), mod=built.modules.find(row=>row.id==='gear_specialties');
const {rules}=contract(built,'weaves');
const off=(...keys)=>assemble({...config,modules:{...config.modules,...Object.fromEntries(keys.map(k=>[k,false]))}});
const file=sources().files.find(f=>f.startsWith('silent-gear-'));
const jar=archive(path.join(process.env.MOZU_MODS_DIR,file));
const original=k=>JSON.parse(jar.read('data/silentgear/'+k+'.json'));
const slots=['grip','binding','tip','rod','coating','lining'];
const name=k=>'silentgear:'+k;

test('optional part effects preserve all existing recipes, material stats, armor rules, prices and reviewed icons',()=>{
  const built=off('limbo_trial','relic_forging','master_materials','advanced_crafting','precision_finishing');
  const old=off('limbo_trial','relic_forging','master_materials','advanced_crafting','precision_finishing','gear_specialties');
  const previous=require('../../outputs/联动试用版-v0.20.0/文件清单.json').files;
  assert.deepEqual([...old.files.keys()].sort(),previous.map(f=>f.path).sort());
  for(const f of previous)if(f.path.includes('/data/') || f.path.endsWith('.png'))
    for(const p of [old,built])
      assert.equal(createHash('sha256').update(p.files.get(f.path).content).digest('hex'),require('./asset-history.cjs').expected(f),f.path);
  assert.deepEqual([...built.files.keys()].filter(k=>!old.files.has(k)),['kubejs/data/expedition/expedition_exchange/weaves.json']);
  assert(!old.files.get('kubejs/client_scripts/expedition_tooltips.js').content.includes('/mozu gear parts'));
  assert.deepEqual(contract(off('armor_sets'),'weaves').rules,rules);
});

test('all material/slot tokens use actual material definitions, including the rod substitute',()=>{
  assert.equal(rules.length,30);
  assert.equal(rules.filter(r=>r.parts.length===2).length,14);
  const used=new Set();
  for(const row of rules)for(const token of row.parts){
    const [slot,id]=token.split('/');
    assert(Object.hasOwn(built.materials[id].stats,slot),token);
    used.add(id);
  }
  assert.deepEqual([...used].sort(),Object.keys(built.materials).sort());
  assert.equal(built.materials.mutant_bone.crafting_items.subs.rod.item,'mutantmonsters:mutant_skeleton_limb');
  assert.deepEqual(rules,mod.resources['kubejs/data/expedition/expedition_exchange/weaves.json'].rules);
});

test('omitting optional materials prunes both single and paired benefits without disabling other rules',()=>{
  for(const feature of ['otherworld_parts','rose_tip','dark_lining','mutant_parts']){
    const subset=off(feature,'jei_information');
    const removed=Object.keys(built.modules.find(m=>m.id===feature).materials);
    const expected=rules.filter(r=>!r.parts.some(part=>removed.includes(part.split('/')[1])));
    assert(expected.length>0 && expected.length<rules.length);
    assert.deepEqual(contract(subset,'weaves').rules,expected);
  }
  assert.deepEqual(contract(assemble({version:'0.21.0',modules:{gear_specialties:true}}),'weaves').rules,[]);
});

test('all six compound parts match the pinned templates, ingredient types and part scopes',()=>{
  for(const id of slots){
    const entry=original('silentgear_parts/'+id), recipe=original('recipes/part/'+id);
    assert.equal(entry.type,'silentgear:compound_part');
    assert.equal(entry.part_type,name(id));
    assert.equal(entry.crafting_item.item,name(id));
    assert.equal(entry.gear_type,id==='lining'?'armor':id==='coating'?'all':'tool');
    if(id==='coating')assert.deepEqual(entry.availability.gear_blacklist,['elytra']);
    assert.equal(recipe.type,entry.type);
    assert.equal(recipe.result.item,name(id));
    assert.equal(recipe.ingredients.length,id==='rod'?3:2);
    assert.equal(recipe.ingredients[0].type,'silentgear:blueprint');
    for(const mat of recipe.ingredients.slice(1))assert.deepEqual(mat,{type:'silentgear:material',part_type:name(id)});
  }
});

test('all seven exact finished items have the intended main component and tool rod requirement',()=>{
  const ids=['pickaxe','shovel','hoe','helmet','chestplate','leggings','boots'];
  assert.deepEqual(Object.keys(mod.tooltips).sort(),ids.map(name).sort());
  for(const id of ids){
    const craft=original('recipes/gear/'+id);
    assert.equal(craft.type,'silentgear:gear_crafting');
    assert.equal(craft.result.item,name(id));
    const main=craft.ingredients[0].item;
    const entry=original('silentgear_parts/'+main.split(':')[1]);
    assert.equal(entry.crafting_item.item,main);
    assert.equal(entry.part_type,'silentgear:main');
    assert.equal(entry.gear_type,id);
    assert.equal(craft.ingredients.some(i=>i.part_type==='silentgear:rod'),ids.indexOf(id)<3);
  }
});

test('pinned compound data, display, opt-out and no extra pages or forced tick loop',()=>{
  assert.deepEqual(Object.keys(mod.jeiInfo).sort(),slots.map(name).sort());
  for(const id of slots.map(name)){
    assert(built.jeiInfo.get(id).lines.some(line=>line.includes('/mozu gear parts')));
    assert(!off('jei_information').jeiInfo.has(id));
  }
  assert.equal(built.book.pages.length,99);
  assert(JSON.stringify(built.book.pages).includes('/mozu gear parts bag'));
  const src=name=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange/'+name+'.java'),'utf8');
  for(const cls of ['PartGuide','SilentParts','PartEffects','Weaves']){
    assert.doesNotMatch(src(cls),/setTag\(|setDamageValue\(|setHealth\(|setItemSlot\(|recalculateStats\(|TickEvent|setCanceled\(/);
  }
  const part=src('SilentParts');
  for(const key of ['SGear_Data','Construction','Parts','Materials','ID','Count'])assert(part.includes('"'+key+'"'));
  for(const [cls,keys] of Object.entries({'util/GearData':['SGear_Data','Construction','Parts'],
    'gear/part/PartData':['ID','Item'],'item/CompoundPartItem':['Materials'],
    'api/material/MaterialList':['Count'],'gear/material/MaterialInstance':['ID']})){
    const raw=jar.read('net/silentchaos512/gear/'+cls+'.class');
    for(const key of keys)assert(raw.includes(Buffer.concat([Buffer.from([1,0,key.length]),Buffer.from(key)])),key);
  }
});
