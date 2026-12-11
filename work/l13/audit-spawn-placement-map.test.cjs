const {test} = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const {randomUUID} = require('node:crypto');
const {spawnSync} = require('node:child_process');

const cache = path.join(process.env.GRADLE_USER_HOME || path.join(__dirname, 'gradle-cache'), 'caches', 'forge_gradle');
const version = '1.20.1-20230612.114412';
const jar = path.join(cache, 'mcp_repo', 'net', 'minecraft', 'joined', version, 'joined-' + version + '-srg.jar');
const mappings = path.join(cache, 'minecraft_user_repo', 'de', 'oceanlabs', 'mcp', 'mcp_config', version, 'srg_to_official_1.20.1.tsrg');
function run(input, map) {
  const result = spawnSync(process.execPath, [path.join(__dirname, 'audit-spawn-placement-map.cjs'), input, map], {encoding: 'utf8'});
  if (result.error) throw result.error;
  return result;
}
function assertFailure(result, reason) {
  assert.equal(result.status, 1);
  assert.equal(result.stdout, '', 'an incomplete report must not be emitted');
  assert.match(result.stderr, reason);
}

test('locked SRG registry resolves all seven candidates and filters out passive entities', () => {
  const result = run(jar, mappings);
  assert.equal(result.status, 0, result.stderr);
  for (const name of ['ZOMBIE', 'SKELETON', 'CREEPER', 'SPIDER', 'CAVE_SPIDER', 'WITCH', 'ENDERMAN']) {
    assert.match(result.stdout, new RegExp('^' + name + ' <- net/minecraft/world/entity/monster/Monster\\.m_219013_ \\[light,difficulty\\]$', 'm'));
  }
  assert.doesNotMatch(result.stdout, /^AXOLOTL /m);
});

test('unreadable bytecode fails without a report', () => {
  assertFailure(run(__filename + '.missing.jar', mappings), /Spawn placement audit failed/);
});

test('mapping input without EntityType fields is rejected', () => {
  assertFailure(run(jar, __filename), /No EntityType fields/);
});

test('mapping missing the name of one required candidate invalidates the whole report', t => {
  const alternate = path.join(os.tmpdir(), 'expedition-spawn-' + randomUUID() + '.tsrg');
  const original = fs.readFileSync(mappings, 'utf8');
  const changed = original.replace(/^(\tf_20558_ )CREEPER(\r?)$/m, '$1UNRECOGNIZED_CANDIDATE$2');
  assert.notEqual(changed, original);
  fs.writeFileSync(alternate, changed, {flag: 'wx'});
  t.after(() => fs.unlinkSync(alternate));
  assertFailure(run(jar, alternate), /Missing pocket candidate in SpawnPlacements: CREEPER/);
});
