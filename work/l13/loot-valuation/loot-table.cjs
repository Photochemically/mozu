'use strict';
// Base entry identities, before modifiers, transformations and slot allocation. Luck = 0.
// One roll chooses a single weighted entry. Independent rolls compose via P(no hits).
function integer(n, min = -1000000, max = 1000000) {
  if (!Number.isSafeInteger(n) || n < min || n > max) throw Error('Invalid integer ' + n);
  return n;
}
function probability(p) {
  if (!Number.isFinite(p) || p < 0 || p > 1) throw Error('Invalid probability ' + p);
  return p;
}
function add(map, k, v) {
  if (!Number.isFinite(v)) throw Error('Non-finite result');
  if (v) map.set(k, (map.get(k) || 0) + v);
}
function normType(t) {
  if (typeof t !== 'string' || !t) throw Error('Missing type');
  return t.includes(':') ? t : 'minecraft:' + t;
}
function resolveCountSpec(spec, fallback = 1) {
  if (spec === undefined) spec = fallback;
  if (typeof spec === 'number') {
    const value = Math.max(0, integer(spec));
    return {kind:'fixed', expected:value, pmf:new Map([[value, 1]])};
  }
  if (!spec || typeof spec !== 'object') throw Error('Invalid count');
  const type = normType(spec.type ?? 'uniform');
  const pmf = new Map();
  if (type === 'minecraft:uniform') {
    const min = integer(spec.min), max = integer(spec.max);
    const n = integer(max - min + 1, 1, 10001);
    for (let r = min; r <= max; r++) add(pmf, Math.max(0, r), 1 / n);
    let expected = 0;
    for (const [v,p] of pmf) expected += v*p;
    return {kind:'uniform', min, max, expected, pmf};
  }
  if (type === 'minecraft:binomial') {
    const n = integer(spec.n, 0, 512), p = probability(spec.p);
    for (let k = 0; k <= n; k++) add(pmf, k, binomialPmf(n, p, k));
    return {kind:'binomial', n, p, expected:n*p, pmf};
  }
  throw Error('Unsupported count spec ' + type);
}
function binomialPmf(n, p, k) {
  let c = 1;
  for (let i = 0; i < k; i++) c = c * (n - i) / (i + 1);
  return c * Math.pow(p, k) * Math.pow(1 - p, n - k);
}
function probAtLeastOne({pmf}) { return 1 - (pmf.get(0) || 0); }
function expectedRolls(pool) { return resolveCountSpec(pool.rolls).expected; }

function chanceFor(conditions = []) {
  if (!Array.isArray(conditions)) throw Error('Invalid conditions');
  let chance = 1;
  for (const cond of conditions) {
    if (normType(cond.condition) !== 'minecraft:random_chance') throw Error('Unsupported condition ' + cond.condition);
    chance *= probability(cond.chance);
  }
  return chance;
}

// Conditions are evaluated BEFORE normalising weights, per roll. Bound the number of
// possible eligible sets. Unsupported grouping must not silently promote a fallback.
function choices(entries) {
  if (!Array.isArray(entries) || !entries.length) throw Error('Invalid entries');
  const rows = [];
  function flatten(list) {
    for (const e of list) {
      const type = normType(e.type), chance = chanceFor(e.conditions);
      if (chance === 0) continue;
      if (type === 'minecraft:group' && chance === 1 && Array.isArray(e.children)) {
        flatten(e.children);
        continue;
      }
      if (!['minecraft:empty','minecraft:item','minecraft:loot_table'].includes(type))
        throw Error('Unsupported entry type ' + type);
      if (type !== 'minecraft:empty' && (!e.name || typeof e.name !== 'string')) throw Error('Missing entry name');
      const weight = integer(e.weight === undefined ? 1 : e.weight, 0);
      if (weight) rows.push({...e,type,chance,weight});
    }
  }
  flatten(entries);
  const fixed = rows.filter(e => e.chance === 1);
  const optional = rows.filter(e => e.chance < 1);
  if (optional.length > 10) throw Error('Too many conditional entries');
  const selection = new Map();
  function visit(i, active, p) {
    if (i === optional.length) {
      const total = active.reduce((n,e)=>n+e.weight,0);
      for (const e of active) add(selection, e, p * e.weight / total);
      return;
    }
    const e = optional[i];
    visit(i+1, active, p*(1-e.chance));
    visit(i+1, active.concat(e), p*e.chance);
  }
  visit(0,fixed,1);
  return selection;
}
const metadata = new Set(['set_nbt','set_damage','set_stew_effect','exploration_map','enchant_with_levels','enchant_randomly','set_potion']);
function itemInfo(e) {
  let count = resolveCountSpec(1);
  const flags = new Set(e.flags || []);
  for (const fn of e.functions ?? []) {
    if (fn.conditions?.length) throw Error('Conditional function ' + fn.function);
    const type = normType(fn.function);
    if (type === 'minecraft:set_count' && fn.add !== true && fn.count != null) {
      count = resolveCountSpec(fn.count);
    } else if (type.startsWith('minecraft:') && metadata.has(type.slice(10))) {
      flags.add(type.slice(10));
      if (e.name === 'tacz:ammo' && type === 'minecraft:set_nbt') {
        const ammo = fn.tag?.match(/AmmoId:\s*"([^"]+)"/)?.[1];
        if (ammo) flags.add('AmmoId='+ammo);
      }
    } else throw Error('Unsupported function ' + type);
  }
  return {count,flags};
}
function result() {
  return {items:new Map(), missing:new Set(), cycles:new Set(), warnings:[], complete:true};
}
function emptyStat() { return {expected:0, atLeastOnce:0, flags:new Set(), sources:new Map()}; }
function hitChance(n, p) {
  if (n === 0 || p === 0) return 0;
  return p >= 1 ? 1 : -Math.expm1(n * Math.log1p(-p));
}

