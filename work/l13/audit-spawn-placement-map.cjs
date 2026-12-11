// Read-only audit of the pinned SRG jar. The labels are references found in the
// predicate and its same-class helpers. Other classes may impose further conditions.
const fs = require('node:fs');
const path = require('node:path');
const {execFileSync} = require('node:child_process');

const required = ['ZOMBIE', 'SKELETON', 'SPIDER', 'CAVE_SPIDER', 'CREEPER', 'WITCH', 'ENDERMAN'];

function audit(jar, mappings, all) {
  const fieldMap = new Map();
  let entityType = false;
  for (const line of fs.readFileSync(mappings, 'utf8').split(/\r?\n/)) {
    if (!line.startsWith('\t')) {
      entityType = line === 'net/minecraft/world/entity/EntityType net/minecraft/world/entity/EntityType';
    } else if (entityType) {
      const field = line.match(/^\t(f_\d+_) ([A-Z_0-9]+)$/);
      if (field) fieldMap.set(field[1], field[2]);
    }
  }
  if (!fieldMap.size) throw new Error('No EntityType fields in the supplied SRG-to-official mapping');
  const javap = process.env.JAVA_HOME
    ? path.join(process.env.JAVA_HOME, 'bin', process.platform === 'win32' ? 'javap.exe' : 'javap')
    : 'javap';
  function disassemble(owner, verbose = false) {
    const flags = verbose ? ['-p', '-v', '-c'] : ['-p', '-c'];
    return execFileSync(javap, [...flags, '-classpath', jar, owner], {encoding: 'utf8', maxBuffer: 64 * 1024 * 1024})
      .replace(/\r\n/g, '\n');
  }
  const types = disassemble('net.minecraft.world.entity.EntityType');
  const categories = new Map();
  let category;
  for (const line of types.split('\n')) {
    const cat = line.match(/getstatic.*\/\/ Field net\/minecraft\/world\/entity\/MobCategory\.(\w+):/);
    if (cat) category = cat[1];
    const field = line.match(/putstatic.*\/\/ Field (f_\d+_):Lnet\/minecraft\/world\/entity\/EntityType;/);
    if (field) {
      categories.set(field[1], category);
      category = undefined;
    }
  }

  const code = disassemble('net.minecraft.world.entity.SpawnPlacements', true);
  const initializer = code.match(/\n  static \{\};\n([\s\S]*?)\n\}/);
  const bootstrap = code.split('\nBootstrapMethods:\n')[1];
  if (!initializer || !bootstrap) throw new Error('Missing SpawnPlacements initializer or BootstrapMethods');
  const targets = new Map();
  for (const block of bootstrap.split(/(?=^  \d+: #)/m)) {
    const slot = block.match(/^  (\d+):/);
    const target = block.match(/^\s+#\d+ REF_invokeStatic ([\w/$]+)\.(m_\d+_):/m);
    if (slot && target) targets.set(slot[1], {owner: target[1], method: target[2]});
  }

  const placements = new Map();
  const registrations = initializer[1].split(/getstatic\s+#\d+\s+\/\/ Field net\/minecraft\/world\/entity\/EntityType\./).slice(1);
  for (const block of registrations) {
    const field = block.match(/^(f_\d+_):/)?.[1];
    const name = fieldMap.get(field);
    const slot = block.match(/invokedynamic.*\/\/ InvokeDynamic #(\d+):/)?.[1];
    const target = targets.get(slot);
    if (!name || !target || !categories.get(field)) throw new Error('Unresolved spawn registration: ' + (name || field || block.split('\n')[0]));
    if (all || categories.get(field) === 'MONSTER') placements.set(name, target);
  }
  for (const name of required) {
    if (!placements.has(name)) throw new Error('Missing pocket candidate in SpawnPlacements: ' + name);
  }

  const classes = new Map();
  function references({owner, method}) {
    if (!classes.has(owner)) classes.set(owner, disassemble(owner));
    const code = classes.get(owner);
    const bodies = new Map();
    for (const part of code.split(/\n(?=  \S)/)) {
      const name = part.match(/^  [^\n]* (m_\d+_)\(/)?.[1];
      if (name) bodies.set(name, part);
    }
    if (!bodies.get(method)?.includes('Code:')) throw new Error('Missing predicate body: ' + owner + '.' + method);
    const seen = new Set();
    function visit(name) {
      if (seen.has(name)) return;
      seen.add(name);
      const calls = bodies.get(name).matchAll(/invokestatic.*\/\/ Method (?:([\w/$]+)\.)?(m_\d+_):/g);
      for (const [, callee, helper] of calls) {
        if ((!callee || callee === owner) && bodies.has(helper)) visit(helper);
      }
    }
    visit(method);
    const body = [...seen].map(name => bodies.get(name)).join('\n');
    const patterns = {
      DIM_OVERWORLD: /f_46428_/, DIM_NETHER: /f_46429_/, DIM_END: /f_46430_/,
      light: /m_45524_|m_45517_|m_46803_|m_46849_|m_223569_|m_223570_/,
      sky: /m_45527_|m_46861_/, water: /m_46801_/, biome: /m_204166_|\/biome\//,
      nearbyPlayer: /m_45924_/, slimeChunk: /m_224681_/,
      time: /m_46461_|m_46468_/, structure: /\/structure\//, difficulty: /Difficulty/, fluid: /Fluid/
    };
    return Object.keys(patterns).filter(label => patterns[label].test(body));
  }
  // Buffer all results so a failed lookup cannot leave a partial report on stdout.
  return [...placements].map(([name, target]) =>
    name + ' <- ' + target.owner + '.' + target.method + ' [' + references(target).join(',') + ']');
}

const [jar, mappings, option, ...extra] = process.argv.slice(2);
if (!jar || !mappings || (option && option !== '--all') || extra.length) {
  console.error('usage: node audit-spawn-placement-map.cjs <joinedJar> <srgToOfficialTsrg> [--all]');
  process.exitCode = 2;
} else {
  try {
    console.log(audit(jar, mappings, option === '--all').join('\n'));
  } catch (error) {
    console.error('Spawn placement audit failed: ' + error.message);
    process.exitCode = 1;
  }
}
