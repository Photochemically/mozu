// audit-dimension-spawn-map.cjs
// Read-only audit tool: per-entity dimension spawn map for Born in Chaos 1.7.5.
//
// For every forge:add_spawns biome modifier inside the locked BiC JAR this tool:
//   1. reads modifier biomes / weight / minCount / maxCount from the modifier JSON;
//   2. disassembles the entity's SpawnPlacements predicate (MCreator "Natural conditions
//      of appearance" procedures) and reconstructs the acceptance structure:
//        - gamerule gate (BornInChaosV1ModGameRules.<NAME>, all default true);
//        - light rule: "darkness" (canSeeSky/brightness checks) or "none";
//        - exclusion biomes (deep_dark / mushroom_fields);
//        - overworld tag acceptance (minecraft:is_overworld / terralith:...) gated by
//          `dimension == Level.OVERWORLD`;
//        - fall-through biome acceptance chain (applies in ANY dimension);
//   3. computes reachability against the vanilla nether/end biome sets and prints the
//      resulting dimension map, plus per-biome natural spawn weight shares combining
//      vanilla tables (locked 1.20.1 data), BiC injections and Mutant Monsters dilution.
//
// Usage:
//   node work/l13/audit-dimension-spawn-map.cjs <BiC-JAR> [--write <out.json>]
// Pure helpers (parsePredicate, classifyPredicate, biomeWeightSummary) are unit-tested
// in audit-dimension-spawn-map.test.cjs with synthetic javap text; no decompiled
// third-party output is committed.
'use strict';

const { execFileSync } = require('node:child_process');
const fs = require('node:fs');
const path = require('node:path');
const { archive } = require('./audit-lib.cjs');

// ---- locked vanilla facts (extracted from 1.20.1 client-extra.jar, 2026-12) ----

const VANILLA_MONSTER_SPAWNS = {
  the_end: { enderman: { weight: 10, min: 4, max: 4 } },
  end_barrens: { enderman: { weight: 10, min: 4, max: 4 } },
  end_midlands: { enderman: { weight: 10, min: 4, max: 4 } },
  end_highlands: { enderman: { weight: 10, min: 4, max: 4 } },
  small_end_islands: { enderman: { weight: 10, min: 4, max: 4 } },
  nether_wastes: {
    ghast: { weight: 50, min: 4, max: 4 },
    zombified_piglin: { weight: 100, min: 4, max: 4 },
    magma_cube: { weight: 2, min: 4, max: 4 },
    enderman: { weight: 1, min: 4, max: 4 },
    piglin: { weight: 15, min: 4, max: 4 },
  },
  soul_sand_valley: {
    skeleton: { weight: 20, min: 5, max: 5 },
    ghast: { weight: 50, min: 4, max: 4 },
    enderman: { weight: 1, min: 4, max: 4 },
  },
  warped_forest: { enderman: { weight: 1, min: 4, max: 4 } },
  crimson_forest: {
    zombified_piglin: { weight: 1, min: 2, max: 4 },
    hoglin: { weight: 9, min: 3, max: 4 },
    piglin: { weight: 5, min: 3, max: 4 },
  },
  basalt_deltas: {
    ghast: { weight: 40, min: 1, max: 1 },
    magma_cube: { weight: 100, min: 2, max: 5 },
  },
};

const NETHER_BIOMES = new Set([
  'nether_wastes', 'soul_sand_valley', 'warped_forest', 'crimson_forest', 'basalt_deltas',
]);
const END_BIOMES = new Set([
  'the_end', 'end_barrens', 'end_midlands', 'end_highlands', 'small_end_islands',
]);

// Mutant Monsters 8.0.8 verified mechanism (bytecode: MutantMonsters.lambda$onRegisterBiomeModifications$1 /
// lambda$addMutantSpawn$3): for every biome whose MONSTER spawners contain the vanilla counterpart,
// adds the mutant with weight = max(1, (int)(vanillaWeight * config)), group 1-1.
// Config default (instance mutantmonsters-common.toml): 0.05 for all four.
const MM_MUTANTS = {
  mutant_zombie: 'zombie',
  mutant_skeleton: 'skeleton',
  mutant_creeper: 'creeper',
  mutant_enderman: 'enderman',
};
const MM_DILUTION = 0.05;

