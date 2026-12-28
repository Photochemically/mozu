'use strict';
const {test}=require('node:test'),assert=require('node:assert/strict');
const {createHash}=require('node:crypto'),{execFileSync}=require('node:child_process'),path=require('node:path');
const {assemble}=require('./build.cjs'), config=require('./config.json');
const {sources,contract}=require('./economy.cjs');
const src=sources(), built=assemble(), mod=built.modules.find(row=>row.id==='armor_sets');
const {sets}=contract(built,'suits');
const off=(...keys)=>assemble({...config,modules:{...config.modules,...Object.fromEntries(keys.map(k=>[k,false]))}});
const gear='com.simibubi.create.content.equipment.armor.';
function code(prefix,name){
  const file=src.files.find(f=>f.startsWith(prefix));
  assert(file,prefix);
  const exe=process.platform==='win32'?'javap.exe':'javap';
  return execFileSync(process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin',exe):exe,
    ['-p','-c','-classpath',path.join(process.env.MOZU_MODS_DIR,file),name],{encoding:'utf8'}).replaceAll('\r','');
}

test('optional suits leave 0.19 recipes, materials, prices, payouts and art untouched',()=>{
  const prior=require('../../outputs/联动试用版-v0.19.0/文件清单.json').files;
  const built=off('limbo_trial','relic_forging','master_materials','advanced_crafting','precision_finishing');
  const old=off('limbo_trial','relic_forging','master_materials','advanced_crafting','precision_finishing','armor_sets','gear_specialties');
  assert.deepEqual([...old.files.keys()].sort(),prior.map(f=>f.path).sort());
  for(const f of prior)if(f.path.includes('/data/') || f.path.endsWith('.png'))
    for(const p of [old,built])
      assert.equal(createHash('sha256').update(p.files.get(f.path).content).digest('hex'),require('./asset-history.cjs').expected(f),f.path);
  assert.deepEqual([...built.files.keys()].filter(k=>!old.files.has(k)),['kubejs/data/expedition/expedition_exchange/suits.json','kubejs/data/expedition/expedition_exchange/weaves.json']);
  for(const f of ['recipes','items','materials'])assert.deepEqual(old[f],built[f]);
  for(const id of Object.keys(mod.jeiInfo))assert(!old.jeiInfo.has(id));
  assert(!old.files.get('kubejs/client_scripts/expedition_tooltips.js').content.includes('/mozu gear set'));
  assert(!old.book.pages.join('').includes('防具混搭'));
  for(const feature of ['arcane_tempering','relic_workshop','industrial_service','master_books','jei_information'])
    assert.deepEqual(contract(off(feature),'suits').sets,sets);
});

test('all twenty-four items have original recipes and the correct service or component route',()=>{
  const upgrades=new Set(contract(built,'tempering').rules.flatMap(r=>r.enchantment==='minecraft:unbreaking'?r.targets:[]));
  const relics=contract(built,'relics');
  for(const r of relics.upgrades.filter(r=>r.enchantment==='minecraft:unbreaking'))
    for(const {family} of relics.sets)for(const slot of r.slots)upgrades.add(family+'_'+slot);
  const faraday=contract(built,'service').service.find(o=>o.material==='immersiveengineering:wire_aluminum');
  assert.equal(upgrades.size,20);
  assert.equal(faraday.targets.length,4);
  assert.deepEqual([...upgrades,...faraday.targets].sort(),Object.keys(mod.tooltips).sort());
  const paths={create:'crafting/appliances/',immersiveengineering:'crafting/',dimdoors:'tesselating/',enigmaticlegacy:''};
  for(const key of Object.keys(mod.tooltips)) {
    const [owner,id]=key.split(':');
    const recipe=src.read('data/'+owner+'/recipes/'+paths[owner]+id+'.json');
    assert.equal(recipe.result.item,key);
    if(key.startsWith('create:netherite_diving_')) {
      assert.equal(recipe.type,'minecraft:smithing_transform');
      assert.equal(recipe.base.item,key.replace('netherite','copper'));
    }
    if(key.includes('armor_faraday_'))assert.equal(recipe.key.x.tag,'forge:plates/aluminum');
  }
});

test('displayed values and navigation cover the exact combinations, including Faraday maintenance',()=>{
  const labels=['10%','0.5 格','16%','16%','4%','2 格','+1'];
  const pages=built.book.pages.map(p=>JSON.parse(p));
  assert.deepEqual(sets.map(s=>s.pair),[10,50,16,16,4,2,1]);
  assert(pages.length<100);
  for(const {extra=[]} of pages)for(const link of extra.filter(l=>l.text.startsWith('\n› '))){
    const target=pages[Number(link.clickEvent.value)-1];
    assert.equal(target.extra[0].text,link.text.slice(3));
  }
  for(const [k,set] of sets.entries()){
    const rows=Object.entries(mod.tooltips).filter(([key])=>key.startsWith(set.family+'_'));
    assert.equal(rows.length,set.family.endsWith('diving')?2:4);
    for(const [,lines] of rows)assert(lines[0].includes(labels[k]));
  }
  for(const lines of Object.values(mod.jeiInfo))assert(lines.join('').includes('半耐久'));
  assert(mod.guidePages[1].includes('法拉第服'));
});

test('Faraday rejects books, has zero enchantability and checks all four pieces at low voltage',()=>{
  const armor='blusunrize.immersiveengineering.common.items.FaradaySuitItem';
  const ie=code('ImmersiveEngineering-',armor);
  assert.match(ie,/boolean isBookEnchantable\([^\n]+\n\s+Code:\s+0: iconst_0\s+1: ireturn/);
  assert.match(ie,/double 1\.75d[\s\S]+ior[\s\S]+bipush\s+15[\s\S]+fconst_0[\s\S]+\.dmg:F/);
  const mat=code('ImmersiveEngineering-',armor+'$FaradayArmorMaterial');
  assert.match(mat,/m_6646_\(\);\s+Code:\s+0: iconst_0\s+1: ireturn/);
  for(const durability of [11,13,15,16])assert(mat.includes('bipush        '+durability));
});

test('Etherium shield still requires a full set and native health test',()=>{
  const armor=code('EnigmaticLegacy-','com.aizistral.etherium.items.EtheriumArmor');
  assert.match(armor,/boolean hasFullSet[\s\S]+getClass:[\s\S]+EtheriumArmor[\s\S]+if_acmpeq/);
  assert.match(armor,/boolean hasShield[\s\S]+hasFullSet:[\s\S]+fdiv[\s\S]+getShieldThreshold:[\s\S]+asMultiplier:/);
});

test('native diving still distinguishes the helmet, charged tank, legs and boots',()=>{
  const netherite=code('create-',gear+'NetheriteDivingHandler');
  assert.match(netherite,/HEAD:[\s\S]+isNetheriteDivingHelmet:[\s\S]+CHEST:[\s\S]+isNetheriteBacktank:[\s\S]+hasAirRemaining:[\s\S]+LEGS:[\s\S]+FEET:[\s\S]+isNetheriteArmor:/);
  const boots=code('create-',gear+'DivingBootsItem');
  assert.match(boots,/affects\([\s\S]+isWornBy:[\s\S]+SWIMMING:/);
  assert.match(boots,/getMovementMultiplier/);
});
