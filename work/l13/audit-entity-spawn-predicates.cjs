// BiC 1.7.5 read-only audit. Print the registered spawn modifiers and the predicate invoked
// by each entity's placement lambda. --branches prints the procedure bytecode for manual
// review of AND/OR/negation; mentioning a dimension alone does not make it mandatory.
const {execFileSync} = require('node:child_process');
const {archive} = require('./audit-lib.cjs');
const [jarPath, ...args] = process.argv.slice(2);
if (!jarPath) throw Error('usage: node audit-entity-spawn-predicates.cjs <jar> [--ids a,b] [--branches]');
const jar = archive(jarPath);
const modifiers = new Map();
for (const path of jar.names.filter(name => name.includes('/forge/biome_modifier/') && name.endsWith('.json'))) {
  const mod = JSON.parse(jar.read(path));
  if (mod.type !== 'forge:add_spawns') continue;
  for (const spawn of [].concat(mod.spawners)) modifiers.set(spawn.type, mod.biomes);
}
const stem = 'net/mcreator/borninchaosv/';
const entityClasses = jar.names.filter(name => name.startsWith(stem + 'entity/') && name.endsWith('Entity.class'));
const selected = args.includes('--ids') ? args[args.indexOf('--ids') + 1].split(',').map(
  id => id.includes(':') ? id : 'born_in_chaos_v1:' + id) : [...modifiers.keys()].sort();

function disassemble(classes) {
  const output = execFileSync('javap', ['-p', '-c', '-cp', jarPath, ...classes], {encoding:'utf8', maxBuffer:64*1024*1024});
  return new Map(output.split(/(?=Compiled from ")/).filter(Boolean).map(text => {
    const name = text.match(/\bclass ([\w.$]+)/);
    if (!name) throw Error('unrecognized javap output');
    return [name[1], text];
  }));
}

const targets = selected.map(id => {
  if (!modifiers.has(id)) throw Error('No biome modifier for ' + id);
  const expected = id.split(':')[1].replaceAll('_', '') + 'entity.class';
  const path = entityClasses.find(name => name.split('/').pop().toLowerCase() === expected);
  if (!path) throw Error('Unresolved entity class for ' + id);
  return [id, path.slice(0, -6).replaceAll('/', '.')];
});
const entities = disassemble(targets.map(([,cls]) => cls));
const procedures = new Set();
for (const [id, cls] of targets) {
  const text = entities.get(cls);
  const lambda = text?.match(/private static boolean lambda\$init\$\d+\(net\.minecraft\.world\.entity\.EntityType[^\n]*\r?\n([\s\S]+?)(?:\r?\n\s*\r?\n|\r?\n})/);
  const delegate = lambda?.[1].match(/procedures\/(\w+)\.execute:[^\n]*\)Z\s+\d+: ireturn/);
  if (!text?.includes('SpawnPlacements.m_21754_') || !delegate) throw Error('Inspect unsupported placement implementation for ' + id);
  const procedure = 'net.mcreator.borninchaosv.procedures.' + delegate[1];
  procedures.add(procedure);
  console.log(id, JSON.stringify(modifiers.get(id)), '=>', delegate[1]);
}
if (args.includes('--branches')) {
  for (const text of disassemble([...procedures]).values()) console.log(text);
}
console.log(selected.length + ' entity IDs; ' + procedures.size + ' distinct placement procedures');
