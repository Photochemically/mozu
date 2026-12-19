'use strict';
// B4 equipment audit. Keep the actual entry state separate from the price of the item.
const assert = require('node:assert/strict');
const { isDeepStrictEqual } = require('node:util');
const fs = require('node:fs');
const path = require('node:path');
const { tableLoader, openJar, modsDir } = require('../loot-valuation/sources.cjs');
const { analyzeTable, chanceFor } = require('../loot-valuation/loot-table.cjs');
const { context } = require('../loot-valuation/context.cjs');
const { inputs } = require('../loot-budget/stages.cjs');
const { pricing } = require('../loot-budget/large/pricing.cjs');
const { encode } = require('../loot-budget/analyze.cjs');
const el = require('../enigmatic-loot-review/enigmatic-loot-review.json').dungeonLootInjection;
const { SHA, poolCatalog } = require('../enigmatic-loot-review/audit-enigmatic-loot.cjs');
const { inspect, forgeDefault } = require('../pumpkin-review/audit-pumpkin-review.cjs');
const { archive } = require('../audit-lib.cjs');

const OUT = path.join(__dirname, 'results.json');
const STRUCTURES = { shiraz_palace:8, bandit_towers:6, plague_asylum:6 };
const GEAR_RE = /(?:^|:|_)(sword|pickaxe|axe|shovel|hoe|helmet|chestplate|leggings|boots|bow|crossbow|trident|shield|fishing_rod|flint_and_steel|shears|elytra|horse_armor)$/;
const round = x => Number(x.toFixed(10));

function verifyRuntime() {
  const forge = process.env.MOZU_FORGE_SRG_JAR || forgeDefault('srg');
  assert.equal(archive(forge).sha256, SHA.forge);
  assert.equal(openJar('EnigmaticLegacy-').sha256, SHA.enigmaticlegacy);
  const file = require('../../mod-audit/manifest.json').find(x=>x.file.startsWith('EnigmaticLegacy-')).file;
  const helper = 'com.aizistral.enigmaticlegacy.handlers.SuperpositionHandler';
  const damage = 'net.minecraft.world.level.storage.loot.functions.SetItemDamageFunction';
  const mc = inspect(forge, [damage]);
  const api = inspect(path.join(modsDir(),file), [helper]);
  function ordered(lines, ...tokens) {
    let i=0;
    for(const token of tokens) {
      while(i<lines.length && !lines[i].replace(/\s+/g,' ').includes(token))i++;
      assert(i<lines.length, 'Missing bytecode step: '+token);
      i++;
    }
  }
  // EL passes the constructor arguments in reverse. The non-additive provider
  // gives REMAINING durability. Vanilla floors the damage, not the remaining uses.
  assert.deepEqual(poolCatalog().epic, el.poolCatalog.epic);
  ordered(api.code(helper,'itemEntryBuilderED'),'fload 5','fload 4','UniformGenerator.m_165780_',
    'SetItemDamageFunction.m_165430_','fload_2','fload_3','EnchantWithLevelsFunction.m_165196_','m_80499_');
  ordered(mc.code(damage,'m_165430_'),'InvokeDynamic','m_80683_');
  ordered(mc.code(damage,'m_165439_'),'iconst_0','"<init>"');
  ordered(mc.code(damage,'m_7372_'),'m_41763_','m_41776_','f_165425_','ifeq','fconst_0','fstore 4',
    'fconst_1','NumberProvider.m_142688_','fload 4','fadd','fconst_0','fconst_1','Mth.m_14036_',
    'fsub','fmul','Mth.m_14143_','m_41721_');
  return {forge:SHA.forge, enigmaticlegacy:SHA.enigmaticlegacy};
}

function range(provider, levels) {
  const [lo,hi] = typeof provider==='number' ? [provider,provider] : [provider.min,provider.max];
  assert(provider.type==null || ['minecraft:uniform','uniform'].includes(provider.type));
  assert(Number.isFinite(lo) && Number.isFinite(hi) && lo>=0 && hi>=lo);
  assert(levels ? Number.isInteger(lo) && Number.isInteger(hi) : hi<=1);
  return [lo,hi];
}

