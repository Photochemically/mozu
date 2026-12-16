'use strict';
// Offline only. Read installed binaries/configuration without loading Forge or executing loot functions.
const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');
const {archive,readNbt} = require('../audit-lib.cjs');
const {forgeDefault} = require('../pumpkin-review/audit-pumpkin-review.cjs');
const tower = require('../apo-tower-review/audit-apo-tower.cjs');
const {methods,paths,lists} = require('./verify-loot-paths.cjs');

const SHA = {
  wda:'f8f1254dbe7ed7c1d5403f20361a36f0d0587c82b71313e3f427c7f1ce7c8a90',
  forge:'957f5200408e803d94c9a71efcebc34148c433eb91b648e3e8b071f466651d1f',
  minecraft:'56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f',
};
const POCKET_DIM = 'dimdoors:dungeon_pockets';
const PILOTS = ['merchant_campsite','monastery','thornborn_towers'];
const TOWER = 'apotheosis:chests/tome_tower';
const VANILLA = 'minecraft:chests/simple_dungeon';
const order = ['affix_conversion','affix_loot','gems','affix_hook','warden_tendril'].map(x=>'apotheosis:'+x);
const output = path.join(__dirname,'loot-injection-review.json');
const json = (jar,file) => JSON.parse(jar.read(file).toString('utf8'));

function inputs() {
  const apotheosis = process.env.MOZU_APO_JAR || 'C:/mods/Apotheosis-1.20.1-7.4.8.jar';
  const mods = path.dirname(apotheosis);
  const srg = process.env.MOZU_FORGE_SRG_JAR || forgeDefault('srg');
  const mc = process.env.MOZU_MC_JAR || path.resolve(__dirname,
    '../gradle-cache/caches/forge_gradle/minecraft_repo/versions/1.20.1/client.jar');
  function pinned(file,name) {
    const jar = archive(file);
    assert.equal(jar.sha256,SHA[name],name + ' digest mismatch');
    return jar;
  }
  pinned(srg,'forge');
  const shared = tower.inputs(); // Checks Apotheosis and Placebo before javap.
  return {
    shared, code:methods(srg,apotheosis),
    wda:pinned(process.env.MOZU_WDA_JAR || path.join(mods,'DungeonsArise-1.20.x-2.1.58-release.jar'),'wda'),
    mc:pinned(mc,'minecraft'),
    config:process.env.MOZU_APO_CONFIG || path.resolve(mods,'../config/apotheosis/adventure.cfg'),
  };
}

function configuredLists(raw) {
  const lines = raw.split(/\r?\n/).map(l => l.trim()).filter(l=>l && !l.startsWith('#'));
  return Object.fromEntries(lists.map(label => {
    const starts = lines.flatMap((l,i) => l === 'S:"'+label+'" <' ? [i] : []);
    assert.equal(starts.length,1,'Expected one config block ' + label);
    const end = lines.indexOf('>',starts[0]+1);
    assert(end > starts[0], 'Unclosed config block ' + label);
    return [label,lines.slice(starts[0]+1,end)];
  }));
}

function verifyInstance(config, expected) {
  const moduleCfg = fs.readFileSync(path.join(path.dirname(config),'apotheosis.cfg'),'utf8');
  const enabled = moduleCfg.split(/\r?\n/).map(l=>l.trim()).filter(l=>l.startsWith('B:"Enable Adventure Module"='));
  assert.deepEqual(enabled,['B:"Enable Adventure Module"=true'],'Adventure module inactive or ambiguous');
  const observed = configuredLists(fs.readFileSync(config,'utf8'));
  for (const key of lists) assert.deepEqual(observed[key],expected[key],'Configuration differs: ' + key);
  return lists.length;
}

