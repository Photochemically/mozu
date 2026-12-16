'use strict';
// Silent Gear 3.6.7 战利品来源只读审查。
// 只读锁定原件：Silent Gear JAR、Silent Lib JAR、WDA JAR、Forge SRG JAR 与本仓库地牢目录。
// 不执行模组代码、不写游戏文件、不加载 Forge。javap 只读字节码，缺原件或指令对不上即报错，不得视为通过。
//
// 运行（在仓库根目录）：
//   node work/l13/silent-gear-review/audit-silent-gear.cjs           # 与已提交证据逐字段比对
//   node work/l13/silent-gear-review/audit-silent-gear.cjs --write   # 重建本目录证据
// 三个模组 JAR 必须由环境变量指定（不在仓库内提交本机绝对路径），Forge SRG 缺省取仓库内 gradle-cache 相对路径：
//   MOZU_SILENT_GEAR_JAR   Silent Gear 3.6.7（必填）
//   MOZU_SILENT_LIB_JAR    Silent Lib 8.0.0（必填）
//   MOZU_WDA_JAR           When Dungeons Arise 2.1.58（必填）
//   MOZU_FORGE_SRG_JAR     Forge 1.20.1-47.4.10 SRG（可选）
// javap 取自 JAVA_HOME，缺省回落 PATH。
const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');
const paths = require('./source-paths.cjs');
const {forgeChain,gearChain} = require('./runtime.cjs');
const {verifyInstance} = require('../loot-injection-review/audit-loot-injection.cjs');
const { execFileSync } = require('node:child_process');
const { archive } = require('../audit-lib.cjs');
const { inspect, forgeDefault } = require('../pumpkin-review/audit-pumpkin-review.cjs');

const REPORT = path.join(__dirname, 'silent-gear-review.json');
const REPO = path.join(__dirname, '..', '..', '..');

// 清单锁定的 SHA-256（小写）。
const SHA = {
  minecraft:'56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f',
  silentgear: '0f438b1919544e6ba0b4e44ee4496d7dfab878f90c9ab02cca46507217e0dc5a',
  silentlib: '9ca45fb6d723474d145227bed27dd1791cca30ac96fd8f05084417b0779e0e01',
  wda: 'f8f1254dbe7ed7c1d5403f20361a36f0d0587c82b71313e3f427c7f1ce7c8a90',
  forge: '957f5200408e803d94c9a71efcebc34148c433eb91b648e3e8b071f466651d1f',
};

// Silent Gear 原件类名，原版调用使用 Forge SRG 名。
const SG = {
  injector: 'net.silentchaos512.gear.setup.SgLoot$Injector',
  tables: 'net.silentchaos512.gear.setup.SgLoot$Injector$Tables',
  loot: 'net.silentchaos512.gear.setup.SgLoot',
  randomGearCommand: 'net.silentchaos512.gear.command.RandomGearCommand',
};
// 8 张被注入的原版表（顺序稳定：5 箱 + 3 实体）。
const INJECT_CHESTS = [
  'minecraft:chests/bastion_bridge',
  'minecraft:chests/bastion_other',
  'minecraft:chests/bastion_treasure',
  'minecraft:chests/nether_bridge',
  'minecraft:chests/ruined_portal',
];
const INJECT_ENTITIES = [
  'minecraft:entities/cave_spider',
  'minecraft:entities/spider',
  'minecraft:entities/zombie_villager',
];
const INJECT_TARGETS = [...INJECT_CHESTS, ...INJECT_ENTITIES];

function inputs() {
  // 模组 JAR 位置由环境变量提供，不在仓库内提交本机绝对路径。
  const need = (name, hint) => {
    const v = process.env[name];
    assert.ok(v, 'Missing ' + name + ' (set it to the ' + hint + ' path)');
    return v;
  };
  const files = {
    silentgear: need('MOZU_SILENT_GEAR_JAR', 'Silent Gear 3.6.7'),
    silentlib: need('MOZU_SILENT_LIB_JAR', 'Silent Lib 8.0.0'),
    wda: need('MOZU_WDA_JAR', 'When Dungeons Arise 2.1.58'),
    minecraft: process.env.MOZU_MC_JAR || path.join(REPO,'work/l13/gradle-cache/caches/forge_gradle/minecraft_repo/versions/1.20.1/client.jar'),
    forge: process.env.MOZU_FORGE_SRG_JAR || forgeDefault('srg'),
  };
  const jars = {};
  for (const [key, file] of Object.entries(files)) {
    const jar = archive(file);
    assert.equal(jar.sha256, SHA[key], key + ' digest mismatch');
    jars[key] = jar;
  }
  return { jars, files };
}

// ---------- 数据资源（读 JSON） ----------
function json(jar, file) { return JSON.parse(jar.read(file).toString('utf8')); }

