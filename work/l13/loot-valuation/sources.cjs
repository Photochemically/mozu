'use strict';
// 战利品表来源解析：锁定 JAR 定位 + 战利品表加载 + 首批样本来源定义。
// 只读原件，不写入实例。路径可用环境变量覆盖，换机按 DEPENDENCIES.md 放置。
const fs = require('node:fs'), path = require('node:path');
const { archive } = require('../audit-lib.cjs');
const manifest = require('../../mod-audit/manifest.json');

const MC_SHA = '56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f';

function modsDir() {
  const dir = process.env.MOZU_MODS || 'C:/mods';
  if (!fs.existsSync(dir)) throw Error(`MOZU_MODS not found: ${dir}`);
  return dir;
}
function mcJar() {
  const file = process.env.MOZU_MC_JAR
    || path.join(__dirname, '../gradle-cache/caches/forge_gradle/minecraft_repo/versions/1.20.1/client.jar');
  const abs = path.resolve(file);
  if (!fs.existsSync(abs)) throw Error(`vanilla client.jar not found: ${abs}`);
  return abs;
}

// 定位并打开锁定 JAR（校验 SHA-256）。
function openJar(prefix) {
  const matches = manifest.filter(m => m.file.startsWith(prefix));
  if (matches.length !== 1) throw Error(`ambiguous or missing manifest prefix: ${prefix}`);
  const pin = matches[0];
  const jar = archive(path.join(modsDir(), pin.file));
  if (jar.sha256 !== pin.sha256.toLowerCase()) throw Error(`${pin.file} changed`);
  return jar;
}

// 打开原版 client.jar（校验 SHA-256）。
function openMc() {
  const jar = archive(mcJar());
  if (jar.sha256 !== MC_SHA) throw Error(`vanilla client.jar changed: ${jar.sha256}`);
  return jar;
}

// 命名空间 → 战利品表加载器。加载后得到 Map<tableId, tableJSON>。
// vanilla 来自 client.jar；模组来自各自 JAR；KubeJS 城市补给来自模块源码。
function tableLoader() {
  const mc = openMc();
  const wda = openJar('DungeonsArise-');
  const dd = openJar('dimdoors-');
  const tables = new Map();
  function add(jar, ns) {
    for (const n of jar.names) {
      const m = n.match(new RegExp(`^data/${ns}/loot_tables/(.+)\\.json$`));
      if (!m) continue;
      const id = `${ns}:${m[1]}`;
      tables.set(id, JSON.parse(jar.read(n).toString()));
    }
  }
  add(mc, 'minecraft');
  add(wda, 'dungeons_arise');
  add(dd, 'dimdoors');
  return tables;
}

// 首批样本来源：每个样本是一个顶层表 ID（或一组表 + 说明）。
// 只覆盖能静态确定表名的来源；随机拼图选件不计为固定箱数。
const SAMPLES = [
  { id: 'city', label: '普通城市额外补给', table: 'expedition:city_bonus', kind: 'kubejs' },
  { id: 'rail', label: '铁路额外补给', table: 'expedition:rail_bonus', kind: 'kubejs' },
  { id: 'merchant_map', label: '商人营地·地图箱', table: 'dungeons_arise:chests/merchant_campsite/merchant_campsite_map' },
  { id: 'merchant_tent', label: '商人营地·帐篷箱', table: 'dungeons_arise:chests/merchant_campsite/merchant_campsite_tent' },
  { id: 'merchant_supply', label: '商人营地·补给桶', table: 'dungeons_arise:chests/merchant_campsite/merchant_campsite_supply' },
  { id: 'bandit_supply', label: '强盗塔·补给', table: 'dungeons_arise:chests/bandit_towers/bandit_towers_supply' },
  { id: 'bandit_normal', label: '强盗塔·普通箱', table: 'dungeons_arise:chests/bandit_towers/bandit_towers_normal' },
  { id: 'bandit_barrels', label: '强盗塔·木桶', table: 'dungeons_arise:chests/bandit_towers/bandit_towers_barrels' },
  { id: 'bandit_rooms', label: '强盗塔·房间', table: 'dungeons_arise:chests/bandit_towers/bandit_towers_rooms' },
  { id: 'bandit_treasure', label: '强盗塔·宝藏', table: 'dungeons_arise:chests/bandit_towers/bandit_towers_treasure' },
  { id: 'plague_potions', label: '瘟疫收容所·药水箱', table: 'dungeons_arise:chests/plague_asylum/plague_asylum_potions' },
  { id: 'plague_normal', label: '瘟疫收容所·普通箱', table: 'dungeons_arise:chests/plague_asylum/plague_asylum_normal' },
  { id: 'thorn_top_treasure', label: '荆棘塔·顶层宝藏', table: 'dungeons_arise:chests/thornborn_towers/thornborn_towers_top_treasure' },
  { id: 'thorn_rooms', label: '荆棘塔·房间', table: 'dungeons_arise:chests/thornborn_towers/thornborn_towers_rooms' },
  { id: 'cage_room', label: '原生笼房·沉船宝藏', table: 'minecraft:chests/shipwreck_treasure', note: 'cage_monolithless 经沉船宝藏引用' },
  { id: 'gold_door', label: '金门奖励房·原生箱表', table: 'dimdoors:dungeon_chest' },
  { id: 'vanilla_dungeon', label: '原版普通地牢', table: 'minecraft:chests/simple_dungeon' },
  { id: 'vanilla_nether', label: '原版下界要塞', table: 'minecraft:chests/nether_bridge' },
  { id: 'vanilla_end', label: '原版末地城', table: 'minecraft:chests/end_city_treasure' },
];

module.exports = { modsDir, mcJar, openJar, openMc, tableLoader, SAMPLES, MC_SHA };