// Mirror the original full-path Matcher.matches for the simple patterns in the six pinned lists.
// Reject unreviewed Java regex syntax rather than guessing its JS equivalent.
function parseRule(s) {
  const i = s.lastIndexOf('|'), lhs=s.slice(0,i), colon=lhs.indexOf(':');
  const domain = colon < 0 ? null : lhs.slice(0,colon);
  const regex = lhs.slice(colon+1);
  const value=s.slice(i+1), chance=Number(value);
  assert(i>0 && colon!==0 && regex && /^[a-z0-9_/.\*-]+$/.test(regex)
    && /^\d+(?:\.\d+)?$/.test(value) && chance>=0 && chance<=1, 'Unsupported loot rule');
  return {domain, regex, chance};
}
function matchesRule(rule, tableId) {
  const [ns,p] = tableId.split(':');
  assert(ns && p && tableId===ns+':'+p, 'Expected namespaced loot table');
  return (rule.domain===null || rule.domain===ns) && new RegExp('^(?:'+rule.regex+')$').test(p);
}
function firstMatch(rules, tableId) {
  return rules.find(r=>matchesRule(r,tableId)) || null;
}
function passesRoll(rule, draw) {
  return !!rule && Math.fround(draw)<=Math.fround(rule.chance);
}
function dimMatches(dims, id) {
  return !dims || !dims.length || dims.some(d=>(d.includes(':')?d:'minecraft:'+d)===id);
}
function clamp(lines,dim) {
  for (const line of lines) {
    const [id,min,max]=line.split('|');
    if (dimMatches([id],dim)) return [min,max];
  }
  return null;
}
function tableRules(config,id) {
  const pick = key => firstMatch(config[key].map(parseRule),id)?.chance ?? null;
  return {conversionThreshold:pick('Affix Convert Loot Rules'), extraThreshold:pick('Affix Item Loot Rules'),
    gemThreshold:pick('Gem Loot Rules')};
}

function globalModifiers(jar) {
  const g=json(jar,'data/forge/loot_modifiers/global_loot_modifiers.json');
  assert.equal(g.replace,false);
  assert.deepEqual(g.entries,order,'Apotheosis modifier order changed');
  for (const type of order) {
    const resource=json(jar,'data/apotheosis/loot_modifiers/'+type.split(':')[1]+'.json');
    assert.deepEqual(resource,{type,conditions:[]},'Modifier type or conditions changed');
  }
  return g;
}

function candidates(jar,folder) {
  const files=jar.names.filter(n=>n.startsWith('data/apotheosis/'+folder+'/') && n.endsWith('.json'));
  const rows=files.map(n=>json(jar,n));
  for (const row of rows) {
    assert(Array.isArray(row.dimensions) && row.dimensions.every(d=>typeof d==='string' && d.length),
      'Missing or invalid dimensions in ' + folder);
    assert(Number.isInteger(row.weight) && row.weight>=0,'Invalid weight in ' + folder);
  }
  const matches=dim=>rows.filter(r=>r.weight>0 && dimMatches(r.dimensions,dim)).length;
  return {total:rows.length, conditional:rows.filter(r=>r.conditions?.length).length,
    unrestricted:rows.filter(r=>!r.dimensions?.length).length,
    pocket:matches(POCKET_DIM), overworld:matches('minecraft:overworld')};
}

// Count physical slots in template files, not placements, visits, opened containers or rewards.
function inventory(templates) {
  const stats={templates:templates.length,chests:0,barrels:0,withLootTable:0,withItemsField:0,
    withPresetItems:0,withoutTable:0,tableSlots:{}};
  for (const t of templates) for (const b of t.blocks) {
    const type=t.palette[b.state].Name;
    if (!['minecraft:chest','minecraft:trapped_chest','minecraft:barrel'].includes(type)) continue;
    if (type==='minecraft:barrel') stats.barrels++;
    else stats.chests++;
    const nbt=b.nbt || {};
    if (Object.hasOwn(nbt,'Items')) stats.withItemsField++;
    if (nbt.Items?.length) stats.withPresetItems++;
    if (nbt.LootTable) {
      stats.withLootTable++;
      stats.tableSlots[nbt.LootTable]=(stats.tableSlots[nbt.LootTable]||0)+1;
    } else stats.withoutTable++;
  }
  return stats;
}

function templateFacts(jar,dir) {
  const prefix='data/dungeons_arise/structures/'+dir+'/';
  const files=jar.names.filter(p=>p.startsWith(prefix) && p.endsWith('.nbt')).sort();
  assert(files.length>0,'No matching templates ' + dir);
  return inventory(files.map(file=>readNbt(jar.read(file))));
}

// Candidate hints for this limited vanilla sample. Runtime category/affixes still belong to Apotheosis.
function equipmentHint(id,overrides) {
  if (Object.hasOwn(overrides,id)) return overrides[id]!=='none';
  return /^minecraft:(?:bow|crossbow|trident|shield|(?:iron|leather|chainmail|golden|diamond|netherite|stone|wooden)_(?:boots|leggings|chestplate|helmet|sword|axe|pickaxe|shovel))$/.test(id);
}