function parseFunctions(entry) {
  let remaining=null, enchant=null;
  for(const f of entry.functions || []) {
    const type=f.function.replace(/^minecraft:/,'');
    if(type==='set_count')continue; // handled by analyzeTable
    const chance=chanceFor(f.conditions);
    if(type==='set_damage') {
      assert(!remaining && !f.add && !entry.name.endsWith('_horse_armor'), 'Unsupported damage');
      remaining={fraction:range(f.damage,false), chance};
    } else if(type==='enchant_with_levels' || type==='enchant_randomly') {
      assert(!enchant, 'Multiple enchantment functions');
      enchant=type==='enchant_with_levels'
        ? {type, levels:range(f.levels,true), treasureAllowed:f.treasure??false, chance}
        : {type, choices:f.enchantments??null, chance};
    } else throw Error('Unsupported equipment function '+type);
  }
  return {remaining,enchant};
}

// Rejoin only this exact raw entry. The common model preserves identities and flags,
// but strips metadata-only conditions for price calculations.
function stateFor(e,raw,id,index,pool) {
  const flags=e.flags||[];
  if(flags.includes('conditional_enchantment')) {
    assert.deepEqual(flags,['conditional_enchantment']);
    const matches=raw.get(id).pools[index].entries.filter(r=>{
      if(r.name!==e.name || !r.functions?.some(f=>f.conditions?.length))return false;
      const functions=r.functions.map(f=>f.conditions?.length ? {...f,conditions:[]} : f);
      return isDeepStrictEqual({...r,functions,flags},e);
    });
    assert.equal(matches.length,1,'Ambiguous conditional entry '+e.name);
    return parseFunctions(matches[0]);
  }
  if(flags.length) {
    assert.deepEqual(flags,['enchant','damage']);
    assert(pool.source==='enigmaticlegacy' && pool.name==='epic' && !e.functions?.length);
    const groups=el.targetTablesByGroup;
    const regions=['overworld','nether'].filter(k=>groups[k==='overworld'?'getOverworldDungeons':'getNetherDungeons'].includes(id));
    assert.equal(regions.length,1,id);
    const region=regions[0];
    const found=el.poolCatalog.epic[region].entries.filter(x=>x.item===e.name && x.weight===e.weight);
    assert.equal(found.length,1,'Unresolved EL gear '+e.name);
    const {damage,enchant}=found[0];
    return {region,...parseFunctions({name:e.name,functions:[
      {function:'set_damage',damage:{min:damage[0],max:damage[1]}},
      {function:'enchant_with_levels',levels:{min:enchant[0],max:enchant[1]},treasure:true}
    ]})};
  }
  return parseFunctions(e);
}

function valueState(meta,expected,prices) {
  const {item,remaining,enchant}=meta;
  const face=prices.value(item)??null;
  const economic=prices.economic(item)??null;
  const wear=remaining && face!=null ? remaining.fraction.slice().reverse()
    .map(x=>round(face*expected*remaining.chance*(1-x))) : null;
  return {...meta, expected:round(expected), face, economic,
    ...(enchant && {enchant:{...enchant, appliedExpected:round(expected*enchant.chance),
      skippedExpected:round(expected*(1-enchant.chance))}}),
    ...(remaining && {linearLoss:wear})};
}