// ---- javap text parsing ------------------------------------------------------

function stripComments(lines) {
  return lines.map(line => line.replace(/\s*\/\/.*$/, ''));
}

function parseInstructions(text) {
  // Instruction stream from raw javap lines: { offset, op, args, comment }.
  const instrs = [];
  for (const line of text.split(/\r?\n/)) {
    const m = line.match(/^\s*(\d+):\s+([\w.]+)\s*([^/]*)(?:\/\/(.*))?$/);
    if (!m) continue;
    const op = m[2];
    if (op === 'Code' || op === 'Compiled') continue;
    instrs.push({ offset: Number(m[1]), op, args: m[3].trim(), comment: (m[4] || '').trim() });
  }
  return instrs;
}

const JUMP_OPS = new Set([
  'goto', 'ifne', 'ifeq', 'if_acmpne', 'if_acmpeq', 'if_icmpne', 'if_icmpeq',
  'if_icmple', 'if_icmpgt', 'if_icmplt', 'if_icmpge', 'ifgt', 'ifle', 'ifnonnull', 'ifnull',
]);

function parsePredicate(text) {
  // Reconstruct the MCreator spawn-predicate structure from javap text.
  // Returns {
  //   gamerule: string|null,
  //   lightRule: 'darkness'|'none',
  //   referencesOverworldDimension / referencesNetherDimension / referencesEndDimension,
  //   exclusionBiomes: string[],
  //   acceptanceTags: string[],       // strings resolved via TagKey (e.g. minecraft:is_overworld)
  //   acceptanceBiomes: string[],     // bare biome ids resolved via Holder.is
  //   acceptanceChecks: [{kind:'tag'|'biome', value, outcome:'accept'|'reject'}],
  // }
  const gamerule = (text.match(/BornInChaosV1ModGameRules\.(\w+):/g) || [])
    .map(s => s.replace('BornInChaosV1ModGameRules.', '').replace(':', ''))[0] || null;

  const hasSky = text.includes('m_46861_');
  const hasLight = text.includes('m_46803_');
  const lightRule = (hasSky || hasLight) ? 'darkness' : 'none';
  const referencesOverworldDimension = text.includes('f_46428_');
  const referencesNetherDimension = text.includes('f_46431_');
  const referencesEndDimension = text.includes('f_46427_');

  const instrs = parseInstructions(text);

  // Resolve a jump target (numeric offset in javap output) to accept/reject by
  // inspecting the instruction at the target label.
  const resultOfJump = (targetOffset) => {
    for (const ins of instrs) {
      if (ins.offset < targetOffset) continue;
      if (ins.op === 'iconst_1') return 'accept';
      if (ins.op === 'iconst_0') return 'reject';
      if (ins.op === 'ireturn' || ins.op === 'return') return 'reject';
    }
    return 'unknown';
  };
  // For `ifne` the jump is taken when the is() result is true (match);
  // for `ifeq` the jump is taken when it is false, so a match falls through
  // to the instruction right after the jump.
  const JUMP_ON_TRUE = new Set(['ifne', 'ifnonnull', 'ifgt', 'ifle']);
  const JUMP_ON_FALSE = new Set(['ifeq', 'ifnull', 'if_icmple', 'if_icmpge']);
  const outcomeOf = (k, targetOffset, fallthroughOffset) => {
    if (JUMP_ON_TRUE.has(instrs[k].op)) return resultOfJump(targetOffset);
    if (JUMP_ON_FALSE.has(instrs[k].op)) {
      const r = resultOfJump(fallthroughOffset);
      return r;
    }
    return 'unknown';
  };

  const acceptanceTags = [];
  const acceptanceBiomes = [];
  const exclusionBiomes = [];
  const acceptanceChecks = [];

  for (let i = 0; i < instrs.length; i++) {
    const ins = instrs[i];
    if (ins.op !== 'ldc' && ins.op !== 'ldc_w') continue;
    const sm = ins.comment.match(/String\s+([^\s]+)/);
    if (!sm) continue;
    const value = sm[1];
    // Find the next Holder.is (biome) / tag is call within a short window.
    // javap puts the called method in the trailing comment for invokeinterface.
    let kind = null;
    let callIdx = -1;
    for (let j = i + 1; j < Math.min(i + 14, instrs.length); j++) {
      if (instrs[j].comment.includes('m_203656_')) { kind = 'tag'; callIdx = j; break; }
      if (instrs[j].comment.includes('m_203373_')) { kind = 'biome'; callIdx = j; break; }
    }
    if (kind === null) continue;
    // First conditional jump after the is() call.
    let outcome = null;
    for (let k = callIdx + 1; k < Math.min(callIdx + 6, instrs.length); k++) {
      const c = instrs[k];
      if (JUMP_OPS.has(c.op)) {
        const t = c.args.match(/(\d+)/);
        if (t) {
          const fallthrough = k + 1 < instrs.length ? instrs[k + 1].offset : null;
          outcome = outcomeOf(k, Number(t[1]), fallthrough);
        }
        break;
      }
    }
    if (outcome === null) continue;
    acceptanceChecks.push({ kind, value, outcome });
    if (kind === 'tag') {
      if (outcome === 'accept') acceptanceTags.push(value);
    } else {
      if (outcome === 'accept') acceptanceBiomes.push(value);
      else exclusionBiomes.push(value);
    }
  }

  return {
    gamerule,
    lightRule,
    referencesOverworldDimension,
    referencesNetherDimension,
    referencesEndDimension,
    exclusionBiomes: [...new Set(exclusionBiomes)],
    acceptanceTags: [...new Set(acceptanceTags)],
    acceptanceBiomes: [...new Set(acceptanceBiomes)],
    acceptanceChecks,
    _instrCount: instrs.length,
  };
}