// A projected key groups mutually exclusive entries BEFORE composing rolls and pools.
// Compute metadata and quantity on the original item, even in a grouped projection.
function analyzeTable(tables, entryTableId, {project = id => id, traceOrigins = false} = {}) {
  const memo = new Map(), active = new Set(), out = result();
  function analyze(id) {
    if (memo.has(id)) return memo.get(id);
    if (active.has(id)) {
      out.cycles.add(id);
      throw Error('Cycle at ' + id);
    }
    if (!tables.has(id)) {
      out.missing.add(id);
      throw Error('Missing table ' + id);
    }
    if (active.size >= 128) throw Error('Table nesting too deep');
    const table = tables.get(id), items = new Map();
    active.add(id);
    try {
      if (!table || !Array.isArray(table.pools) || table.functions?.length)
        throw Error('Unknown table shape or functions');
      if (table.uncertain) throw Error('Conditional injection: ' + table.uncertain.reason);
      for (const [index,pool] of table.pools.entries()) {
        try {
          const chance = chanceFor(pool.conditions);
          if (!chance) continue;
          if (pool.functions?.length) throw Error('Unsupported pool function');
          if (pool.rolls == null) throw Error('Missing rolls');
          const rolls = resolveCountSpec(pool.rolls);
          if (!rolls.expected) continue;
          const perRoll = new Map();
          for (const [e,p] of choices(pool.entries)) {
            if (e.type === 'minecraft:empty') continue;
            let child;
            if (e.type === 'minecraft:item') {
              const {count,flags} = itemInfo(e);
              if (!count.expected) continue;
              const sources = new Map([[pool.source || 'base',count.expected]]);
              const key = project(e.name);
              if (typeof key !== 'string' || !key) throw Error('Invalid projected item key');
              child = new Map([[key,{expected:count.expected,atLeastOnce:probAtLeastOne(count),flags,sources}]]);
            } else {
              if (e.functions?.length) throw Error('Unsupported subtable function');
              child = analyze(e.name);
            }
            for (const [name,stat] of child) {
              const row = perRoll.get(name) || emptyStat();
              row.expected += p*stat.expected;
              row.atLeastOnce += p*stat.atLeastOnce;
              for (const flag of stat.flags) row.flags.add(flag);
              // Only a positively weighted active entry contributes a path. Include
              // each parent as its child result propagates, without mutating the memo.
              for (const [src,n] of stat.sources) add(row.sources,traceOrigins ? id+' > '+src : src,p*n);
              perRoll.set(name,row);
            }
          }
          for (const [name,row] of perRoll) {
            const stat = items.get(name) || emptyStat();
            let hit = 0;
            for (const [r,pr] of rolls.pmf) hit += pr * hitChance(r,row.atLeastOnce);
            stat.expected += chance * rolls.expected * row.expected;
            stat.atLeastOnce = Math.min(1,stat.atLeastOnce + (1-stat.atLeastOnce)*chance*hit);
            if (!Number.isFinite(stat.expected)) throw Error('Expected quantity overflow');
            for (const flag of row.flags) stat.flags.add(flag);
            for (const [src,n] of row.sources) add(stat.sources,src,chance*rolls.expected*n);
            items.set(name,stat);
          }
        } catch (err) { out.warnings.push(id+' pool '+index+': '+err.message); }
      }
    } catch (err) { out.warnings.push(id+': '+err.message); }
    finally { active.delete(id); }
    memo.set(id,items);
    return items;
  }
  let items;
  try { items = analyze(entryTableId); }
  catch (err) { out.warnings.push(entryTableId+': '+err.message); }
  out.complete = !out.warnings.length;
  if (out.complete) out.items=items;
  return out;
}
// The offline sampler uses the same marginal choices and count distributions as the exact model.
module.exports = {analyzeTable,resolveCountSpec,expectedRolls,probAtLeastOne,chanceFor,choices,itemInfo};
