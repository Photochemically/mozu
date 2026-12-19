'use strict';
// B4 装备附魔与耐久审计（宫殿 / 强盗塔 / 瘟疫收容所）。
// 只读复用 loot-valuation / loot-injection-review / enigmatic-loot-review 的锁定原件与证据，
// 区分原表、原版子表、EL/Silent Gear 注入与神化后处理。不写实例、不改掉率、不启动游戏。
// 输出脱敏机器结果 results.json 与命令行摘要。
const fs = require('node:fs');
const path = require('node:path');

const { tableLoader } = require('../loot-valuation/sources.cjs');
const { resolveCountSpec, chanceFor, choices } = require('../loot-valuation/loot-table.cjs');
const injections = require('../loot-valuation/injections.json');
const values = require('../loot-valuation/values.json');
const el = require('../enigmatic-loot-review/enigmatic-loot-review.json');
const apo = require('../loot-injection-review/loot-injection-review.json');

const OUT = path.join(__dirname, 'results.json');

// —— 审计范围：三座建筑的全部顶层战利品表 ——
const STRUCTURES = {
  shiraz_palace: '宫殿（设拉子宫殿）',
  bandit_towers: '强盗塔',
  plague_asylum: '瘟疫收容所',
};

// 装备识别：带耐久且可附魔的护甲/武器/工具，外加马铠（无耐久装备）单独归类。
const GEAR_RE = /(sword|pickaxe|axe|shovel|hoe|helmet|chestplate|leggings|boots|bow|crossbow|trident|shield|fishing_rod|flint_and_steel|shears|elytra)$/;
const HORSE_ARMOR_RE = /horse_armor$/;

function valueOf(item) {
  const v = values.items[item];
  return v ? v.value : null;
}

// —— EL 注入装备的附魔等级 / 耐久损耗区间（来自已审计的 poolCatalog）——
function elGearSpecs() {
  const pc = el.dungeonLootInjection.poolCatalog;
  const out = {};
  for (const region of ['overworld', 'nether', 'end']) {
    for (const e of (pc.epic[region] && pc.epic[region].entries) || []) {
      if (e.enchant || e.damage) out[e.item] = { region, enchant: e.enchant, damage: e.damage, weight: e.weight };
    }
  }
  for (const e of (pc.underwaterElSpecial && pc.underwaterElSpecial.entries) || []) {
    if (e.enchant || e.damage) out[e.item] = { region: 'underwaterElSpecial', enchant: e.enchant, damage: e.damage, weight: e.weight };
  }
  return out;
}

// —— 解析条目函数：返回耐久损耗、附魔、条件、类别 ——
// 关键：条件函数（fn.conditions）不再像既有引擎那样抛错，而是标记为“条件附魔/条件耐久”，
// 作为“条件未命中”证据保留，供下游判断实际是否命中。
function parseFunctions(e) {
  let damage = null;
  let enchant = null;
  const conditional = [];
  const funcs = new Set();
  for (const f of e.functions || []) {
    const type = (f.function || '').replace(/^minecraft:/, '');
    funcs.add(type);
    const conds = f.conditions || [];
    if (type === 'set_damage' && f.damage) {
      damage = { min: f.damage.min, max: f.damage.max, conditional: conds };
      if (conds.length) conditional.push('set_damage');
    } else if (type === 'enchant_with_levels') {
      const lv = f.levels;
      const levels = typeof lv === 'number' ? [lv, lv] : [lv.min, lv.max];
      enchant = { kind: 'enchant_with_levels', levels, treasure: !!f.treasure, conditional: conds };
      if (conds.length) conditional.push('enchant_with_levels');
    } else if (type === 'enchant_randomly') {
      enchant = { kind: 'enchant_randomly', conditional: conds };
      if (conds.length) conditional.push('enchant_randomly');
    }
  }
  // EL 注入用 flags（enchant/damage）抽象函数，实际区间从 poolCatalog 回填。
  for (const flag of e.flags || []) {
    if (flag === 'enchant' && !enchant) enchant = { kind: 'el_enchant', levels: null, conditional: [] };
    if (flag === 'damage' && !damage) damage = { kind: 'el_damage', min: null, max: null, conditional: [] };
  }
  return { damage, enchant, conditional, funcs: [...funcs] };
}

// —— 组装生效表：基础表 + 注入池追加（与 loot-valuation/analyze.cjs 同口径）——
function effectiveTables() {
  const base = tableLoader();
  const tables = new Map(base);
  for (const [id, inj] of Object.entries(injections.tables || {})) {
    const t = tables.get(id);
    if (!t || !Array.isArray(t.pools)) throw Error('Missing injection target ' + id);
    tables.set(id, { ...t, pools: [...t.pools, ...inj.pools], uncertain: injections.uncertain?.[id] });
  }
  return tables;
}

