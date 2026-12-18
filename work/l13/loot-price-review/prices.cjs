'use strict';
// B4 未定价物品 · 用途核查与候选单价。
// 只读复用外部与整栋两份已提交结果，自动提取未定价条目，核对配方/用途后给出候选单价。
// 不改既有 158+99 项单价、掉率、运行配置或实例。离线，不开游戏。
const fs = require('node:fs'), path = require('node:path');
const assert = require('node:assert/strict');

const EXTERNAL = path.join(__dirname, '../external-loot-review/results.json');
const BUILDING = path.join(__dirname, '../loot-valuation/building/results.json');
const SUPPLEMENT = path.join(__dirname, '../loot-valuation/building/supplement.json');
const VALUES = path.join(__dirname, '../loot-valuation/values.json');

// —— 1. 提取：从两份结果按准确 ID 去重，保留来源、期望件数与概率 ——
function extract() {
  const ext = require(EXTERNAL);
  const sup = require(SUPPLEMENT);
  const bld = require(BUILDING);

  // 外部结构：堡垒宝藏 10、废弃矿井 6、要塞图书馆 1。
  const want = {
    nether_bastion_treasure: 10,
    overworld_mineshaft: 6,
    overworld_stronghold_library: 1,
  };
  const rows = [];
  for (const s of ext.samples) {
    if (!Object.hasOwn(want, s.id)) continue;
    assert.equal(s.unpriced.length, want[s.id], `${s.id} unpriced count changed: ${s.unpriced.length}`);
    for (const p of s.pending) {
      assert(s.unpriced.includes(p.item), `${s.id} pending item not in unpriced: ${p.item}`);
      rows.push({ id: p.item, source: s.table, expected: p.expected, atLeastOnce: p.atLeastOnce, kind: 'external' });
    }
  }

  // 地牢 6 种特殊箭：来自 supplement.json 的 pending（1 寂静装备 + 5 神化）。
  assert.equal(sup.pending.length, 6, 'supplement pending should be 6 arrows');
  const arrowIds = new Set(sup.pending);
  const bldText = JSON.stringify(bld);
  for (const id of sup.pending) {
    assert(bldText.includes(`"${id}"`), `arrow not present in building results: ${id}`);
    // 期望/概率随布局变化，不入单一数值；来源为 WDA 修道院/收容所箱表经 minecraft:arrows 标签展开。
    rows.push({ id, source: 'WDA monastery/plague_asylum 箱表 · minecraft:arrows 标签', expected: null, atLeastOnce: null, kind: 'arrow' });
  }

  // 去重：ID 必须唯一。
  const byId = new Map();
  for (const r of rows) {
    assert(!byId.has(r.id), 'duplicate extracted id ' + r.id);
    byId.set(r.id, r);
  }
  assert.equal(byId.size, 23, 'expected 23 unpriced items');
  return rows;
}