function lootTableSummary(raw) {
  const items=new Set(), subTables=new Set(), tags=new Set(), nativeEntries=[];
  function visit(e) {
    switch(e.type) {
      case 'minecraft:item': items.add(e.name);break;
      case 'minecraft:tag': tags.add(e.name);break;
      case 'minecraft:loot_table': subTables.add(e.name);break;
      case 'placebo:stack_entry': items.add(e.stack.item);break;
      case 'apotheosis:random_gem':
      case 'apotheosis:random_affix_item': nativeEntries.push(e);break;
      case 'minecraft:empty': break;
      case 'minecraft:group':
      case 'minecraft:alternatives':
      case 'minecraft:sequence': e.children.forEach(visit);break;
      default: throw Error('Unreviewed entry type ' + e.type);
    }
  }
  for (const pool of raw.pools) pool.entries.forEach(visit);
  return {pools:raw.pools.length, items:[...items].sort(), subTables:[...subTables].sort(),
    tags:[...tags].sort(), nativeEntries};
}

function graph(roots,resolve,config) {
  const tables={}, visiting=new Set();
  const overrides=Object.fromEntries(config['Equipment Type Overrides'].map(s=>s.split('|')));
  function add(id) {
    assert(!visiting.has(id),'Cyclic table ' + id);
    if (tables[id]) return tables[id];
    visiting.add(id);
    const row=lootTableSummary(resolve(id));
    const combined=new Set(row.items.filter(item=>equipmentHint(item,overrides)));
    for (const child of row.subTables) for (const item of add(child).equipmentHintsIncludingChildren) combined.add(item);
    visiting.delete(id);
    row.equipmentHintsIncludingChildren=[...combined].sort();
    if (roots.includes(id)) row.whenTopLevel=tableRules(config,id);
    return tables[id]=row;
  }
  for (const id of roots) add(id);
  return tables;
}

function buildEvidence(input=inputs()) {
  const {shared,code,wda,mc}=input, apo=shared.jar;
  const bytecode=paths(code,shared);
  const config=bytecode.defaultLists;
  const templates=Object.fromEntries(PILOTS.map(d=>[d,templateFacts(wda,d)]));
  const roots=[...new Set(Object.values(templates).flatMap(row=>Object.keys(row.tableSlots))),TOWER,VANILLA];
  const tables=graph(roots,id=>{
    const [ns,p]=id.split(':');
    const jar={minecraft:mc,apotheosis:apo,dungeons_arise:wda}[ns];
    assert(jar,'Missing namespace for '+id);
    return json(jar,'data/'+ns+'/loot_tables/'+p+'.json');
  },config);
  const resources=tower.resourceFacts(apo);
  assert.equal(resources.lootSha,tower.PINS.loot);
  assert.deepEqual(tables[TOWER].nativeEntries,[resources.randomGem,resources.randomAffixItem]);
  return {schema:2,sha256:{...SHA,apotheosis:apo.sha256,placebo:shared.placeboSha},bytecode,
    modifierList:globalModifiers(apo),templates,tables,
    affixEntries:candidates(apo,'affix_loot_entries'),gems:candidates(apo,'gems'),
    dimension:POCKET_DIM,conversionClamp:clamp(config['Affix Convert Rarities'],POCKET_DIM),
    gemClamp:clamp(config['Gem Dimensional Rarities'],POCKET_DIM)};
}

if (require.main===module) {
  const input=inputs(), result=buildEvidence(input);
  if (process.argv.includes('--check-instance'))
    console.log('Matched enabled adventure module and '+verifyInstance(input.config,result.bytecode.defaultLists)+' config lists');
  if (process.argv.includes('--write')) fs.writeFileSync(output,JSON.stringify(result,null,1)+'\n');
  else assert.deepEqual(result,JSON.parse(fs.readFileSync(output,'utf8')),'Loot evidence drift');
  console.log('Verified '+Object.keys(result.tables).length+' tables and '+result.bytecode.checked.length+' additional method groups');
}

module.exports={inputs,buildEvidence,parseRule,matchesRule,firstMatch,passesRoll,dimMatches,
  equipmentHint,globalModifiers,candidates,inventory,lootTableSummary,graph,clamp,configuredLists,verifyInstance,
  POCKET_DIM,TOWER,VANILLA};