// —— 顶层表清单：某建筑命名空间下全部根表 ——
function rootTables(tables, structure) {
  return [...tables.keys()]
    .filter(id => id.startsWith('dungeons_arise:chests/' + structure + '/'))
    .sort();
}

// —— 递归收集某表可达的原版子表（用于“原表 vs 原版子表”边界）——
function collectSubtableRefs(tables, id, seen = new Set()) {
  if (seen.has(id)) return seen;
  seen.add(id);
  const t = tables.get(id);
  if (!t) return seen;
  for (const pool of t.pools || []) {
    for (const e of pool.entries || []) {
      if (e.type === 'minecraft:loot_table') collectSubtableRefs(tables, e.name, seen);
    }
  }
  return seen;
}

// —— 条目计数（与既有引擎 itemInfo 对齐：set_count 覆盖默认，add:true 忽略）——
function entryCount(e) {
  let count = { kind: 'fixed', expected: 1 };
  for (const f of e.functions || []) {
    if (f.function === 'minecraft:set_count' && f.add !== true && f.count != null) {
      count = resolveCountSpec(f.count);
    }
  }
  return count;
}

function sigDamage(d) { return d ? `d:${d.kind}:${d.min}:${d.max}` : 'd:none'; }
function sigEnchant(e) { return e ? `e:${e.kind}:${JSON.stringify(e.levels)}:${e.treasure ? 1 : 0}` : 'e:none'; }

// —— 装备状态评估器：保留“同一物品不同状态”的分源元数据，避免引擎 flags 并集丢失状态。
// 状态键 = (物品, 耐久区间, 附魔区间, 来源)；来源指直接承载条目的表（directTables 为集合）。
function evaluateGear(tables, rootId, specs, cycles) {
  const memo = new Map();
  const active = new Set();
  function ev(id) {
    if (memo.has(id)) return memo.get(id);
    if (active.has(id)) { cycles.add(id); return new Map(); }
    const table = tables.get(id);
    if (!table || !Array.isArray(table.pools)) return new Map();
    active.add(id);
    const states = new Map(); // sig -> state
    try {
      for (const pool of table.pools) {
        const chance = chanceFor(pool.conditions || []);
        if (!chance) continue;
        let rolls;
        try { rolls = resolveCountSpec(pool.rolls); } catch { continue; }
        if (!rolls.expected) continue;
        const source = pool.source || 'base';
        const poolName = pool.name || null;
        let entryChoice;
        try { entryChoice = choices(pool.entries); } catch { continue; }
        for (const [e, p] of entryChoice) {
          if (e.type === 'minecraft:empty') continue;
          if (e.type === 'minecraft:item') {
            if (!GEAR_RE.test(e.name) && !HORSE_ARMOR_RE.test(e.name)) continue;
            const count = entryCount(e);
            if (!count.expected) continue;
            const parsed = parseFunctions(e);
            // EL 注入：flags 无实际区间，按物品回填附魔/损耗区间（poolCatalog 用 [min,max] 数组）。
            if (parsed.damage && parsed.damage.kind === 'el_damage' && specs[e.name]) {
              parsed.damage = { kind: 'set_damage', min: specs[e.name].damage[0], max: specs[e.name].damage[1] };
            }
            if (parsed.enchant && parsed.enchant.kind === 'el_enchant' && specs[e.name]) {
              parsed.enchant = { ...parsed.enchant, kind: 'enchant_with_levels', levels: specs[e.name].enchant };
            }
            const exp = chance * rolls.expected * p * count.expected;
            const sig = `${e.name}|${sigDamage(parsed.damage)}|${sigEnchant(parsed.enchant)}|${source}`;
            const prev = states.get(sig);
            if (prev) {
              prev.expected += exp;
              prev.directTables.add(id);
              if (poolName) prev.poolNames.add(poolName);
            } else {
              states.set(sig, {
                item: e.name, expected: exp, source, directTables: new Set([id]),
                poolNames: new Set(poolName ? [poolName] : []),
                damage: parsed.damage, enchant: parsed.enchant, conditional: parsed.conditional,
              });
            }
          } else if (e.type === 'minecraft:loot_table') {
            const child = ev(e.name);
            for (const [sig, st] of child) {
              const exp = chance * rolls.expected * p * st.expected;
              const prev = states.get(sig);
              if (prev) {
                prev.expected += exp;
                for (const t of st.directTables) prev.directTables.add(t);
                for (const n of st.poolNames) prev.poolNames.add(n);
              } else {
                states.set(sig, { ...st, expected: exp });
              }
            }
          }
        }
      }
    } finally { active.delete(id); }
    memo.set(id, states);
    return states;
  }
  return ev(rootId);
}