// 提取战利品表的条目名（物品 / 子表 / 标签），返回去重排序列表。
function lootNames(raw) {
  const items = new Set(), subTables = new Set();
  paths.entries(raw,e=>{
    if(e.type==='minecraft:item')items.add(e.name);
    else if(e.type==='minecraft:loot_table')subTables.add(e.name);
    else assert.equal(e.type,'minecraft:empty','Unreviewed injected tag');
  });
  return { items: [...items].sort(), subTables: [...subTables].sort() };
}

// 注入表：8 张，内容不含原版子表、只含 silentgear 物品（材料）。
function injectFacts(jar) {
  const rows = {};
  for (const target of INJECT_TARGETS) {
    const [ns, p] = target.split(':');
    const file = 'data/silentgear/loot_tables/inject/' + ns + '/' + p + '.json';
    const raw = json(jar, file);
    const { items, subTables } = lootNames(raw);
    assert.deepEqual(subTables, [], 'Injected table must not reference subtables: ' + target);
    for (const item of items) assert.ok(item.startsWith('silentgear:'), 'Foreign item in inject table ' + target + ': ' + item);
    assert.ok(items.length,'Empty injection table');
    rows[target] = { type: raw.type, items };
    if(INJECT_ENTITIES.includes(target)) {
      const [pool]=raw.pools;
      assert.equal(pool.rolls,1);
      assert.equal(pool.entries.length,1);
      assert.equal(raw.pools.length,1);
      const [entry]=pool.entries;
      rows[target].conditions=entry.conditions;
      rows[target].functions=entry.functions||[];
    }
  }
  return { count: INJECT_TARGETS.length, rows };
}

// 随机装备表：32 张，仅用 select_tier 函数，不引用子表。
function randomGearFacts(jar) {
  const files = jar.names.filter(n => n.startsWith('data/silentgear/loot_tables/random_gear/') && n.endsWith('.json'));
  assert(files.length,'No random gear tables');
  const rows = files.map(n => ({ path: n.split('/').at(-1), raw: json(jar, n) }));
  for (const r of rows) {
    assert.equal(r.raw.type, 'minecraft:gift', 'random_gear must be gift type: ' + r.path);
    const { subTables } = lootNames(r.raw);
    assert.deepEqual(subTables, [], 'random_gear must not reference subtables: ' + r.path);
  }
  return { count: rows.length, types: rows.map(r => r.raw.type).filter((t, i, a) => a.indexOf(t) === i) };
}

// 全局战利品修改器：仅 bonus_drops_trait + magmatic_smelting（trait 门控），非注入表。
function modifierFacts(jar) {
  const g = json(jar, 'data/forge/loot_modifiers/global_loot_modifiers.json');
  assert.equal(g.replace, false);
  assert.deepEqual(g.entries, ['silentgear:bonus_drops_trait', 'silentgear:magmatic_smelting']);
  const bonus=json(jar,'data/silentgear/loot_modifiers/bonus_drops_trait.json');
  assert.equal(bonus.type,g.entries[0]);
  assert.deepEqual(bonus.conditions,[]);
  const magmatic = json(jar, 'data/silentgear/loot_modifiers/magmatic_smelting.json');
  assert.equal(magmatic.type, 'silentgear:magmatic_smelting');
  assert.ok(magmatic.conditions.some(c => c.condition === 'silentgear:has_trait' && c.trait === 'silentgear:magmatic'));
  return { entries: g.entries, replace: g.replace,bonus,magmatic };
}

// ---------- 字节码：注入机制 + Forge 事件链 ----------
// javap -v 取运行时可见注解。
function annotations(jarFile, cls) {
  const exe = process.env.JAVA_HOME
    ? path.join(process.env.JAVA_HOME, 'bin', process.platform === 'win32' ? 'javap.exe' : 'javap')
    : 'javap';
  const out = execFileSync(exe, ['-J-Duser.language=en', '-v', '-p', '-classpath', jarFile, cls], { encoding: 'utf8', maxBuffer: 16 * 1024 * 1024 });
  return out;
}

// 纯标记检查（可对变异后的指令行做反例）。
function checkLoadBody(lines) {
  assert.ok(lines.some(l => l.includes('LootTableLoadEvent.getName')), 'missing getName');
  assert.ok(lines.some(l => l.includes('SgLoot$Injector$Tables.get')), 'missing Tables.get');
  assert.ok(lines.some(l => l.includes('Optional.ifPresent')), 'missing Optional.ifPresent');
}
function checkNoConfigGate(lines) {
  assert.ok(!lines.some(l => /Config|spec|isLoaded/.test(l)), 'unexpected config gate in onLootTableLoad');
}
function checkMergeBody(lines) {
  assert.ok(lines.some(l => l.includes('String silentgear_injected')), 'missing pool name');
  assert.ok(lines.some(l => l.includes('LootTableReference.m_79776_')), 'missing LootTableReference');
  assert.ok(lines.some(l => l.includes('LootTable.addPool')), 'missing addPool');
}

