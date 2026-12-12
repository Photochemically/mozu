// Read-only audit for the locked BiC 1.7.5 / Forge 1.20.1 build.
// node audit-dimension-spawn-map.cjs <BiC-JAR> [--vanilla <client-extra.jar>] [--write <out.json>]
// The candidate table is drawn BEFORE placement. Spatial compatibility is a
// separate upper bound, never a count or probability of successful spawns.
'use strict';

const { execFileSync } = require('node:child_process');
const { createHash } = require('node:crypto');
const fs = require('node:fs');
const path = require('node:path');
const { archive } = require('./audit-lib.cjs');
const manifest = require('../mod-audit/manifest.json');

const DEFAULT_VANILLA = path.join(process.env.GRADLE_USER_HOME || path.join(__dirname, 'gradle-cache'),
  'caches/forge_gradle/minecraft_repo/versions/1.20.1/client-extra.jar');
const LEVEL_FIELDS = new Map([
  ['f_46428_', 'overworld'], ['f_46429_', 'the_nether'], ['f_46430_', 'the_end'],
]);
const DIMENSIONS = { overworld: 'is_overworld', the_nether: 'is_nether', the_end: 'is_end' };
const MM_MUTANTS = {
  mutant_zombie: 'zombie', mutant_skeleton: 'skeleton',
  mutant_creeper: 'creeper', mutant_enderman: 'enderman',
};
const MM_DILUTION = 0.05; // reviewed instance, not live config discovery

function biomeId(value) {
  if (typeof value !== 'string' || !/^(?:[a-z0-9_.-]+:)?[a-z0-9_./-]+$/.test(value)) {
    throw Error('Unsupported biome id ' + JSON.stringify(value));
  }
  return value.replace(/^minecraft:/, ''); // never strip a foreign namespace
}

function loadVanilla(file = DEFAULT_VANILLA) {
  const jar = archive(file);
  if (JSON.parse(jar.read('version.json')).id !== '1.20.1') throw Error('Expected Minecraft 1.20.1 data');
  const json = p => JSON.parse(jar.read('data/minecraft/' + p + '.json'));
  const tags = new Map();
  for (const name of jar.names) {
    const m = name.match(/^data\/minecraft\/tags\/worldgen\/biome\/(.+)\.json$/);
    if (m) tags.set(m[1], JSON.parse(jar.read(name)).values);
  }
  const expanded = new Map();
  function resolveTag(tag, seen = new Set()) {
    if (expanded.has(tag)) return expanded.get(tag);
    if (seen.has(tag) || !tags.has(tag)) throw Error('Broken vanilla biome tag ' + tag);
    const result = new Set();
    for (const value of tags.get(tag)) {
      if (value.startsWith('#')) {
        for (const id of resolveTag(biomeId(value.slice(1)), new Set(seen).add(tag))) result.add(id);
      } else result.add(biomeId(value));
    }
    expanded.set(tag, result);
    return result;
  }
  for (const tag of tags.keys()) resolveTag(tag);
  const dimensions = {};
  const tables = {};
  for (const [dimension, tag] of Object.entries(DIMENSIONS)) {
    const biomes = [...resolveTag(tag)].sort();
    const type = json('dimension_type/' + dimension);
    if (typeof type.has_skylight !== 'boolean' || !biomes.length) throw Error('Missing dimension data');
    dimensions[dimension] = { hasSkylight: type.has_skylight, biomes };
    if (dimension === 'overworld') continue;
    for (const biome of biomes) {
      const data = json('worldgen/biome/' + biome);
      tables[biome] = { vanilla: data.spawners.monster, spawnCosts: data.spawn_costs ?? {} };
    }
  }
  return { dimensions, tags: expanded, tables };
}

function modifierMatches(selector, biome, tags) {
  if (selector?.type === 'forge:any') return true;
  if (Array.isArray(selector)) return selector.some(id => biomeId(id) === biome);
  if (typeof selector === 'string' && selector.startsWith('#')) {
    const tag = tags.get(biomeId(selector.slice(1)));
    if (!tag) throw Error('Unknown modifier tag ' + selector);
    return tag.has(biome);
  }
  return biomeId(selector) === biome;
}