// Give every direct equipment entry its own key before running the same engine.
// This preserves separate conditional and unconditional states, even in one pool.
function evaluateGear(tables,root,raw,prices) {
  function checked(map) {
    const r=analyzeTable(map,root);
    assert(r.complete,root+' '+r.warnings.join(', '));
    return r.items;
  }
  const original=checked(tables);
  const tagged=new Map(), states=new Map();
  function visit(id) {
    if(tagged.has(id))return;
    const table=tables.get(id);
    assert(table && Array.isArray(table.pools), 'Missing table '+id);
    tagged.set(id,table);
    const pools=table.pools.map((pool,index)=>{
      function tag(e) {
        const type=e.type.replace(/^minecraft:/,'');
        if(type==='loot_table')visit(e.name);
        if(type==='group')return {...e,children:e.children.map(tag)};
        if(type!=='item' || !GEAR_RE.test(e.name))return e;
        const name='@gear/'+states.size;
        assert(!original.has(name));
        states.set(name,{item:e.name,directTable:id,poolIndex:index,source:pool.source||'base',
          ...(pool.name && {poolName:pool.name}),...stateFor(e,raw,id,index,pool)});
        return {...e,name};
      }
      return {...pool,entries:pool.entries.map(tag)};
    });
    tagged.set(id,{...table,pools});
  }
  visit(root);
  const gear=[], sums=new Map();
  for(const [key,s] of checked(tagged)) {
    const meta=states.get(key);
    if(!meta)continue;
    sums.set(meta.item,(sums.get(meta.item)||0)+s.expected);
    gear.push(valueState(meta,s.expected,prices));
  }
  for(const [id,stat] of original) {
    if(GEAR_RE.test(id))assert(Math.abs(sums.get(id)-stat.expected)<1e-10, 'Gear mismatch '+id);
    else if(id!=='minecraft:book')assert(![...stat.flags].some(f=>/enchant|damage/.test(f)), 'Check gear scope '+id);
  }
  return {table:root,vanilla:[...tagged.keys()].filter(k=>k.startsWith('minecraft:chests/')).sort(),gear};
}

function summarize(tables) {
  const rows=tables.flatMap(t=>t.gear);
  const ids=xs=>[...new Set(xs.map(x=>x.item))].sort();
  const sum=f=>round(rows.reduce((n,r)=>n+f(r),0));
  const unpriced=ids(rows.filter(r=>r.face==null || r.economic==null));
  return {gearIds:ids(rows).length,unpriced,states:rows.length,
    horseArmorStates:rows.filter(r=>r.item.endsWith('_horse_armor')).length,
    expectedItems:sum(r=>r.expected),
    enchantApplications:sum(r=>r.enchant?.appliedExpected??0),
    conditionalSkips:sum(r=>r.enchant?.skippedExpected??0),
    face:unpriced.length?null:sum(r=>r.expected*r.face),
    economic:unpriced.length?null:sum(r=>r.expected*r.economic),
    linearLoss:unpriced.length?null:[0,1].map(i=>sum(r=>r.linearLoss?.[i]??0))};
}

function generate() {
  const pins=verifyRuntime();
  const prices=pricing(), raw=tableLoader();
  const [required,optional]=inputs();
  let apotheosis;
  const structures=Object.entries(STRUCTURES).map(([structure,n])=>{
    const roots=[...required.keys()].filter(k=>k.startsWith('dungeons_arise:chests/'+structure+'/')).sort();
    assert.equal(roots.length,n);
    const tables=[], withOptional=[], optionalOverrides=[];
    for(const table of roots) {
      const {dimension,apotheosisThresholds}=context({id:'gear',table});
      const current={dimension,...apotheosisThresholds};
      apotheosis??=current;
      assert.deepEqual(current,apotheosis,'Split top-level modifier thresholds for '+table);
      const first=evaluateGear(required,table,raw,prices);
      const second=evaluateGear(optional,table,raw,prices);
      tables.push(first);
      withOptional.push(second);
      if(!isDeepStrictEqual(first,second))optionalOverrides.push(second);
    }
    return {structure,summary:summarize(tables),tables,
      optionalSummary:summarize(withOptional),optionalOverrides};
  });
  return {schema:2,pins,scope:'one execution per root before modifiers, luck 0',
    tagScenarios:['required','withOptional'],apotheosis,structures};
}

if(require.main===module) {
  const data=generate(), json=encode(data);
  if(process.argv.includes('--write'))fs.writeFileSync(OUT,json);
  else assert.equal(fs.readFileSync(OUT,'utf8').replaceAll('\r\n','\n'),json,'Stale gear report');
  for(const {structure,summary} of data.structures)console.log(structure,summary);
}
module.exports={parseFunctions,stateFor,valueState,evaluateGear,summarize,generate};