function checkSubscriber(ann,method) {
  assert(/RuntimeVisibleAnnotations:\s+\d+:.*\r?\n\s+net\.minecraftforge\.fml\.common\.Mod\$EventBusSubscriber/m.test(ann));
  const body=ann.split('public static void '+method+'(')[1]?.split(/\r?\n  (?:private|public|protected) /)[0];
  assert(body && /RuntimeVisibleAnnotations:\s+\d+:.*\r?\n\s+net\.minecraftforge\.eventbus\.api\.SubscribeEvent/m.test(body),method);
}

function injectionMechanism(sgFile) {
  const api = inspect(sgFile, [SG.injector, SG.tables, SG.loot]);

  // 1. 注入器被 Forge 事件总线自动注册，方法标 @SubscribeEvent。
  const ann = annotations(sgFile, SG.injector);
  checkSubscriber(ann,'onLootTableLoad');
  checkSubscriber(annotations(sgFile,'net.silentchaos512.gear.event.DropsHandler'),'onEntityDrops');

  // 2. 事件已派发时才进入此方法。加载器的内置资源分支另见 runtime.cjs。
  const load = api.code(SG.injector, 'onLootTableLoad');
  checkLoadBody(load);
  checkNoConfigGate(load);

  // 3. lambda：追加名为 silentgear_injected 的 LootTableReference 池。
  checkMergeBody(api.code(SG.injector, 'lambda$onLootTableLoad$0'));

  // 4. Tables 静态初始化：8 张原版表各调用一次 inject。
  const tinit = api.code(SG.tables, '<clinit>');
  assert.equal(tinit.filter(l => l.includes('Method inject:')).length, 8, 'expected 8 inject() calls');
  for (const marker of ['BuiltInLootTables.f_78760_', 'BuiltInLootTables.f_78697_', 'BuiltInLootTables.f_78698_',
    'BuiltInLootTables.f_78699_', 'BuiltInLootTables.f_78701_', 'EntityType.f_20554_', 'EntityType.f_20479_',
    'EntityType.f_20530_']) {
    assert.ok(tinit.some(l => l.includes(marker)), 'missing mapping source ' + marker);
  }
  const inject = api.code(SG.tables, 'inject');
  assert.ok(inject.some(l => l.includes('SilentGear.getId')), 'inject() must build silentgear id');
  assert.ok(inject.some(l => l.includes('Map.put')), 'inject() must store mapping');

  // 5. SgLoot 注册 select_tier / set_parts / has_trait / 两个修改器（随机装备与 trait 修改器就绪）。
  const reg = api.code(SG.loot, '<clinit>');
  for (const s of ['String has_trait', 'String select_tier', 'String set_parts', 'String bonus_drops_trait', 'String magmatic_smelting']) {
    assert.ok(reg.some(l => l.includes(s)), 'missing registration ' + s);
  }

  return {
    eventBusSubscriber: true,
    subscribeEvent: true,
    noConfigGate: true,
    mergePoolName: 'silentgear_injected',
    mergeEntry: 'LootTableReference',
    mappingCount: 8,
  };
}

function checkGifts(jar) {
  const files=jar.names.filter(n=>n.startsWith('data/silentgear/loot_tables/') && n.endsWith('.json')).sort();
  const weights=[3,5,2];
  for(const name of files) {
    const raw=json(jar,name);
    if(!name.includes('/random_gear/')) {
      assert(!paths.references(raw).some(id=>id.startsWith('silentgear:random_gear/')),name);
      continue;
    }
    assert.equal(raw.pools.length,1);
    const pool=raw.pools[0];
    assert.equal(pool.rolls,1);
    assert.deepEqual(pool.entries.map(e=>e.weight),weights);
    for(const [i,entry] of pool.entries.entries())
      assert.deepEqual(entry.functions,[{function:'silentgear:select_tier',tier:i+1}]);
  }
  return {tiers:[1,2,3],weights};
}