function round(n, d = 6) { const k = 10 ** d; return Math.round(n * k) / k; }

// —— 汇总单座建筑 ——
function analyzeStructure(tables, structure, specs) {
  const roots = rootTables(tables, structure);
  const refs = new Set();
  for (const r of roots) for (const s of collectSubtableRefs(tables, r)) if (s.startsWith('minecraft:chests/')) refs.add(s);
  const vanilla = [...refs].sort();

  const cycles = new Set();
  const perTable = [];
  const merged = new Map(); // sig -> {item,expected,source,directTables:Set,poolNames:Set,damage,enchant,conditional}
  for (const root of roots) {
    const states = evaluateGear(tables, root, specs, cycles);
    const rows = [];
    for (const [sig, st] of [...states].sort((a, b) => a[0].localeCompare(b[0]))) {
      if (st.expected < 1e-9) continue;
      rows.push({
        item: st.item,
        value: valueOf(st.item),
        expected: round(st.expected),
        source: st.source,
        directTables: [...st.directTables].sort(),
        damage: st.damage ? { min: st.damage.min, max: st.damage.max } : null,
        enchant: st.enchant ? { kind: st.enchant.kind, levels: st.enchant.levels || null, treasure: !!st.enchant.treasure } : null,
        conditional: st.conditional.length ? st.conditional : null,
      });
      const m = merged.get(sig);
      if (m) {
        m.expected += st.expected;
        for (const t of st.directTables) m.directTables.add(t);
        for (const n of st.poolNames) m.poolNames.add(n);
      } else {
        merged.set(sig, { ...st, directTables: new Set(st.directTables), poolNames: new Set(st.poolNames) });
      }
    }
    perTable.push({ structure, table: root, gear: rows });
  }
  return { structure, label: STRUCTURES[structure], vanilla, cycles: [...cycles], perTable, merged };
}

// —— 分类：满耐久高估 / 附魔未计 / 未定价装备 / 条件未命中 ——
function classify(structure) {
  const overvalued = [];   // 已按满耐久定价，但实际带 set_damage（或 EL damage）
  const missedEnchant = []; // 带附魔函数，但字典只给基础面值
  const unpriced = [];      // 装备未收录字典
  const conditional = [];   // 条件函数（既有引擎会因 Conditional function 抛错而漏判）
  const horseArmor = [];

  for (const [sig, st] of [...structure.merged].sort((a, b) => a[0].localeCompare(b[0]))) {
    const v = valueOf(st.item);
    const rec = {
      item: st.item,
      value: v,
      expected: round(st.expected),
      source: st.source,
      directTables: [...st.directTables].sort(),
      poolNames: [...st.poolNames].sort(),
      damage: st.damage ? { min: st.damage.min, max: st.damage.max } : null,
      enchant: st.enchant ? { kind: st.enchant.kind, levels: st.enchant.levels || null, treasure: !!st.enchant.treasure } : null,
      conditional: st.conditional.length ? st.conditional : null,
    };
    if (HORSE_ARMOR_RE.test(st.item)) { horseArmor.push(rec); continue; }
    if (st.conditional.length) conditional.push(rec);
    if (st.damage) {
      if (v == null) unpriced.push(rec);
      else overvalued.push({ ...rec, remaining: [round(1 - st.damage.max, 4), round(1 - st.damage.min, 4)] });
    }
    if (st.enchant) missedEnchant.push(rec);
    if (v == null && !st.damage && !st.enchant) unpriced.push(rec);
  }
  return { overvalued, missedEnchant, unpriced, conditional, horseArmor };
}