// Only the execute method is relevant. Constructors also start at offset zero.
function parseInstructions(text) {
  const body = text.split(/public static boolean execute\([^\n]+/).pop().split(/\r?\n\s*\r?\n/)[0];
  const result = [];
  for (const line of body.split(/\r?\n/)) {
    const m = line.match(/^\s*(\d+):\s+([\w.]+)\s*([^/]*)(?:\/\/(.*))?$/);
    if (m) result.push({ offset: Number(m[1]), op: m[2], args: m[3].trim(), comment: (m[4] || '').trim() });
  }
  return result;
}

// Compile only spatial tests from the locked forward-branch MCreator methods.
// Preserve both successors of non-spatial gates (date, light, gamerule, etc.).
// Match the actual jump direction and target, including negated or nested tags.
function parsePredicate(text) {
  const code = parseInstructions(text);
  const offsets = new Map(code.map((ins, i) => [ins.offset, i]));
  if (!code.length || offsets.size !== code.length) throw Error('Missing or ambiguous placement method');
  const tags = new Set(), biomes = new Set(), dimensions = new Set();
  let key;
  const branches = code.map(({ op, args, comment }, i) => {
    const prev = code[i - 1];
    if (/^ldc(_w)?$/.test(op) && comment.startsWith('String ')) key = comment.slice(7);
    if (/m_203(656|373)_/.test(comment) && !/^(ifeq|ifne)$/.test(code[i + 1]?.op)) {
      throw Error('Unsupported Holder.is branch');
    }
    if (op === 'ireturn') {
      if (!/^iconst_[01]$/.test(prev?.op)) throw Error('Unsupported predicate return');
      return { accept: prev.op === 'iconst_1' };
    }
    if (op.endsWith('switch') || op.endsWith('return') || op === 'goto_w') throw Error('Unsupported branch ' + op);
    if (op !== 'goto' && !op.startsWith('if')) return null;
    const target = offsets.get(Number(args));
    if (!(target > i)) throw Error('Invalid placement jump to ' + args);
    if (op === 'goto') return { target, jump: () => true };
    let matches;
    if (/m_203(656|373)_/.test(prev.comment)) {
      const id = biomeId(key);
      key = undefined;
      if (prev.comment.includes('m_203656_')) {
        tags.add(id);
        matches = (_, biome, definitions) => definitions.get(id)?.has(biome) ?? false;
      } else {
        biomes.add(id);
        matches = (_, biome) => biome === id;
      }
    } else if (op === 'if_acmpne' || op === 'if_acmpeq') {
      const field = prev.comment.match(/\bLevel\.(f_\d+_):/)?.[1];
      const dim = LEVEL_FIELDS.get(field);
      if (!dim) throw Error('Unsupported dimension check ' + prev.comment);
      dimensions.add(dim);
      matches = dimension => dimension === dim;
    }
    if (!matches) return { target };
    const onMatch = op === 'ifne' || op === 'if_acmpeq';
    return { target, jump: (...input) => matches(...input) === onMatch };
  });
  function permits(dimension, biome, definitions) {
    // Forward branches allow one backwards pass. Do not infer success just
    // because a biome name appears before some later iconst_1.
    const ok = [];
    for (let i = branches.length - 1; i >= 0; i--) {
      const b = branches[i];
      if (b === null) ok[i] = ok[i + 1];
      else if ('accept' in b) ok[i] = b.accept;
      else if (!b.jump) ok[i] = ok[b.target] || ok[i + 1];
      else ok[i] = b.jump(dimension, biome, definitions) ? ok[b.target] : ok[i + 1];
    }
    if (typeof ok[0] !== 'boolean') throw Error('Incomplete placement method');
    return ok[0];
  }
  return {
    gamerules: [...new Set([...text.matchAll(/BornInChaosV1ModGameRules\.(\w+):/g)].map(m => m[1]))],
    checksLight: /m_46861_|m_46803_/.test(text),
    dimensionChecks: [...dimensions], referencedTags: [...tags], referencedBiomes: [...biomes], permits,
  };
}

function dimensionReachability(selector, pred, vanilla) {
  const at = dim => vanilla.dimensions[dim].biomes.filter(biome =>
    modifierMatches(selector, biome, vanilla.tags) && pred.permits(dim, biome, vanilla.tags));
  const overworld = at('overworld');
  return {
    overworld: overworld.length > 0, overworldExample: overworld[0] ?? null,
    netherBiomes: at('the_nether'), endBiomes: at('the_end'),
  };
}

// Forge adds each SpawnerData to EntityType.getCategory(), not always MONSTER.
// Read the same registration that supplies the BiC entity id.
function registrationCategories(text) {
  const result = new Map();
  const pattern = /\/\/ String ([a-z0-9_]+)\s*\r?\n[^\n]*invokedynamic[^\n]*\r?\n[^\n]*getstatic[^\n]*MobCategory\.(\w+):/g;
  for (const [, id, category] of text.matchAll(pattern)) {
    if (result.has(id)) throw Error('Ambiguous category for ' + id);
    result.set(id, category);
  }
  return result;
}

function mmAddition(vanilla, dilution = MM_DILUTION) {
  const added = [];
  if (dilution === 0) return added;
  for (const [mutant, counterpart] of Object.entries(MM_MUTANTS)) {
    const base = vanilla.find(r => r.type === 'minecraft:' + counterpart);
    if (base) added.push({
      type: 'mutantmonsters:' + mutant,
      weight: Math.max(1, Math.floor(base.weight * dilution)), minCount: 1, maxCount: 1,
    });
  }
  return added;
}

function weight(rows) {
  return rows.reduce((s, r) => s + r.weight, 0);
}

function biomeWeightSummary(rows, vanilla) {
  for (const row of rows) {
    if (!row.category || !Number.isSafeInteger(row.weight) || row.weight < 1) {
      throw Error('Missing category or invalid weight for ' + row.entity);
    }
  }
  const out = {};
  for (const [biome, table] of Object.entries(vanilla.tables)) {
    const injected = rows.filter(r => r.category === 'MONSTER' && modifierMatches(r.modifierBiomes, biome, vanilla.tags));
    const compatible = injected.filter(r => r.netherBiomes.includes(biome) || r.endBiomes.includes(biome));
    const mutants = mmAddition(table.vanilla);
    out[biome] = {
      ...table, vanillaWeight: weight(table.vanilla),
      mutantMonsters: mutants, mutantMonstersWeight: weight(mutants),
      bicInjectedCount: injected.length, bicInjectedWeight: weight(injected),
      rawMonsterWeight: weight(table.vanilla) + weight(injected) + weight(mutants),
      bicSpatialCandidates: compatible.map(r => r.entity),
      bicSpatialWeight: weight(compatible),
    };
  }
  return out;
}

function disassemble(file, classes) {
  const output = execFileSync('javap', ['-J-Duser.language=en', '-p', '-c', '-cp', file, ...classes], {
    encoding: 'utf8', maxBuffer: 128 * 1024 * 1024,
  });
  return new Map(output.split(/(?=Compiled from ")/).filter(Boolean).map(text => {
    const name = text.match(/\bclass ([\w.$]+)/);
    if (!name) throw Error('Unrecognized javap output');
    return [name[1], text];
  }));
}

function run(jarPath, vanillaPath = DEFAULT_VANILLA) {
  if (!jarPath) throw Error('usage: node audit-dimension-spawn-map.cjs <BiC-JAR> [--vanilla <client-extra.jar>] [--write <out.json>]');
  const locked = manifest.find(r => r.file === 'born_in_chaos_[Forge]1.20.1_1.7.5.jar');
  const sha256 = createHash('sha256').update(fs.readFileSync(jarPath)).digest('hex').toUpperCase();
  if (locked?.sha256 !== sha256) throw Error('Expected the locked Born in Chaos 1.7.5 JAR');
  const vanilla = loadVanilla(vanillaPath);
  const jar = archive(jarPath);
  const modifiers = [];
  for (const p of jar.names.filter(n => n.includes('/forge/biome_modifier/') && n.endsWith('.json'))) {
    const mod = JSON.parse(jar.read(p));
    if (mod.type !== 'forge:add_spawns') continue;
    for (const spawn of [].concat(mod.spawners)) {
      modifiers.push({
        entity: spawn.type, modifierFile: p, modifierBiomes: mod.biomes,
        weight: spawn.weight, minCount: spawn.minCount, maxCount: spawn.maxCount,
      });
    }
  }
  modifiers.sort((a, b) => a.entity.localeCompare(b.entity, 'en'));
  const stem = 'net/mcreator/borninchaosv/';
  const entityClasses = jar.names.filter(n => n.startsWith(stem + 'entity/') && n.endsWith('Entity.class'));
  function entityClassFor(id) {
    const expected = id.split(':')[1].replaceAll('_', '') + 'entity.class';
    const p = entityClasses.find(n => n.split('/').pop().toLowerCase() === expected);
    if (!p) throw Error('Unresolved entity class for ' + id);
    return p.slice(0, -6).replaceAll('/', '.');
  }
  const registry = 'net.mcreator.borninchaosv.init.BornInChaosV1ModEntities';
  const blocks = disassemble(jarPath, [registry, ...modifiers.map(m => entityClassFor(m.entity))]);
  const categories = registrationCategories(blocks.get(registry));
  for (const m of modifiers) {
    const text = blocks.get(entityClassFor(m.entity));
    const lambda = text?.match(/private static boolean lambda\$init\$\d+\(net\.minecraft\.world\.entity\.EntityType[^\n]*\r?\n([\s\S]+?)(?:\r?\n\s*\r?\n|\r?\n})/);
    const delegate = lambda?.[1].match(/procedures\/(\w+)\.execute:[^\n]*\)Z\s+\d+: ireturn/);
    m.category = categories.get(m.entity.split(':')[1]);
    if (!m.category || !text?.includes('SpawnPlacements.m_21754_') || !delegate) {
      throw Error('Inspect unsupported registration or placement for ' + m.entity);
    }
    m.procedure = delegate[1];
  }
  const prefix = 'net.mcreator.borninchaosv.procedures.';
  const procs = new Set(modifiers.map(m => prefix + m.procedure));
  const methods = disassemble(jarPath, [...procs]);
  const rows = modifiers.map(m => {
    const pred = parsePredicate(methods.get(prefix + m.procedure));
    const { permits, ...references } = pred;
    return { ...m, ...references, ...dimensionReachability(m.modifierBiomes, pred, vanilla) };
  });
  const missingTags = new Set(rows.flatMap(r => r.referencedTags).filter(tag => !vanilla.tags.has(tag)));
  return {
    schema: 2, jar: locked.file, sha256, minecraft: '1.20.1',
    scope: 'Vanilla biome tables and tags + BiC modifiers + modeled MM additions. No structures, pack overrides, events or live spawn rates.',
    spatialScope: 'Only modifier, dimension and biome branches. Light, gamerules, location, spawn costs, caps and later vetoes can still prevent spawning.',
    mmAssumptions: { version: '8.0.8', dilution: MM_DILUTION, mutantEndermanPlacement: 'nextInt(3) == 0 && checkMonsterSpawnRules' },
    vanillaDimensions: vanilla.dimensions,
    referencedTagsAbsentInVanilla: [...missingTags].sort(),
    entities: rows, biomeWeightSummary: biomeWeightSummary(rows, vanilla),
  };
}