function checkInstance(mods,unresolved) {
  const config=path.resolve(mods,'../config');
  const raw=fs.readFileSync(path.join(config,'silentgear-common.toml'),'utf8');
  const section=raw.split(/^\[sinew\]\s*$/m);
  assert.equal(section.length,2);
  const fields=section[1].split(/^\s*\[/m)[0].split(/\r?\n/).map(l=>l.trim()).filter(l=>l && !l.startsWith('#'));
  const values=Object.fromEntries(fields.map(f=>f.split(/\s*=\s*/)));
  assert.equal(fields.length,2);
  assert.equal(Number(values.dropRate),0.2);
  assert.deepEqual(JSON.parse(values.dropsFrom),['minecraft:cow','minecraft:pig','minecraft:sheep']);
  const apo=require('../loot-injection-review/loot-injection-review.json');
  assert.equal(verifyInstance(path.join(config,'apotheosis/adventure.cfg'),apo.bytecode.defaultLists),6);
  assert(!apo.bytecode.defaultLists['Equipment Type Overrides'].some(s=>s.includes('silentgear:')));
  const pathsToCheck=new Set([...INJECT_TARGETS,...Object.keys(unresolved)]
    .map(id=>'data/'+id.replace(':','/loot_tables/')+'.json'));
  for(const p of pathsToCheck)assert(!fs.existsSync(path.resolve(mods,'../kubejs',p)),'KubeJS override: '+p);
  for(const f of fs.readdirSync(mods).filter(n=>n.endsWith('.jar'))) {
    const overrides=archive(path.join(mods,f)).names.filter(n=>pathsToCheck.has(n));
    assert.deepEqual(overrides,[],'Review top-level mod loot overrides: '+f);
  }
}

// ---------- 本仓库地牢目录（只读交叉引用） ----------
function catalogFacts() {
  const dir = path.join(REPO, 'work', 'l13', 'bridge', 'src', 'main', 'resources', 'data', 'expedition_bridge', 'expedition_dungeons');
  const entries = [];
  for (const f of fs.readdirSync(dir).filter(x => x.endsWith('.json'))) {
    const d = JSON.parse(fs.readFileSync(path.join(dir, f), 'utf8'));
    if (d.provider !== 'wda') continue;
    entries.push({ id: f.replace(/\.json$/, ''), target: d.target, tiers: d.tiers || [], tierWeights: d.tier_weights || [] });
  }
  entries.sort((a, b) => a.id.localeCompare(b.id));
  return { enabled:JSON.parse(fs.readFileSync(path.join(dir,'settings.json'),'utf8')).enabled,wdaCount:entries.length,entries };
}

function buildEvidence(input = inputs()) {
  const { jars } = input;
  const inject = injectFacts(jars.silentgear);
  const randomGear = randomGearFacts(jars.silentgear);
  const modifiers = modifierFacts(jars.silentgear);
  const mechanism = injectionMechanism(input.files.silentgear);
  const chain = forgeChain(jars.forge, input.files.forge);
  const catalog=catalogFacts();
  const graph=paths.tables(jars.wda,jars.minecraft,INJECT_TARGETS);
  const chestRefs=paths.containers(jars.wda,graph,INJECT_TARGETS,catalog);
  const plague=paths.plague(jars.wda,graph,chestRefs,jars.silentgear);
  const affected=catalog.entries.filter(c=>Object.hasOwn(chestRefs.viaTable,c.target)).map(c=>c.id);
  assert.equal(randomGear.count,32);
  assert.equal(jars.silentgear.names.filter(n=>n.includes('/loot_tables/inject/') && n.endsWith('.json')).length,8);
  return {
    schema:2,sha256:Object.fromEntries(Object.entries(jars).map(([k,j])=>[k,j.sha256])),
    inject,randomGear:{...randomGear,...checkGifts(jars.silentgear)},modifiers,mechanism,forgeChain:chain,
    runtime:gearChain(input.files.silentgear),wda:{tableCount:graph.count,subtableRefs:graph.subtableRefs,chestRefs,plague},
    catalog:{...catalog,affected},injectTargets:INJECT_TARGETS,
  };
}

if(require.main===module) {
  const input=inputs(),result=buildEvidence(input);
  if(process.argv.includes('--check-instance')) {
    checkInstance(path.dirname(input.files.silentgear),result.wda.chestRefs.unresolved);
    console.log('Verified local sinew settings, adventure config and top-level mod/KubeJS target paths');
  }
  if(process.argv.includes('--write'))fs.writeFileSync(REPORT,JSON.stringify(result,null,1)+'\n');
  else assert.deepEqual(result,JSON.parse(fs.readFileSync(REPORT,'utf8')),'Silent Gear loot evidence drift');
  console.log('Verified '+result.inject.count+' injections, '+result.randomGear.count+' gift tables, '+
    result.wda.chestRefs.templates+' WDA templates and '+new Set(Object.values(result.wda.subtableRefs).flat()).size+' WDA referencing tables');
}

module.exports={inputs,buildEvidence,injectFacts,randomGearFacts,modifierFacts,injectionMechanism,
  forgeChain,catalogFacts,lootNames,checkLoadBody,checkNoConfigGate,checkMergeBody,
  SHA,INJECT_CHESTS,INJECT_ENTITIES,INJECT_TARGETS,SG};