// —— 神化后处理：复用 loot-injection-review 已提交证据，不重推。
// 神化全局列表为追加模式，作用于顶层开箱（容器 LootTable ID = 本审计的 WDA 根表），
// 引用子表不再单独执行这组修饰器。三路径阈值与口袋维度候选均引自已审计结论。
function apotheosisSummary() {
  return {
    source: 'work/l13/loot-injection-review/loot-injection-review.json（复用已提交证据）',
    dimension: apo.dimension,
    topLevelOnly: '神化修饰器按顶层开箱执行一次，引用子表不单独再跑；对比每件装备基础条目无叠加。',
    conversion: { wda: 0.35, vanillaChest: 0.35, note: '按适格物品栈逐栈判定，原表装备可被转换为词缀装备（改变装备状态）。' },
    extraEquipment: { wda: 0.30, vanillaChest: 0.35, pocketCandidates: apo.affixEntries.pocket, note: '地牢口袋维度额外装备候选为 0，命中也无法交付。' },
    extraGems: { wda: 0.20, vanillaChest: 0.25, pocketCandidates: apo.gems.pocket, note: '口袋宝石候选 13（含 13 份不受维度限制）。' },
    affixEntries: apo.affixEntries,
    gems: apo.gems,
  };
}

// —— 每表耐久高估下界/上界（线性耐久价值假设，仅作为边界，不是修正值）——
function overstatement(structure) {
  const rows = [];
  for (const pt of structure.perTable) {
    let baseGearValue = 0;
    const injectedDamaged = [];
    for (const g of pt.gear) {
      if (g.value == null) continue;
      if (!g.damage) { baseGearValue += g.value * g.expected; continue; }
      const full = g.value * g.expected;
      injectedDamaged.push({
        item: g.item,
        expected: g.expected,
        fullValue: round(full),
        damage: g.damage,
        overstatementMin: round(full * g.damage.min),
        overstatementMax: round(full * g.damage.max),
        source: g.source,
      });
    }
    if (baseGearValue || injectedDamaged.length) {
      rows.push({ structure: pt.structure, table: pt.table, baseGearValue: round(baseGearValue), injectedDamaged });
    }
  }
  return rows;
}

function main() {
  const specs = elGearSpecs();
  const tables = effectiveTables();
  const out = {
    schema: 1,
    title: 'B4 装备附魔与耐久审计（宫殿 / 强盗塔 / 瘟疫收容所）',
    baseline: process.env.GEAR_AUDIT_BASELINE || '82b3b52',
    date: '2026-12-19',
    scope: Object.keys(STRUCTURES).map(s => `dungeons_arise:chests/${s}/*`),
    note: [
      '只读复用 loot-valuation / loot-injection-review / enigmatic-loot-review 的锁定原件与证据。',
      '装备状态按 (物品, 耐久区间, 附魔区间, 来源) 拆分，避免引擎 flags 并集丢失“同一物品不同状态”。',
      '耐久高估按线性耐久价值给出上下界，仅作边界，非修正值；附魔收益未计入，缺附魔价值模型无法折算。',
      '神化后处理（affix_conversion/affix_loot/gems）作用于顶层开箱，未在每件装备基础上重复相加。',
      'classification.expected 为“该建筑全部根表各执行一次”的期望量之和，非整栋总产出。',
    ].join(''),
    apotheosisPostProcessing: apotheosisSummary(),
    reachableVanillaSubtables: {},
    injectionGearSpecs: specs,
    structures: [],
  };

  for (const s of Object.keys(STRUCTURES)) {
    const st = analyzeStructure(tables, s, specs);
    const cls = classify(st);
    out.reachableVanillaSubtables[s] = st.vanilla;
    out.structures.push({
      structure: s,
      label: st.label,
      tables: st.perTable.map(p => p.table),
      cycles: st.cycles,
      classification: {
        overvaluedDurability: cls.overvalued,
        missedEnchantment: cls.missedEnchant,
        unpricedGear: cls.unpriced,
        conditionalFunctions: cls.conditional,
        horseArmor: cls.horseArmor,
      },
      overstatementByTable: overstatement(st),
    });
  }

  fs.writeFileSync(OUT, JSON.stringify(out, null, 2) + '\n');
  console.log('Wrote ' + OUT);
  for (const s of out.structures) {
    const c = s.classification;
    console.log(`\n== ${s.label} (${s.structure}) ==`);
    console.log('  满耐久高估(带耐久损耗): ' + c.overvaluedDurability.length +
      '  附魔未计: ' + c.missedEnchantment.length +
      '  未定价装备: ' + c.unpricedGear.length +
      '  条件未命中: ' + c.conditionalFunctions.length +
      '  马铠: ' + c.horseArmor.length);
  }
  return out;
}

module.exports = {
  STRUCTURES, GEAR_RE, HORSE_ARMOR_RE, valueOf, elGearSpecs, parseFunctions, effectiveTables,
  rootTables, collectSubtableRefs, entryCount, evaluateGear, analyzeStructure, classify, overstatement,
  apotheosisSummary, main,
};
if (require.main === module) main();