// —— 2. 候选单价决策表（value 为数字或 null，null 表示无依据不定价）——
// reason 记录配方/用途/加工关系与可信度；sources 记录来源表与配方证据。
function decisions() {
  return {
    // 堡垒宝藏（10）
    'minecraft:gilded_blackstone': {
      value: 1,
      reason: '堡垒专属装饰方块，无合成配方，仅堡垒生成；挖掘偶掉金粒，无成长用途。按装饰计价，可信度低。',
      sources: ['minecraft:chests/bastion_treasure', '原版无配方（仅堡垒结构生成）'],
    },
    'minecraft:magma_cream': {
      value: 4,
      reason: '火焰抗性药水原料；1 烈焰粉(4)+1 黏液球(2) 合成，岩浆怪掉落，可再生。按中级酿造原料计价。',
      sources: ['minecraft:chests/bastion_treasure', 'minecraft:recipes/magma_cream'],
    },
    'minecraft:crying_obsidian': {
      value: 4,
      reason: '重生锚原料（6 哭泣黑曜石+3 荧石粉），不可合成，堡垒/废弃传送门取得。按中级建材计价。',
      sources: ['minecraft:chests/bastion_treasure', '原版无配方'],
    },
    'minecraft:iron_block': {
      value: 36,
      reason: '铁块=9 铁锭换算（铁锭 4），与金块 54=9×6 同口径（见 supplement conversions）。',
      sources: ['minecraft:chests/bastion_treasure', 'supplement.json conversions 同口径'],
    },
    'minecraft:netherite_upgrade_smithing_template': {
      value: 16,
      reason: '下界合金升级门槛（非外观）；复制=7 钻石+1 下界岩。首个价值高于复制成本，是否受限待正式定案。',
      sources: ['minecraft:chests/bastion_treasure', 'minecraft:recipes/netherite_upgrade_smithing_template'],
    },
    'minecraft:ancient_debris': {
      value: 10,
      reason: '下界合金原料，熔炼 1:1 成碎片；4 碎片+4 金锭=1 锭，金可再生不占瓶颈，残骸=锭的 1/4。',
      sources: ['minecraft:chests/bastion_treasure', 'minecraft:recipes/netherite_scrap'],
    },
    'minecraft:netherite_ingot': {
      value: 40,
      reason: '下界合金锭，终局装备材料；4 碎片+4 金锭合成，非再生瓶颈=4×碎片(10)=40。与神秘遗物终局档(40)对齐。',
      sources: ['minecraft:chests/bastion_treasure', 'minecraft:recipes/netherite_ingot'],
    },
    'minecraft:netherite_scrap': {
      value: 10,
      reason: '下界合金碎片，4 碎片+4 金锭=1 锭，与古代残骸熔炼 1:1，碎片=锭的 1/4。',
      sources: ['minecraft:chests/bastion_treasure', 'minecraft:recipes/netherite_ingot'],
    },
    'silentgear:crimson_steel_dust': {
      value: 20,
      reason: '深红钢粉末，锤击 1:1 由锭得到、可回熔成锭；锭已定价 20，粉与锭同档。',
      sources: ['minecraft:chests/bastion_treasure', 'silentgear:recipes/crimson_steel_dust'],
    },
    'minecraft:snout_armor_trim_smithing_template': {
      value: 8,
      reason: '猪鼻盔甲纹饰模板（外观）；复制=7 钻石+1 黑石，与海岸/沙丘/恼鬼模板同档 8。',
      sources: ['minecraft:chests/bastion_treasure', 'minecraft:recipes/snout_armor_trim_smithing_template'],
    },
    // 废弃矿井（6）
    'minecraft:torch': {
      value: 0.5,
      reason: '基础照明，1 煤+1 木棍→4 火把，可再生；按普通消耗计价。',
      sources: ['minecraft:chests/abandoned_mineshaft', 'minecraft:recipes/torch'],
    },
    'minecraft:rail': {
      value: 1,
      reason: '基础铁轨，6 铁锭+1 木棍→16 铁轨，可再生；按基础交通计价。',
      sources: ['minecraft:chests/abandoned_mineshaft', 'minecraft:recipes/rail'],
    },
    'minecraft:glow_berries': {
      value: 0.5,
      reason: '食物兼光源，洞穴藤蔓可再生；按普通消耗计价。',
      sources: ['minecraft:chests/abandoned_mineshaft', '原版洞穴藤蔓'],
    },
    'minecraft:powered_rail': {
      value: 6,
      reason: '充能铁轨，6 金锭+1 红石+1 木棍→6；中级红石/交通。',
      sources: ['minecraft:chests/abandoned_mineshaft', 'minecraft:recipes/powered_rail'],
    },
    'minecraft:detector_rail': {
      value: 5,
      reason: '探测铁轨，6 铁锭+1 石压力板+1 红石→6；中级红石/交通。',
      sources: ['minecraft:chests/abandoned_mineshaft', 'minecraft:recipes/detector_rail'],
    },
    'minecraft:activator_rail': {
      value: 5,
      reason: '激活铁轨，6 铁锭+2 木棍+1 红石火把→6；中级红石/交通。',
      sources: ['minecraft:chests/abandoned_mineshaft', 'minecraft:recipes/activator_rail'],
    },
    // 要塞图书馆（1）
    'minecraft:eye_armor_trim_smithing_template': {
      value: 8,
      reason: '眼睛盔甲纹饰模板（外观）；复制=7 钻石+1 末地石，与海岸/沙丘/恼鬼模板同档 8。',
      sources: ['minecraft:chests/stronghold_library', 'minecraft:recipes/eye_armor_trim_smithing_template'],
    },
    // 地牢 6 种特殊箭
    'silentgear:arrow': {
      value: 1,
      reason: '寂静装备箭，齿轮制造（箭头+杆+羽）；基础弹药，可正常获得与使用。',
      sources: ['WDA minecraft:arrows 标签', 'silentgear:recipes/gear/arrow'],
    },
    'apotheosis:obsidian_arrow': {
      value: 1,
      reason: '神化黑曜石箭（破甲），制箭 1 黑曜石+1 木棍+1 羽毛→6；需村庄模块，可正常获得使用。',
      sources: ['WDA minecraft:arrows 标签', 'apotheosis:recipes/fletching/obsidian_arrow'],
    },
    'apotheosis:broadhead_arrow': {
      value: 1,
      reason: '神化阔头箭（高伤害），制箭 1 铁锭+1 木棍+1 羽毛→6；需村庄模块。',
      sources: ['WDA minecraft:arrows 标签', 'apotheosis:recipes/fletching/broadhead_arrow'],
    },
    'apotheosis:explosive_arrow': {
      value: 4,
      reason: '神化爆炸箭（AoE），制箭 1 火焰弹+1 火药+1 箭→1；需村庄模块，单支成本较高。',
      sources: ['WDA minecraft:arrows 标签', 'apotheosis:recipes/fletching/explosive_arrow'],
    },
    'apotheosis:iron_mining_arrow': {
      value: 1,
      reason: '神化铁镐挖掘箭（远程采矿），制箭 1 铁镐+1 木棍+1 羽毛→12；需村庄模块。',
      sources: ['WDA minecraft:arrows 标签', 'apotheosis:recipes/fletching/iron_mining_arrow'],
    },
    'apotheosis:diamond_mining_arrow': {
      value: 2,
      reason: '神化钻石挖掘箭（远程采矿），制箭 1 钻石镐+1 木棍+1 羽毛→24；需村庄模块。',
      sources: ['WDA minecraft:arrows 标签', 'apotheosis:recipes/fletching/diamond_mining_arrow'],
    },
  };
}