// ---- dimension mapping -------------------------------------------------------

function dimensionReachability(modifierBiomes, pred) {
  // modifierBiomes: ['basalt_deltas','nether_wastes'] or { type: 'forge:any' }
  const isAny = modifierBiomes && modifierBiomes.type === 'forge:any';
  const explicit = Array.isArray(modifierBiomes) ? modifierBiomes : [];
  const nether = new Set();
  const end = new Set();
  let overworld = false;
  let overworldViaTags = false;
  let anyBiome = isAny;

  if (isAny || explicit.length === 0) {
    overworldViaTags = pred.acceptanceTags.includes('minecraft:is_overworld')
      || pred.acceptanceTags.some(t => t.startsWith('terralith:'));
    if (pred.referencesOverworldDimension) {
      overworld = overworldViaTags;
    } else {
      // No dimension gate: the biome/tag acceptance chain decides in every dimension.
      // For the locked BiC roster all gate-less chains reference overworld-only biomes
      // or tags (is_nether/hot pair is dead in vanilla 1.20.1: no hot tag exists).
      overworld = pred.acceptanceBiomes.length > 0 || pred.acceptanceTags.length > 0;
    }
    for (const b of pred.acceptanceBiomes) {
      if (NETHER_BIOMES.has(b)) nether.add(b);
      if (END_BIOMES.has(b)) end.add(b);
    }
  }
  for (const b of explicit) {
    if (NETHER_BIOMES.has(b)) nether.add(b);
    if (END_BIOMES.has(b)) end.add(b);
  }
  // Explicit overworld-only biome lists (plains etc.) still mean overworld reach.
  if (explicit.length > 0 && !nether.size && !end.size) overworld = true;
  // Gate-less predicates with only overworld-semantic tags/biomes: classified by caller.
  return { overworld, overworldViaTags, nether: [...nether].sort(), end: [...end].sort(), anyBiome };
}

function classifyPredicate(pred) {
  const r = dimensionReachability({ type: 'forge:any' }, pred);
  return {
    gamerule: pred.gamerule,
    lightRule: pred.lightRule,
    referencesOverworldDimension: pred.referencesOverworldDimension,
    exclusionBiomes: pred.exclusionBiomes,
    acceptanceTags: pred.acceptanceTags,
    acceptanceBiomes: pred.acceptanceBiomes,
    reachability: r,
  };
}

// ---- weight share summary ----------------------------------------------------

function mmAddition(vanillaBiomeSpawns) {
  const added = {};
  for (const [mutant, vanilla] of Object.entries(MM_MUTANTS)) {
    if (vanillaBiomeSpawns[vanilla]) {
      added[mutant] = Math.max(1, Math.floor(vanillaBiomeSpawns[vanilla].weight * MM_DILUTION));
    }
  }
  return added;
}

