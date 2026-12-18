'use strict';
// B4 外部世界战利品基线 · 来源定义与表加载。
// 只读复用 ../loot-valuation 的锁定原件打开器与核心引擎数据（不修改、不写实例）。
// 换机环境按 DEPENDENCIES.md 设置 MOZU_MODS 与 MOZU_MC_JAR。
const fs = require('node:fs'), path = require('node:path');
const { openMc, openJar } = require('../loot-valuation/sources.cjs');
const values = require('../loot-valuation/values.json');
const city = require('../../integration/modules/city_supplies.json');

// —— 本批外部结构样本（顶层表 ID）——
// dimension 为实际生成维度；role 区分 base / bonus / wrapper / full。
// danger 为审查标注（依据见 REPORT.md），不是引擎计算值。
const SAMPLES = [
  { id: 'overworld_dungeon', label: '主世界·普通地牢', table: 'minecraft:chests/simple_dungeon', dimension: 'overworld', role: 'full', danger: 'low' },
  { id: 'overworld_mineshaft', label: '主世界·废弃矿井', table: 'minecraft:chests/abandoned_mineshaft', dimension: 'overworld', role: 'full', danger: 'low' },
  { id: 'overworld_desert_pyramid', label: '主世界·沙漠神殿', table: 'minecraft:chests/desert_pyramid', dimension: 'overworld', role: 'full', danger: 'mid' },
  { id: 'overworld_stronghold_library', label: '主世界·要塞图书馆', table: 'minecraft:chests/stronghold_library', dimension: 'overworld', role: 'full', danger: 'mid' },
  { id: 'nether_fortress', label: '下界·下界要塞', table: 'minecraft:chests/nether_bridge', dimension: 'nether', role: 'full', danger: 'mid' },
  { id: 'nether_bastion_treasure', label: '下界·堡垒宝藏', table: 'minecraft:chests/bastion_treasure', dimension: 'nether', role: 'full', danger: 'high' },
  { id: 'end_city', label: '末地·末地城', table: 'minecraft:chests/end_city_treasure', dimension: 'end', role: 'full', danger: 'endgame' },
  { id: 'lostcity_base', label: '失落城市·城市箱基础表', table: 'lostcities:chests/lostcitychest', dimension: 'city', role: 'base', danger: 'mid' },
  { id: 'lostcity_bonus', label: '失落城市·城市额外补给', table: 'expedition:city_bonus', dimension: 'city', role: 'bonus', danger: 'na' },
  { id: 'lostcity_wrapper', label: '失落城市·城市箱（基础+补给）', table: 'expedition:city_wrappers/lostcities/chests/lostcitychest', dimension: 'city', role: 'wrapper', danger: 'mid' },
  { id: 'raildungeon_base', label: '失落城市·铁路箱基础表', table: 'lostcities:chests/raildungeonchest', dimension: 'city', role: 'base', danger: 'mid' },
  { id: 'raildungeon_bonus', label: '失落城市·铁路额外补给', table: 'expedition:rail_bonus', dimension: 'city', role: 'bonus', danger: 'na' },
  { id: 'raildungeon_wrapper', label: '失落城市·铁路箱（基础+补给）', table: 'expedition:city_wrappers/lostcities/chests/raildungeonchest', dimension: 'city', role: 'wrapper', danger: 'mid' },
];

// 需要从原版 client.jar 读取的顶层表（含注入子表仅为本批 7 个，均无子表引用）。
const VANILLA_IDS = SAMPLES.filter(s => s.table.startsWith('minecraft:chests/')).map(s => s.table);

function lostcitiesTables() {
  const jar = openJar('lostcities-');
  const tables = new Map();
  for (const n of jar.names) {
    const m = n.match(/^data\/lostcities\/loot_tables\/(.+\.json)$/);
    if (m) tables.set('lostcities:' + m[1].replace(/\.json$/, ''), JSON.parse(jar.read(n).toString()));
  }
  return tables;
}

// KubeJS 城市补给模块（expedition 命名空间）：两份补给池 + 全部包装表。
function expeditionTables() {
  const out = new Map();
  for (const [rel, json] of Object.entries(city.resources)) {
    const m = rel.match(/^kubejs\/data\/expedition\/loot_tables\/(.+)\.json$/);
    if (m) out.set('expedition:' + m[1], json);
  }
  return out;
}

function vanillaTables(ids = VANILLA_IDS) {
  const mc = openMc();
  const tables = new Map();
  for (const id of ids) {
    const [ns, p] = id.split(':');
    const n = `data/${ns}/loot_tables/${p}.json`;
    if (!mc.names.includes(n)) throw Error('Missing vanilla table ' + id);
    tables.set(id, JSON.parse(mc.read(n).toString()));
  }
  return tables;
}

// 组装“生效表”：基础表（原版 + 失落城市 + 城市补给）+ EL/SG 注入池追加。
function effectiveTables(injections) {
  const tables = new Map();
  for (const [id, t] of vanillaTables()) tables.set(id, t);
  for (const [id, t] of lostcitiesTables()) tables.set(id, t);
  for (const [id, t] of expeditionTables()) tables.set(id, t);
  for (const [id, inj] of Object.entries(injections.tables || {})) {
    const t = tables.get(id);
    if (!t) continue; // 只挂入本批加载的表；其余注入目标（其他原版箱/WDA）不在外部基线范围内
    if (!Array.isArray(t.pools)) throw Error('Bad injection target ' + id);
    tables.set(id, { ...t, pools: [...t.pools, ...inj.pools], uncertain: injections.uncertain?.[id] });
  }
  return tables;
}

// 价值模型 + 注入引擎（只读复用）。
function valueOf(itemId) {
  return values.items[itemId] || null;
}

module.exports = { SAMPLES, VANILLA_IDS, lostcitiesTables, expeditionTables, vanillaTables, effectiveTables, valueOf };
