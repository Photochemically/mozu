'use strict';
// 离线战利品表概率引擎（纯函数，无 I/O）。
// 解析 Minecraft 战利品表 JSON，计算每件物品的期望数量与“至少一次”概率。
// 用于 B4 跨模组战利品价值分析。所有概率基于“每次开箱”的口径。
//
// 约定：
// - `expected`   为精确期望数量（单位物品数），由期望线性性精确累加。
// - `atLeastOnce`为“至少出现一次”的概率；对直接 item 条目精确，对嵌套
//   loot_table 条目为一阶近似（对稀有项准确）。见 REPORT.md 的边界说明。
// - 无法建模的条目/条件不静默当零，记入 warnings / missing / cycles。

// —— 数量规格解析（rolls / count / bonus_rolls 共用）——
// 返回 {kind, expected, pmf}，pmf 为 Map<整数, 概率>，缺省固定值 1。
function resolveCountSpec(spec, fallback = 1) {
  if (spec == null) return { kind: 'fixed', expected: fallback, pmf: new Map([[fallback, 1]]) };
  if (typeof spec === 'number') return { kind: 'fixed', expected: spec, pmf: new Map([[spec, 1]]) };
  if (typeof spec === 'object') {
    const t = spec.type || (spec.min != null && spec.max != null ? 'minecraft:uniform' : undefined);
    if (t === 'minecraft:uniform') {
      const min = spec.min, max = spec.max;
      if (!Number.isInteger(min) || !Number.isInteger(max) || max < min) throw Error(`Invalid uniform spec: ${JSON.stringify(spec)}`);
      // 非正抽数视为 0 次（EL 注入池用负下限表示“常常不抽”）。
      const n = max - min + 1, pmf = new Map();
      for (let r = min; r <= max; r++) {
        const eff = Math.max(0, r);
        pmf.set(eff, (pmf.get(eff) || 0) + 1 / n);
      }
      let expected = 0; for (const [v, p] of pmf) expected += v * p;
      return { kind: 'uniform', min, max, expected, pmf };
    }
    if (t === 'minecraft:binomial') {
      const n = spec.n, p = spec.p;
      if (!Number.isInteger(n) || n < 0 || p < 0 || p > 1) throw Error(`Invalid binomial spec: ${JSON.stringify(spec)}`);
      const pmf = new Map();
      for (let k = 0; k <= n; k++) pmf.set(k, binomialPmf(n, p, k));
      return { kind: 'binomial', n, p, expected: n * p, pmf };
    }
    throw Error(`Unsupported count spec: ${JSON.stringify(spec)}`);
  }
  throw Error(`Invalid count spec: ${JSON.stringify(spec)}`);
}
function binomialPmf(n, p, k) {
  // C(n,k) p^k (1-p)^(n-k)，对小 n 直接累乘，避免阶乘溢出。
  let c = 1;
  for (let i = 0; i < k; i++) c = c * (n - i) / (i + 1);
  return c * Math.pow(p, k) * Math.pow(1 - p, n - k);
}

// P(数量 ≥ 1)（用于“至少一次”，计数为整数的均匀分布可能含 0 或负数）。
function probAtLeastOne(countSpec) {
  const { kind, pmf } = countSpec;
  if (kind === 'fixed') return countSpec.expected >= 1 ? 1 : 0;
  let s = 0;
  for (const [v, p] of pmf) if (v >= 1) s += p;
  return s;
}

// 期望 rolls（含 bonus_rolls 按 luck=0 忽略，见报告）。
function expectedRolls(pool) {
  const rolls = resolveCountSpec(pool.rolls, 1);
  return rolls.expected;
}

// —— 条目展开 ——
// group 的子条目平铺到池内；alternatives 取首个无条件（或条件满足）的子项；
// 其它未知类型记入 warnings 并跳过。类型名允许省略 minecraft: 前缀（DD 等模组）。
function normType(t) { return t.includes(':') ? t : 'minecraft:' + t; }
function flattenEntries(entries, warnings) {
  const out = [];
  for (const e of entries || []) {
    if (!e || typeof e !== 'object') { warnings.push('invalid entry'); continue; }
    const t = normType(e.type || '');
    if (t === 'minecraft:group') { out.push(...flattenEntries(e.children, warnings)); }
    else if (t === 'minecraft:alternatives') {
      const children = flattenEntries(e.children || [], warnings);
      const chosen = children.find(c => !(c.conditions && c.conditions.length)) || children[0];
      if (chosen) out.push(chosen); else warnings.push('alternatives with no eligible child');
    } else if (t === 'minecraft:item' || t === 'minecraft:empty' || t === 'minecraft:loot_table') {
      out.push({ ...e, type: t });
    } else {
      warnings.push(`unmodeled entry type ${t}`);
    }
  }
  return out;
}