if (require.main === module) {
  try {
    const [jar, ...args] = process.argv.slice(2);
    const opts = {};
    while (args.length) {
      const option = args.shift();
      if (!['--vanilla', '--write'].includes(option) || !args[0] || args[0].startsWith('--')) {
        throw Error('Invalid argument ' + option);
      }
      opts[option] = args.shift();
    }
    const report = run(jar, opts['--vanilla']);
    if (opts['--write']) {
      fs.mkdirSync(path.dirname(opts['--write']), { recursive: true });
      fs.writeFileSync(opts['--write'], JSON.stringify(report, null, 2) + '\n');
    }
    console.log('Static MONSTER weights before placement. Spatial candidates do not predict spawn rates.');
    for (const [biome, s] of Object.entries(report.biomeWeightSummary)) {
      console.log(biome, 'vanilla', s.vanillaWeight, '+ BiC', s.bicInjectedWeight, '+ MM', s.mutantMonstersWeight,
        '= raw', s.rawMonsterWeight, '| BiC spatial subset', s.bicSpatialWeight, s.bicSpatialCandidates.join(', '));
    }
  } catch (error) {
    console.error('Dimension audit failed:', error.message);
    process.exitCode = 1;
  }
}

module.exports = { loadVanilla, modifierMatches, parsePredicate, dimensionReachability, registrationCategories,
  biomeWeightSummary, mmAddition, run };