// —— 3. 校验与生成 ——
function existingPrices() {
  const values = require(VALUES).items;
  const sup = require(SUPPLEMENT);
  const set = new Set(Object.keys(values));
  for (const g of sup.groups) for (const it of g.items) set.add(it);
  for (const c of Object.keys(sup.conversions || {})) set.add(c);
  return set;
}

function generate() {
  const rows = extract();
  const dec = decisions();
  const existing = existingPrices();
  const items = {};
  for (const r of rows) {
    const d = dec[r.id];
    assert(d, 'missing decision for ' + r.id);
    assert(!existing.has(r.id), 'conflict with existing price: ' + r.id);
    assert(d.value === null || (Number.isFinite(d.value) && d.value >= 0), 'bad value for ' + r.id);
    items[r.id] = { value: d.value, reason: d.reason, sources: d.sources };
  }
  assert.equal(Object.keys(items).length, 23, 'decision count mismatch');
  return { schema: 1, items };
}

function main() {
  const result = generate();
  const out = path.join(__dirname, 'prices.json');
  fs.writeFileSync(out, JSON.stringify(result, null, 2) + '\n');
  console.log(`Wrote ${out}: ${Object.keys(result.items).length} items`);
  for (const [id, d] of Object.entries(result.items)) {
    console.log(`${id.padEnd(52)} value=${String(d.value).padStart(5)}`);
  }
}

if (require.main === module) main();
module.exports = { extract, decisions, existingPrices, generate };