function biomeWeightSummary(bicRows) {
  // bicRows: [{ entity, weight, minCount, maxCount, netherBiomes: [], endBiomes: [], lightRule }]
  const out = {};
  for (const biome of Object.keys(VANILLA_MONSTER_SPAWNS)) {
    const vanilla = VANILLA_MONSTER_SPAWNS[biome];
    const vanillaTotal = Object.values(vanilla).reduce((s, v) => s + v.weight, 0);
    const bic = bicRows
      .filter(r => r.netherBiomes.includes(biome) || r.endBiomes.includes(biome))
      .map(r => ({ entity: r.entity, weight: r.weight, minCount: r.minCount, maxCount: r.maxCount, lightRule: r.lightRule }));
    const bicTotal = bic.reduce((s, r) => s + r.weight, 0);
    const mm = mmAddition(vanilla);
    const mmTotal = Object.values(mm).reduce((s, w) => s + w, 0);
    const total = vanillaTotal + bicTotal + mmTotal;
    out[biome] = {
      vanilla: Object.entries(vanilla).map(([e, v]) => ({ entity: 'minecraft:' + e, ...v })),
      vanillaWeight: vanillaTotal,
      bicSpawns: bic,
      bicWeight: bicTotal,
      mutantMonsters: Object.entries(mm).map(([e, w]) => ({ entity: 'mutantmonsters:' + e, weight: w, minCount: 1, maxCount: 1 })),
      mutantMonstersWeight: mmTotal,
      totalWeight: total,
      nonVanillaEventShare: total === 0 ? 0 : Number(((bicTotal + mmTotal) / total).toFixed(4)),
    };
  }
  return out;
}

// ---- main --------------------------------------------------------------------

function run(jarPath) {
  if (!jarPath) throw new Error('usage: node audit-dimension-spawn-map.cjs <BiC-JAR> [--write <out.json>]');
  const jar = archive(jarPath);
  const modifiers = [];
  for (const p of jar.names.filter(n => n.includes('/forge/biome_modifier/') && n.endsWith('.json'))) {
    const mod = JSON.parse(jar.read(p));
    if (mod.type !== 'forge:add_spawns') continue;
    for (const spawn of [].concat(mod.spawners)) {
      modifiers.push({
        file: p,
        entity: spawn.type,
        weight: spawn.weight,
        minCount: spawn.minCount,
        maxCount: spawn.maxCount,
        biomes: mod.biomes,
      });
    }
  }
  modifiers.sort((a, b) => a.entity.localeCompare(b.entity));

  const stem = 'net/mcreator/borninchaosv/entity/';
  const entityClasses = jar.names.filter(n => n.startsWith(stem) && n.endsWith('Entity.class'));

  function entityClassFor(id) {
    const expected = id.split(':')[1].replaceAll('_', '') + 'entity.class';
    const p = entityClasses.find(n => n.split('/').pop().toLowerCase() === expected);
    if (!p) throw new Error('Unresolved entity class for ' + id);
    return p.slice(0, -6).replaceAll('/', '.');
  }

  const classes = [];
  const procNames = new Map();
  for (const m of modifiers) {
    const cls = entityClassFor(m.entity);
    if (!classes.includes(cls)) classes.push(cls);
    procNames.set(m.entity, null);
  }

  const output = execFileSync('javap', ['-p', '-c', '-cp', jarPath, ...classes], { encoding: 'utf8', maxBuffer: 128 * 1024 * 1024 });
  const blocks = new Map(output.split(/(?=Compiled from ")/).filter(Boolean).map(text => {
    const name = text.match(/\bclass ([\w.$]+)/);
    if (!name) throw new Error('unrecognized javap output');
    return [name[1], text];
  }));

  const rows = [];
  for (const m of modifiers) {
    const cls = entityClassFor(m.entity);
    const text = blocks.get(cls);
    const lambda = text?.match(/private static boolean lambda\$init\$\d+\(net\.minecraft\.world\.entity\.EntityType[^\n]*\r?\n([\s\S]+?)(?:\r?\n\s*\r?\n|\r?\n})/);
    const delegate = lambda?.[1].match(/procedures\/(\w+)\.execute:[^\n]*\)Z\s+\d+: ireturn/);
    if (!text?.includes('SpawnPlacements.m_21754_') || !delegate) {
      throw new Error('Inspect unsupported placement implementation for ' + m.entity);
    }
    const proc = 'net.mcreator.borninchaosv.procedures.' + delegate[1];
    procNames.set(m.entity, delegate[1]);
  }
  const procs = [...new Set([...procNames.values()])];
  const procOutput = execFileSync('javap', ['-p', '-c', '-cp', jarPath, ...procs.map(p => 'net.mcreator.borninchaosv.procedures.' + p)], { encoding: 'utf8', maxBuffer: 128 * 1024 * 1024 });
  const procBlocks = new Map(procOutput.split(/(?=Compiled from ")/).filter(Boolean).map(text => {
    const name = text.match(/\bclass ([\w.$]+)/);
    return [name[1], text];
  }));

  for (const m of modifiers) {
    const procClass = 'net.mcreator.borninchaosv.procedures.' + procNames.get(m.entity);
    const pred = parsePredicate(procBlocks.get(procClass));
    const cls = classifyPredicate(pred);
    const reach = dimensionReachability(m.biomes, pred);
    rows.push({
      entity: m.entity,
      modifierFile: m.file,
      weight: m.weight,
      minCount: m.minCount,
      maxCount: m.maxCount,
      modifierBiomes: m.biomes,
      procedure: procNames.get(m.entity),
      gamerule: cls.gamerule,
      lightRule: cls.lightRule,
      exclusionBiomes: cls.exclusionBiomes,
      acceptanceTags: cls.acceptanceTags,
      acceptanceBiomes: cls.acceptanceBiomes,
      overworld: reach.overworld,
      overworldViaTags: reach.overworldViaTags,
      netherBiomes: reach.nether,
      endBiomes: reach.end,
    });
  }

  const summary = biomeWeightSummary(rows);
  return { jar: path.basename(jarPath), generatedAt: new Date().toISOString(), entities: rows, biomeWeightSummary: summary };
}

