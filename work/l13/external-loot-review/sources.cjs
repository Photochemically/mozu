'use strict';
// B4 外部世界战利品基线 · 来源定义与表加载。
// 只读复用 ../loot-valuation 的锁定原件打开器与核心引擎数据（不修改、不写实例）。
// 换机环境按 DEPENDENCIES.md 设置 MOZU_MODS 与 MOZU_MC_JAR。
const assert = require('node:assert/strict');
const base = require('../loot-valuation/analyze.cjs');
const {prices}=require('../loot-valuation/building/estimate.cjs');
const supplement=prices(require('../loot-valuation/building/supplement.json'));
const { tableLoader, openJar } = require('../loot-valuation/sources.cjs');
const values = require('../loot-valuation/values.json');


// —— 本批外部结构样本（顶层表 ID）——
// host 表示依赖生成配置，无法按城市名称确定维度；role 区分 base / bonus / wrapper / full。
// danger 为审查标注（依据见 REPORT.md），不是引擎计算值。
const SAMPLES = [
  { id: 'overworld_dungeon', label: '主世界·普通地牢', table: 'minecraft:chests/simple_dungeon', dimension: 'overworld', role: 'full', danger: 'low' },
  { id: 'overworld_mineshaft', label: '主世界·废弃矿井', table: 'minecraft:chests/abandoned_mineshaft', dimension: 'overworld', role: 'full', danger: 'low' },
  { id: 'overworld_desert_pyramid', label: '主世界·沙漠神殿', table: 'minecraft:chests/desert_pyramid', dimension: 'overworld', role: 'full', danger: 'mid' },
  { id: 'overworld_stronghold_library', label: '主世界·要塞图书馆', table: 'minecraft:chests/stronghold_library', dimension: 'overworld', role: 'full', danger: 'mid' },
  { id: 'nether_fortress', label: '下界·下界要塞', table: 'minecraft:chests/nether_bridge', dimension: 'nether', role: 'full', danger: 'mid' },
  { id: 'nether_bastion_treasure', label: '下界·堡垒宝藏', table: 'minecraft:chests/bastion_treasure', dimension: 'nether', role: 'full', danger: 'high' },
  { id: 'end_city', label: '末地·末地城', table: 'minecraft:chests/end_city_treasure', dimension: 'end', role: 'full', danger: 'endgame' },
  { id: 'lostcity_base', label: '失落城市·城市箱基础表', table: 'lostcities:chests/lostcitychest', dimension: 'host', role: 'base', danger: 'mid' },
  { id: 'lostcity_bonus', label: '失落城市·城市额外补给', table: 'expedition:city_bonus', dimension: 'host', role: 'bonus', danger: 'na' },
  { id: 'lostcity_wrapper', label: '失落城市·城市箱（基础+补给）', table: 'expedition:city_wrappers/lostcities/chests/lostcitychest', dimension: 'host', role: 'wrapper', danger: 'mid' },
  { id: 'raildungeon_base', label: '失落城市·铁路箱基础表', table: 'lostcities:chests/raildungeonchest', dimension: 'host', role: 'base', danger: 'mid' },
  { id: 'raildungeon_bonus', label: '失落城市·铁路额外补给', table: 'expedition:rail_bonus', dimension: 'host', role: 'bonus', danger: 'na' },
  { id: 'raildungeon_wrapper', label: '失落城市·铁路箱（基础+补给）', table: 'expedition:city_wrappers/lostcities/chests/raildungeonchest', dimension: 'host', role: 'wrapper', danger: 'mid' },
];

function lostcitiesTables() {
  const jar=openJar('lostcities-'), tables=new Map();
  for(const name of jar.names) {
    const m=name.match(/^data\/lostcities\/loot_tables\/(.+)\.json$/);
    if(m)tables.set('lostcities:'+m[1],JSON.parse(jar.read(name).toString()));
  }
  return tables;
}

// The locked potion, instrument and map-name operations only affect metadata.
// Do not extend this exception to arbitrary functions, counts or loot tables.
function normalizeMetadata(tables) {
  for(const [label,kind,item] of [['buried_treasure','set_potion','potion'],['pillager_outpost','set_instrument','goat_horn']]) {
    const id='minecraft:chests/'+label,t=tables.get(id);
    let handled=0;
    const pools=t.pools.map(p=>{
      if(!p.functions?.length)return p;
      const [f]=p.functions;
      assert(p.functions.length===1 && f.function==='minecraft:'+kind && !f.conditions);
      const [e]=p.entries;
      assert(p.entries.length===1 && e.type==='minecraft:item' && e.name==='minecraft:'+item);
      handled++;
      return {...p,functions:[],entries:[{...e,flags:[...(e.flags||[]),kind]}]};
    });
    assert.equal(handled,1);
    tables.set(id,{...t,pools});
  }
  for(const size of ['big','small']) {
    const id='minecraft:chests/underwater_ruin_'+size,t=tables.get(id);
    let handled=0;
    const pools=t.pools.map(p=>({...p,entries:p.entries.map(e=>{
      if(!e.functions?.some(f=>f.function==='minecraft:set_name'))return e;
      assert(e.type==='minecraft:item' && e.name==='minecraft:map');
      const functions=e.functions.filter(f=>{
        if(f.function!=='minecraft:set_name')return true;
        assert(!f.conditions && f.name.translate==='filled_map.buried_treasure');
        handled++;
        return false;
      });
      return {...e,functions,flags:[...(e.flags||[]),'set_name']};
    })}));
    assert.equal(handled,1);
    tables.set(id,{...t,pools});
  }
}

function effectiveTables(injections) {
  // Load all vanilla tables, including the 33 child paths outside the two city-only samples.
  const tables=base.effectiveTables(tableLoader(),injections);
  for(const [id,t] of lostcitiesTables())tables.set(id,t);
  for(const id of ['expedition:city_bonus','expedition:rail_bonus']){
    const t=tables.get(id);
    tables.set(id,{...t,pools:t.pools.map(p=>({...p,source:id}))});
  }
  normalizeMetadata(tables);
  return tables;
}

const ship='minecraft:chests/shipwreck_supply';
function shipScenario(tables,includeLiterature) {
  const copy=new Map(tables),t=tables.get(ship);
  assert.deepEqual(t.uncertain,{reason:'reference equality',omitted:'overworldLiterature'});
  const isLiterature=p=>p.source==='enigmaticlegacy' && p.name==='overworldLiterature';
  const extra=tables.get('minecraft:chests/simple_dungeon').pools.filter(isLiterature);
  assert(extra.length===1 && !t.pools.some(isLiterature));
  copy.set(ship,{...t,uncertain:undefined,pools:includeLiterature?[...t.pools,...extra]:t.pools});
  return copy;
}

function valueOf(itemId) {
  return values.items[itemId] || (supplement.has(itemId)?
    {value:supplement.get(itemId),tier:'unclassified',supplement:true}:null);
}
module.exports = { SAMPLES, lostcitiesTables, effectiveTables, valueOf, shipScenario, ship };