// 池级 random_chance 条件：乘法叠加；其它条件视为恒真并告警。
function poolChance(pool, warnings) {
  let chance = 1;
  for (const cond of pool.conditions || []) {
    if (cond.condition === 'minecraft:random_chance') chance *= cond.chance;
    else warnings.push(`unmodeled pool condition ${cond.condition}`);
  }
  return chance;
}

// 条目的 set_count 与标记（NBT / 附魔）。函数名允许省略 minecraft: 前缀。
function entryCountAndFlags(entry, warnings) {
  let count = resolveCountSpec(1, 1);
  let hasNbt = false, hasEnchant = false;
  for (const fn of entry.functions || []) {
    const f = normType(fn.function);
    if (f === 'minecraft:set_count') count = resolveCountSpec(fn.count ?? 1, 1);
    else if (f === 'minecraft:set_nbt') hasNbt = true;
    else if (f.startsWith('minecraft:enchant')) hasEnchant = true;
    // 其它函数（exploration_map、set_damage 等）不影响数量，仅影响价值。
  }
  return { count, hasNbt, hasEnchant };
}

// —— 主分析 ——
// tables: Map<tableId, tableJSON>。entryTableId 为顶层表 ID。
// 返回 {items: Map<itemId,{expected,atLeastOnce}>, missing:Set, cycles:Set, warnings:[]}
function analyzeTable(tables, entryTableId) {
  const memo = new Map();
  const active = new Set();

  function analyze(id) {
    if (memo.has(id)) return memo.get(id);
    if (active.has(id)) {
      return { items: new Map(), missing: new Set(), cycles: new Set([id]), warnings: [`cycle at ${id}`] };
    }
    const table = tables.get(id);
    if (!table) return { items: new Map(), missing: new Set([id]), cycles: new Set(), warnings: [`missing table ${id}`] };
    active.add(id);
    const result = analyzePools(table);
    active.delete(id);
    memo.set(id, result);
    return result;
  }

  function analyzePools(table) {
    const items = new Map();
    const missing = new Set(), cycles = new Set(), warnings = [];
    for (const pool of table.pools || []) {
      let rolls;
      try { rolls = resolveCountSpec(pool.rolls, 1); } catch (e) { warnings.push(e.message); continue; }
      const chance = poolChance(pool, warnings);
      const entries = flattenEntries(pool.entries, warnings);
      // 每条目：选中概率 + 每卷期望 + 每卷至少一次
      const weights = entries.map(e => (e.weight ?? 1));
      const total = weights.reduce((a, b) => a + b, 0);
      if (total <= 0) { warnings.push('pool with non-positive total weight'); continue; }
      const perRollExpected = new Map();
      const perRollAtLeastOnce = new Map();
      for (let i = 0; i < entries.length; i++) {
        const e = entries[i], p = weights[i] / total;
        if (e.type === 'minecraft:item') {
          const { count } = entryCountAndFlags(e, warnings);
          const name = e.name;
          add(perRollExpected, name, p * count.expected);
          add(perRollAtLeastOnce, name, p * probAtLeastOne(count));
        } else if (e.type === 'minecraft:loot_table') {
          const child = analyze(e.name);
          for (const m of child.missing) missing.add(m);
          for (const c of child.cycles) cycles.add(c);
          for (const w of child.warnings) warnings.push(w);
          for (const [item, stat] of child.items) {
            add(perRollExpected, item, p * stat.expected);
            add(perRollAtLeastOnce, item, p * stat.atLeastOnce);
          }
        }
        // empty：不贡献
      }
      // 每卷 → 整池（按 rolls 分布），再乘池级 chance，并入全局。
      for (const item of new Set([...perRollExpected.keys(), ...perRollAtLeastOnce.keys()])) {
        const pe = perRollExpected.get(item) || 0;
        const pa = perRollAtLeastOnce.get(item) || 0;
        const expected = chance * rolls.expected * pe;
        // atLeastOnce = Σ_r P(R=r) [1 - (1 - pa)^r]
        let atLeastOnce = 0;
        for (const [r, pr] of rolls.pmf) atLeastOnce += pr * (1 - Math.pow(1 - pa, r));
        atLeastOnce *= chance;
        const cur = items.get(item) || { expected: 0, atLeastOnce: 0 };
        cur.expected += expected;
        // 池间独立：atLeastOnce = 1 - Π(1 - 池级)
        cur.atLeastOnce = 1 - (1 - cur.atLeastOnce) * (1 - atLeastOnce);
        items.set(item, cur);
      }
    }
    return { items, missing, cycles, warnings };
  }

  return analyze(entryTableId);
}
function add(map, key, v) { if (v) map.set(key, (map.get(key) || 0) + v); }

module.exports = { analyzeTable, resolveCountSpec, expectedRolls, probAtLeastOne, flattenEntries };