if (require.main === module) {
  const [jarPath, ...args] = process.argv.slice(2);
  const writeIdx = args.indexOf('--write');
  const outPath = writeIdx >= 0 ? args[writeIdx + 1] : null;
  const result = run(jarPath);
  console.log('entity'.padEnd(36), 'w'.padStart(3), 'grp', 'light'.padEnd(9), 'biomes→', 'nether'.padEnd(22), 'end'.padEnd(16), 'procedure');
  for (const r of result.entities) {
    const b = Array.isArray(r.modifierBiomes) ? r.modifierBiomes.join('+') : (r.modifierBiomes.type || 'any');
    console.log(
      r.entity.padEnd(36),
      String(r.weight).padStart(3),
      (r.minCount + '-' + r.maxCount).padStart(4),
      r.lightRule.padEnd(9),
      b.padEnd(14).slice(0, 14),
      (r.netherBiomes.join(',') || '-').padEnd(22),
      (r.endBiomes.join(',') || '-').padEnd(16),
      r.procedure,
    );
  }
  console.log('\nPer-biome natural spawn weight shares (monster category, vanilla+BiC+MM):');
  for (const [biome, s] of Object.entries(result.biomeWeightSummary)) {
    console.log(
      biome.padEnd(20),
      'vanilla', String(s.vanillaWeight).padStart(4),
      '+ BiC', String(s.bicWeight).padStart(4),
      '+ MM', String(s.mutantMonstersWeight).padStart(3),
      '=> non-vanilla event share', (s.nonVanillaEventShare * 100).toFixed(1) + '%',
      s.bicSpawns.length ? '(' + s.bicSpawns.map(x => x.entity.split(':')[1] + ' w' + x.weight).join(', ') + ')' : '',
    );
  }
  if (outPath) {
    fs.mkdirSync(path.dirname(outPath), { recursive: true });
    fs.writeFileSync(outPath, JSON.stringify(result, null, 2) + '\n');
    console.log('\nwrote', outPath);
  }
}

module.exports = { parsePredicate, classifyPredicate, dimensionReachability, biomeWeightSummary, mmAddition, VANILLA_MONSTER_SPAWNS, NETHER_BIOMES, END_BIOMES, MM_DILUTION, MM_MUTANTS, parseInstructions };
