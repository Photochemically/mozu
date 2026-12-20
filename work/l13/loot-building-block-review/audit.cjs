'use strict';
// B4 · WDA 大型建筑可拆建筑材料审查（下一批）。
// 在锁定 WDA 2.1.58、Minecraft 1.20.1（SRG + client）、Forge 47.4.10、Create 6.0.8、
// Immersive Engineering 10.2.0 原件上，复核 29 个候选目录里下一批可能被拆走的中值建筑材料：
// 石英、铜及氧化变体、青金石、煤、紫水晶、萤石、海晶灯、书架、干草块。
// 只读：不读存档、不启动游戏、不改掉落/开关/存档。
//
// 运行（仓库根目录）：
//   node work/l13/loot-building-block-review/audit.cjs            # 与 results.json 比对
//   node work/l13/loot-building-block-review/audit.cjs --write    # 重建本目录 results.json
// 原件路径可用 MOZU_WDA_JAR、MOZU_MC_JAR、MOZU_MC_SRG_JAR、MOZU_FORGE_UNIVERSAL_JAR、
// MOZU_FORGE_SRG_JAR、MOZU_CREATE_JAR、MOZU_IE_JAR 或 MOZU_MODS 覆盖。
const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');
const { archive, readNbt } = require('../audit-lib.cjs');
const base = require('../loot-static-sources-review/audit.cjs');

const OUT = path.join(__dirname, 'results.json');
const MODS = process.env.MOZU_MODS || 'C:/mods';

// 锁定原件指纹（wda / SRG 复用静态来源审查，client / forge / create / ie 与材料替代审查一致）。
const pins = {
  wda: base.pins.wda,
  vanilla: base.pins.vanilla,
  client: '56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f',
  forge: 'bb2f67fc423f09c30ac3d83ab629fa5cc6743a0ce1c2febae46602530f17c8f1',
  create: '6fbb910c367dbce8e4fc7e5bf64b6edd4de980906ed00af8e47e4af843c0d9b0',
  ie: '061dd0e8e066dc39277736d5607a47a18fee4aff428de3363882f96e5c405aaa',
};
const files = {
  wda: base.files.wda,
  vanilla: base.files.vanilla,
  client: process.env.MOZU_MC_JAR
    || path.join(__dirname, '../gradle-cache/caches/forge_gradle/minecraft_repo/versions/1.20.1/client.jar'),
  forge: process.env.MOZU_FORGE_UNIVERSAL_JAR
    || path.join(__dirname, '../gradle-cache/caches/forge_gradle/maven_downloader/net/minecraftforge/forge/1.20.1-47.4.10/forge-1.20.1-47.4.10-universal.jar'),
  create: process.env.MOZU_CREATE_JAR || path.join(MODS, 'create-1.20.1-6.0.8.jar'),
  ie: process.env.MOZU_IE_JAR || path.join(MODS, 'ImmersiveEngineering-1.20.1-10.2.0-183.jar'),
};
function pinnedJar(key) {
  assert.ok(fs.existsSync(files[key]), 'Missing ' + key + ' fixture');
  const jar = archive(files[key]);
  assert.equal(jar.sha256, pins[key], key + ' fixture drift');
  return jar;
}

// 目标建筑材料分组（展示顺序，不表示游戏内优先级）。
const GROUPS = {
  quartz: { label: '石英', priority: 1 },
  copper: { label: '铜及氧化变体', priority: 2 },
  lapis: { label: '青金石', priority: 3 },
  coal: { label: '煤', priority: 4 },
  amethyst: { label: '紫水晶', priority: 5 },
  glowstone: { label: '萤石', priority: 6 },
  sea_lantern: { label: '海晶灯', priority: 7 },
  bookshelf: { label: '书架', priority: 8 },
  hay: { label: '干草块', priority: 9 },
};

// 目录字段说明：
//   group      —— 分组键（对应 GROUPS）
//   role       —— 用途：structural 结构 / recoverable 可回收 / lighting 照明 / growth 生长 / decoration 装饰
//   light      —— 发光等级（原版常数，用于照明风险）
//   reverse    —— 原版单输入无序分解 {item,count}，不涵盖机器加工和工具还原
//   drop       —— 无精准采集时的掉落 {item,min,max,fortune}；null 表示无普通资源掉落，详见 verifiedDrop
//   silk       —— 精准采集是否保留方块本体（只有 drop 为资源时有意义）
//   工具、精准与普通掉落分支由锁定原件独立复核。
function buildCatalog() {
  const self = (group, role = 'decoration', light = 0) => ({ group, role, light, reverse: null, drop: null, silk: false });
  const reverse = (group, item, count, role = 'recoverable', light = 0) =>
    ({ group, role, light, reverse: { item, count }, drop: null, silk: false });
  const ore = (group, item, min, max, role = 'recoverable') =>
    ({ group, role, light: 0, reverse: null, drop: { item, min, max, fortune: true }, silk: true });
  const dropResource = (group, item, min, max, fortune, role = 'recoverable', light = 0) =>
    ({ group, role, light, reverse: null, drop: { item, min, max, fortune }, silk: true });

  const c = {};
  // 普通采掘仅矿石掉石英，普通石英块另查沉浸工程粉碎配方。
  c['minecraft:quartz_block'] = self('quartz', 'structural');
  c['minecraft:smooth_quartz'] = self('quartz', 'structural');
  c['minecraft:quartz_pillar'] = self('quartz', 'structural');
  c['minecraft:chiseled_quartz_block'] = self('quartz', 'structural');
  c['minecraft:quartz_bricks'] = self('quartz', 'structural');
  c['minecraft:quartz_slab'] = self('quartz', 'structural');
  c['minecraft:quartz_stairs'] = self('quartz', 'structural');
  c['minecraft:smooth_quartz_slab'] = self('quartz', 'structural');
  c['minecraft:smooth_quartz_stairs'] = self('quartz', 'structural');
  c['minecraft:nether_quartz_ore'] = ore('quartz', 'minecraft:quartz', 1, 1);
  // 铜系：完整铜块的除蜡、刮除氧化与直接分解分别记录。
  c['minecraft:copper_block'] = reverse('copper', 'minecraft:copper_ingot', 9);
  c['minecraft:waxed_copper_block'] = reverse('copper', 'minecraft:copper_ingot', 9);
  c['minecraft:raw_copper_block'] = reverse('copper', 'minecraft:raw_copper', 9, 'recoverable');
  for(const id of ['copper_ore','deepslate_copper_ore']) c['minecraft:'+id]=ore('copper','minecraft:raw_copper',2,5);
  c['minecraft:cut_copper'] = self('copper', 'structural');
  c['minecraft:exposed_copper'] = self('copper', 'structural');
  c['minecraft:exposed_cut_copper'] = self('copper', 'structural');
  c['minecraft:weathered_copper'] = self('copper', 'structural');
  c['minecraft:weathered_cut_copper'] = self('copper', 'structural');
  c['minecraft:oxidized_copper'] = self('copper', 'structural');
  c['minecraft:oxidized_cut_copper'] = self('copper', 'structural');
  c['minecraft:waxed_cut_copper'] = self('copper', 'structural');
  c['minecraft:waxed_exposed_cut_copper'] = self('copper', 'structural');
  c['minecraft:waxed_weathered_cut_copper'] = self('copper', 'structural');
  c['minecraft:waxed_oxidized_cut_copper'] = self('copper', 'structural');
  c['minecraft:waxed_exposed_copper'] = self('copper', 'structural');
  c['minecraft:waxed_weathered_copper'] = self('copper', 'structural');
  c['minecraft:waxed_oxidized_copper'] = self('copper', 'structural');
  // 铜系切制半砖/楼梯与上蜡切制半砖/楼梯：不可逆，破坏掉落自身。
  for (const id of ['cut_copper_slab', 'cut_copper_stairs', 'exposed_cut_copper_slab', 'exposed_cut_copper_stairs',
    'weathered_cut_copper_slab', 'weathered_cut_copper_stairs', 'oxidized_cut_copper_slab', 'oxidized_cut_copper_stairs',
    'waxed_cut_copper_slab', 'waxed_cut_copper_stairs', 'waxed_exposed_cut_copper_slab', 'waxed_exposed_cut_copper_stairs',
    'waxed_weathered_cut_copper_slab', 'waxed_weathered_cut_copper_stairs',
    'waxed_oxidized_cut_copper_slab', 'waxed_oxidized_cut_copper_stairs']) c['minecraft:' + id] = self('copper', 'structural');
  // 青金石：块可逆，矿石可时运。
  c['minecraft:lapis_block'] = reverse('lapis', 'minecraft:lapis_lazuli', 9);
  c['minecraft:lapis_ore'] = ore('lapis', 'minecraft:lapis_lazuli', 4, 9);
  c['minecraft:deepslate_lapis_ore'] = ore('lapis', 'minecraft:lapis_lazuli', 4, 9);
  // 煤：块可逆，矿石可时运。
  c['minecraft:coal_block'] = reverse('coal', 'minecraft:coal', 9);
  c['minecraft:coal_ore'] = ore('coal', 'minecraft:coal', 1, 1);
  c['minecraft:deepslate_coal_ore'] = ore('coal', 'minecraft:coal', 1, 1);
  // 紫水晶：块无原版分解配方（两种粉碎途径另计）；簇与芽为生长件，不当作拆解资源。
  c['minecraft:amethyst_block'] = self('amethyst', 'decoration');
  c['minecraft:amethyst_cluster'] = { group: 'amethyst', role: 'growth', light: 5, reverse: null,
    drop: { item: 'minecraft:amethyst_shard', min: 2, max: 4, fortune: true }, silk: true };
  c['minecraft:budding_amethyst'] = { group: 'amethyst', role: 'growth', light: 0, reverse: null, drop: null, silk: false };
  c['minecraft:small_amethyst_bud'] = { group: 'amethyst', role: 'growth', light: 1, reverse: null, drop: null, silk: true };
  c['minecraft:medium_amethyst_bud'] = { group: 'amethyst', role: 'growth', light: 2, reverse: null, drop: null, silk: true };
  c['minecraft:large_amethyst_bud'] = { group: 'amethyst', role: 'growth', light: 4, reverse: null, drop: null, silk: true };
  // 萤石 / 海晶灯：照明，无逆向配方，破坏掉落资源（精准保留方块）。
  c['minecraft:glowstone'] = dropResource('glowstone', 'minecraft:glowstone_dust', 2, 4, true, 'lighting', 15);
  c['minecraft:sea_lantern'] = dropResource('sea_lantern', 'minecraft:prismarine_crystals', 2, 3, true, 'lighting', 15);
  // 书架：无逆向配方，破坏掉落 3 本书（精准保留方块）。
  c['minecraft:bookshelf'] = { group: 'bookshelf', role: 'recoverable', light: 0, reverse: null,
    drop: { item: 'minecraft:book', min: 3, max: 3, fortune: false }, silk: true };
  // 干草块：可逆（9 小麦）。
  c['minecraft:hay_block'] = reverse('hay', 'minecraft:wheat', 9, 'recoverable');
  return c;
}
const CATALOG = buildCatalog();

// 邻接风险检测：红石/机关/容器/生长件/照明件。只记录方向，不推断实际导通或供电。
const ADJACENT_RE = /(?:redstone_|repeater|comparator|hopper|piston|observer|dispenser|dropper|lever|rail|pressure_plate|button|tripwire|note_block|target|daylight_detector|lectern|budding_amethyst|spawner|furnace|blast_furnace|smoker)/;

// 从 client.jar 提取“单方块 → 单物品”的逆向（分解）配方。
// 只认 crafting_shapeless 且 ingredients 恰好一种方块实体的配方（1 方块 → N 物品）。
// 形如 2×2/3×3 的切制/砖/半砖正向配方消耗多块输入，不是分解，不纳入。
function vanillaReverseRecipes(client) {
  const map = new Map();
  const itemOf = (v) => (typeof v === 'string' ? v : v && (v.item || v.id) || null);
  for (const name of client.names) {
    if (!/^data\/minecraft\/recipes\/.*\.json$/.test(name)) continue;
    const j = JSON.parse(client.read(name));
    if (j.type !== 'minecraft:crafting_shapeless') continue;
    if (!Array.isArray(j.ingredients) || j.ingredients.length !== 1) continue;
    if (typeof j.result !== 'object' || !j.result || !j.result.count) continue;
    const input = itemOf(j.ingredients[0]);
    const result = j.result.item || j.result.id;
    if (!input || !result || !input.startsWith('minecraft:')) continue;
    if(Object.hasOwn(CATALOG,input))assert(!map.has(input),'Ambiguous decomposition '+input);
    map.set(input, {item:result,count:j.result.count});
  }
  return map;
}

// Keep alternative branches separate. Pool conditions apply to every child (notably amethyst buds).
function vanillaDrop(client, block) {
  const t = 'data/minecraft/loot_tables/blocks/' + block.split(':')[1] + '.json';
  assert(client.names.includes(t), 'Missing block table '+block);
  const j = JSON.parse(client.read(t));
  assert.equal(j.type,'minecraft:block');
  assert(!j.functions && (j.pools?.length ?? 0) <= 1);
  const entries = [];
  function walk(e, inherited) {
    const conditions = inherited.concat(e.conditions || []);
    if (e.type === 'minecraft:alternatives') {
      assert(!e.functions);
      for (const ch of e.children) walk(ch,conditions);
      return;
    }
    assert.equal(e.type,'minecraft:item');
    let silk=false, toolTag=null, doubleSlab=false, min=1, max=1, formula=null, cap=null;
    for(const c of conditions) {
      if(c.condition==='minecraft:survives_explosion')continue;
      assert.equal(c.condition,'minecraft:match_tool');
      if(c.predicate.tag)toolTag=c.predicate.tag;
      else {
        assert.deepEqual(c.predicate.enchantments,[{enchantment:'minecraft:silk_touch',levels:{min:1}}]);
        silk=true;
      }
    }
    for (const f of e.functions || []) {
      if(f.function==='minecraft:explosion_decay')continue;
      if(f.function==='minecraft:set_count') {
        assert.equal(f.add,false);
        if(f.conditions) {
          assert.deepEqual(f.conditions,[{condition:'minecraft:block_state_property',block,properties:{type:'double'}}]);
          assert.equal(f.count,2);
          doubleSlab=true;
        } else if(typeof f.count==='number') min=max=f.count;
        else {
          assert.equal(f.count.type,'minecraft:uniform');
          min=f.count.min; max=f.count.max;
        }
      } else if(f.function==='minecraft:apply_bonus') {
        assert.equal(f.enchantment,'minecraft:fortune');
        formula=f.formula;
        if(formula==='minecraft:uniform_bonus_count')assert.equal(f.parameters.bonusMultiplier,1);
        else assert.equal(formula,'minecraft:ore_drops');
      } else {
        assert.equal(f.function,'minecraft:limit_count');
        cap=f.limit.max;
      }
    }
    const bonusMax=formula==='minecraft:ore_drops'?4*max:formula?max+3:max;
    entries.push({item:e.name,silk,toolTag,doubleSlab,min,max,fortune:!!formula,formula,cap,
      fortune3Max:Math.min(cap??Infinity,bonusMax)});
  }
  for (const p of j.pools || []) {
    assert(p.rolls===1 && p.bonus_rolls===0 && p.entries.length===1 && !p.functions);
    walk(p.entries[0],p.conditions||[]);
  }
  return {self:entries.some(e=>e.item===block && !e.silk),noDrops:!entries.length,
    silk:entries.some(e=>e.silk && e.item===block),entries};
}

function validateDrop(id,meta,facts) {
  assert.equal(facts.silk,meta.silk,id);
  const normal=facts.entries.filter(e=>!e.silk);
  if(meta.drop) {
    assert(normal.length && normal.every(e=>e.item===meta.drop.item),id);
    assert.equal(Math.min(...normal.map(e=>e.min)),meta.drop.min,id);
    assert.equal(Math.max(...normal.map(e=>e.max)),meta.drop.max,id);
    assert.equal(normal.some(e=>e.fortune),meta.drop.fortune,id);
  } else if(meta.role==='growth') {
    assert.equal(normal.length,0,id);
    assert.equal(facts.noDrops,id==='minecraft:budding_amethyst');
  } else {
    assert(facts.self && normal.length===1,id);
    assert.equal(normal[0].doubleSlab,id.endsWith('_slab'),id);
  }
}

// Forge's axe actions reverse two directed maps. Do not infer recovery from the word "copper".
function inspectBlocks(client) {
  const {inspect}=require('../pumpkin-review/audit-pumpkin-review.cjs');
  const tool=require('../loot-fixture-review/audit.cjs').toolTags(client);
  const hoe=JSON.parse(client.read('data/minecraft/tags/blocks/mineable/hoe.json'));
  for(const id of hoe.values)tool.mineable.set(id,'hoe');
  const file=process.env.MOZU_FORGE_SRG_JAR || path.resolve(__dirname,
    '../gradle-cache/caches/forge_gradle/minecraft_user_repo/net/minecraftforge/forge/1.20.1-47.4.10/forge-1.20.1-47.4.10-srg.jar');
  const forge=archive(file);
  const classes={
    'net.minecraft.world.item.HoneycombItem':'a77bc1e651b02b058b1d2633e8ba732db78ab34742826d82f955bb9b66b5cfcb',
    'net.minecraft.world.level.block.WeatheringCopper':'96f074d65c4b517ca9f50fbb53220164f35f8d419a8de457b6140a744a588688',
    'net.minecraftforge.common.extensions.IForgeBlock':'528c9017355f685f89b9e7a5696c5686a02329b53e2d3b22eee4462c6c5fb719',
    'net.minecraft.world.item.AxeItem':'7fd663ea76f6a8e1c9a59a8092cd4288d97ac46f62522c639a17e163d7f95f04',
    'net.minecraft.world.level.block.Blocks':'fd0e322eced67ae5440174b82b67662da9d567232cb7fe2bc541f1967ef20b65',
    'net.minecraft.world.level.block.state.BlockBehaviour$Properties':'f91afc64f93669c6c3da0c885a640ba7af745d26bc7aae59a41c55094308368b',
  };
  for(const [name,hash] of Object.entries(classes)) {
    const data=forge.read(name.replaceAll('.','/')+'.class');
    assert.equal(require('node:crypto').createHash('sha256').update(data).digest('hex'),hash,name);
  }
  const [wax,weather,block,axe,blocks,props]=Object.keys(classes);
  const api=inspect(file,Object.keys(classes));
  api.in(props,'m_60999_','Field f_60889_:Z',1);
  api.in(props,'m_60926_','Field f_60889_:Z',2);
  const fields=new Map(),tools={};
  let id, requiresTool=false, previous;
  for(const line of api.code(blocks,'<clinit>')) {
    const key=/\/\/ String ([a-z0-9_]+)$/.exec(line);
    if(key){id='minecraft:'+key[1]; requiresTool=false; previous=null;}
    // Copper ore copies iron ore properties. Its deepslate variant then copies copper ore.
    if(!Object.hasOwn(CATALOG,id) && id!=='minecraft:iron_ore')continue;
    const input=/getstatic.*\/\/ Field (f_\d+_):/.exec(line);
    if(input)previous=fields.get(input[1]);
    if(line.includes('Properties.m_60999_:'))requiresTool=true;
    if(line.includes('Properties.m_60926_:')) {
      assert(tools[previous], 'Unknown property copy for '+id);
      requiresTool=tools[previous].requiresTool;
    }
    const out=/putstatic.*\/\/ Field (f_\d+_):/.exec(line);
    if(out) {
      fields.set(out[1],id);
      tools[id]={effective:tool.mineable.get(id)??null,requiresTool,needs:tool.needs.get(id)??null};
      id=null;
    }
  }
  delete tools['minecraft:iron_ore'];
  assert.equal(Object.keys(tools).length,Object.keys(CATALOG).length);
  for (const action of ['AXE_SCRAPE','AXE_WAX_OFF']) {
    api.in(block,'getToolModifiedState','ToolActions.'+action+':',1);
    assert(api.has(axe,'ToolActions.'+action+':')>0);
  }
  api.in(block,'getToolModifiedState','WeatheringCopper.m_154899_:',1);
  api.in(block,'getToolModifiedState','HoneycombItem.f_150864_:',1);
  const previousOf=new Map();
  for (const [cls,init,inverse,action,count] of [[wax,'m_150881_','m_150880_','wax_off',16],
    [weather,'m_154909_','m_154908_','scrape',12]]) {
    api.in(cls,inverse,'BiMap.inverse:',1);
    api.in(cls,init,'BiMap$Builder.put:',count);
    const ids=api.code(cls,init).flatMap(l=>{
      const hit=/Blocks\.(f_\d+_):/.exec(l);
      return hit?[fields.get(hit[1])]:[];
    });
    assert(ids.length===count*2 && ids.every(Boolean));
    for(let i=0;i<ids.length;i+=2) {
      assert(!previousOf.has(ids[i+1]));
      previousOf.set(ids[i+1],{action,to:ids[i]});
    }
  }
  const routes={};
  for(const start of previousOf.keys()) {
    const steps=[];
    let dest=start;
    while(previousOf.has(dest)) {
      assert(steps.length<4,'Copper cycle');
      const step=previousOf.get(dest);
      steps.push(step.action);
      dest=step.to;
    }
    if(dest==='minecraft:copper_block' && !CATALOG[start].reverse)routes[start]={steps,dest};
  }
  return {tools,routes,classes};
}

// Only record directed, single-feed machine recipes. Resolve tag inputs AND outputs.
// Preserve secondary yields and conditions separately. Recipe presence is not runtime activation.
function verifyProcessing(client,forge,create,ie) {
  const {makeTags,expand,recipeIO}=require('../loot-material-substitution-review/audit.cjs');
  const tags=makeTags(Object.entries({client,forge,create,ie}));
  const expandTag=id=>{
    const ids=new Set();
    expand('#'+id,tags,ids);
    return [...ids].sort();
  };
  const feeds=new Set([...Object.keys(CATALOG),'minecraft:coal','minecraft:raw_copper',
    'create:crushed_raw_copper','immersiveengineering:dust_copper','immersiveengineering:coke']);
  const products=new Set(['minecraft:coal','minecraft:copper_ingot','minecraft:lapis_lazuli',
    'minecraft:quartz','minecraft:amethyst_shard','minecraft:glowstone_dust','minecraft:wheat',
    'minecraft:prismarine_crystals','minecraft:book','immersiveengineering:coal_coke',
    'immersiveengineering:coke','immersiveengineering:dust_copper','create:crushed_raw_copper']);
  const routes={};
  for(const jar of [create,ie])for(const name of jar.names) {
    const match=/^data\/([^/]+)\/recipes\/(.+)\.json$/.exec(name);
    if(!match)continue;
    const j=JSON.parse(jar.read(name));
    const {inputs,outputs}=recipeIO(j,tags);
    const matches=[...inputs].filter(i=>feeds.has(i)).sort();
    if(!matches.length || ![...outputs].some(o=>products.has(o)))continue;
    if((j.ingredients && j.ingredients.length!==1) || j.key || j.additives?.length)continue;
    const input=j.input??j.ingredient??j.ingredients?.[0];
    assert(input && !Array.isArray(input) && (input.count??1)===1,name);
    assert.deepEqual([...recipeIO({input},tags).inputs].sort(),[...inputs].sort(),name);
    const output=v=>{
      const x=v.base_ingredient??v;
      const ids=x.tag?expandTag(x.tag):[x.item??x];
      assert(ids.length && ids.every(i=>typeof i==='string'),name);
      return {items:ids,count:v.count??1,chance:v.chance??1};
    };
    const id=match[1]+':'+match[2];
    assert(!routes[id] && !j.fluidInput && !j.catalyst,id);
    routes[id]={type:j.type,inputs:matches,results:(j.results??[j.result]).map(output),
      ...(j.conditions?{conditions:j.conditions}:{}),
      secondary:(j.secondaries||[]).map(s=>({...output(s.output),chance:s.chance??1,
        ...(s.conditions?{conditions:s.conditions}:{}),...(s.stripping!=null?{stripping:s.stripping}:{})})),
      ...(j.energy?{energy:j.energy}:{}),...(j.creosote?{creosote:j.creosote}:{})};
  }
  return {routes,clusterTools:expandTag('minecraft:cluster_max_harvestables')};
}

// 扫描候选与非候选目录里的目标方块，记录位置与邻接风险。
function scanTargetBlocks(wda, candidateFolders, templates = new Map(), decode = readNbt) {
  const rows = [];
  const names = wda.names.filter((n) => /^data\/dungeons_arise\/structures\/[^/]+\/.+\.nbt$/.test(n));
  assert.equal(names.length,wda.names.filter(n=>n.startsWith('data/dungeons_arise/structures/') && n.endsWith('.nbt')).length);
  for (const name of names) {
    const folder = name.split('/')[3];
    const candidate = candidateFolders.has(folder);
    const template = name.split('/').slice(4).join('/');
    const raw = decode(wda.read(name));
    assert(Array.isArray(raw.palette) && !raw.palettes,name);
    const local = new Map(), jigsawPools=[];
    for(const b of raw.blocks) {
      const state=raw.palette[b.state], key=b.pos.join(',');
      assert(state && !local.has(key),'Missing state or duplicate source '+name+' '+key);
      local.set(key,state);
      if(state.Name==='minecraft:jigsaw')jigsawPools.push(b.nbt.pool);
      if(/^minecraft:.*(?:quartz|copper|lapis|coal|amethyst|glowstone|sea_lantern|bookshelf|hay_block)/.test(state.Name))
        assert(Object.hasOwn(CATALOG,state.Name),'Unclassified '+state.Name);
    }
    const ref=tplId(folder,template);
    assert(!templates.has(ref),ref);
    templates.set(ref,{jigsawPools});
    const localName = (p) => local.get(p.join(','))?.Name;
    for (const b of raw.blocks || []) {
      const state = raw.palette[b.state];
      if (!state || !Object.hasOwn(CATALOG, state.Name)) continue;
      const adjacent = [];
      for (let axis = 0; axis < 3; axis++) for (const off of [-1, 1]) {
        const pos = b.pos.slice(); pos[axis] += off;
        const id = localName(pos);
        if (id && ADJACENT_RE.test(id)) adjacent.push({ pos, id });
      }
      rows.push({ folder, template, block: state.Name, pos: b.pos, candidate, adjacent, doubleSlab:state.Properties?.type==='double' });
    }
  }
  return rows;
}

// 模板 ID（去 .nbt 后缀），与静态来源审查的 reachable 图一致。
const tplId = (folder, template) => 'dungeons_arise:' + folder + '/' + template.replace(/\.nbt$/, '');
// linkedTemplates already resolves aliases and substitutions to their physical source.
let _cached = null;
function compute() {
  if (_cached) return _cached;
  const wda = pinnedJar('wda');
  const client = pinnedJar('client');
  pinnedJar('vanilla');
  const {tools,routes,classes}=inspectBlocks(client);

  const candidates = base.loadCandidates();
  assert.equal(candidates.length, 29, 'unexpected WDA candidate count');
  const candidateFolders = new Set(candidates.map((c) => c.folder));

  const processing=verifyProcessing(client,pinnedJar('forge'),pinnedJar('create'),pinnedJar('ie'));
  const templates = new Map();
  const rows = scanTargetBlocks(wda,candidateFolders,templates);
  const graph = base.linkedTemplates(wda, candidates, templates);
  for(const r of rows)r.linked=graph.byFile.get(tplId(r.folder,r.template))??[];

  // 掉落与逆向配方核实。
  const reverseRecipes = vanillaReverseRecipes(client);
  const dropFacts = {};
  for (const id of Object.keys(CATALOG)) dropFacts[id] = vanillaDrop(client, id);

  // 与目录声明交叉核对：可逆块必须有对应逆向配方且数量一致；反例必须没有逆向配方。
  for (const [id, meta] of Object.entries(CATALOG)) {
    const verified = reverseRecipes.get(id) || null;
    assert.deepEqual(verified,meta.reverse,'Unexpected reverse recipe '+id);
    validateDrop(id,meta,dropFacts[id]);
  }

  const byFolder=rows.filter(r=>r.candidate);
  const cand=rows.filter(r=>r.linked.length);
  const other=rows.filter(r=>!r.linked.length);
  const byTemplate=new Map();
  for(const r of cand) {
    const id=tplId(r.folder,r.template);
    if(!byTemplate.has(id))byTemplate.set(id,{template:id,linked:r.linked,blocks:{},doubleSlabs:{}});
    const {blocks,doubleSlabs}=byTemplate.get(id);
    blocks[r.block]=(blocks[r.block]||0)+1;
    if(r.doubleSlab)doubleSlabs[r.block]=(doubleSlabs[r.block]||0)+1;
  }
  const agg = (list) => {
    const byBlock = new Map(), byBuilding = new Map(), byGroup = new Map();
    for (const r of list) {
      byBlock.set(r.block, (byBlock.get(r.block) || 0) + 1);
      byBuilding.set(r.folder, (byBuilding.get(r.folder) || 0) + 1);
      byGroup.set(CATALOG[r.block].group, (byGroup.get(CATALOG[r.block].group) || 0) + 1);
    }
    return { byBlock, byBuilding, byGroup };
  };
  const cagg = agg(cand), oagg = agg(other);

  // 每片密度：单模板内同种方块最多的位置数（区分原件总量与实际拼片集中度）。
  const density = new Map(); // block -> {templates, top:[{folder,template,count}]}
  for (const r of cand) {
    if (!density.has(r.block)) density.set(r.block, { templates: new Set(), top: new Map() });
    const d = density.get(r.block);
    d.templates.add(r.folder + '/' + r.template);
    d.top.set(r.folder + '/' + r.template, (d.top.get(r.folder + '/' + r.template) || 0) + 1);
  }
  const densityOut = {};
  for (const [block, d] of [...density.entries()].sort((a, b) => a[0] < b[0] ? -1 : 1)) {
    densityOut[block] = {
      templates: d.templates.size,
      top: [...d.top.entries()].sort((a, b) => b[1] - a[1]).slice(0, 5)
        .map(([k, count]) => ({ template: k, count })),
    };
  }

  // 可回收总量（候选口径，按块 × 择一产量），仅用于规模提示，不作单栋期望收益。
  const recoverableTotals = [];
  for (const [block, meta] of Object.entries(CATALOG)) {
    const positions = cagg.byBlock.get(block) || 0;
    if (!positions) continue;
    if (meta.reverse) recoverableTotals.push({ block, group: meta.group, positions, method: 'reverse_craft', item: meta.reverse.item, perBlock: meta.reverse.count, total: positions * meta.reverse.count });
    else if(routes[block]) {
      const recovery=reverseRecipes.get(routes[block].dest);
      recoverableTotals.push({block,group:meta.group,positions,method:'axe_then_craft',...routes[block],
        item:recovery.item,perBlock:recovery.count,total:positions*recovery.count});
    } else if(meta.drop)recoverableTotals.push({block,group:meta.group,positions,method:'drop',
      item:meta.drop.item,perBlockMin:meta.drop.min,perBlockMax:meta.drop.max,fortune:meta.drop.fortune,
      fortune3Max:Math.max(...dropFacts[block].entries.filter(e=>!e.silk).map(e=>e.fortune3Max))});
  }
  recoverableTotals.sort((a, b) => cagg.byBlock.get(b.block) - cagg.byBlock.get(a.block));

  // 邻接风险清单（可拆/照明/生长件才逐位记录；结构/装饰件只给按块汇总）。
  const actionableRole = (b) => ['recoverable', 'lighting', 'growth'].includes(CATALOG[b].role);
  const adjacency = cand.filter((r) => r.adjacent.length && actionableRole(r.block)).map((r) => ({
    folder: r.folder, template: r.template, block: r.block, pos: r.pos, adjacent: r.adjacent,
  }));
  const structuralAdjacency = {};
  for (const r of cand) {
    if (!r.adjacent.length || actionableRole(r.block)) continue;
    structuralAdjacency[r.block] = (structuralAdjacency[r.block] || 0) + 1;
  }

  const result = {
    schema: 2,
    forgeClasses:classes,
    date: '2026-12-20',
    base: 'c91cfba',
    sha256: pins,
    groups: GROUPS,
    candidates: candidates.map((c) => ({ id: c.id, folder: c.folder, tiers: c.tiers, weight: c.weight })),
    graph: graph.stats,
    totals: {
      candidateTemplates: graph.byFile.size,
      buildingReferences:graph.stats.reduce((s,g)=>s+g.templates,0),
      targetTemplates:byTemplate.size,
      outsideLinkedRows:cand.filter(r=>!r.candidate).length,
      scannedRows: rows.length,
      candidateRows: byFolder.length,
      linkedRows:cand.length,
      candidateLinkedRows: byFolder.filter((r) => r.linked.length).length,
      candidateUnlinkedRows: byFolder.filter((r) => !r.linked.length).length,
      otherRows: other.length,
    },
    pieces:[...byTemplate.values()].sort((a,b)=>a.template<b.template?-1:1),
    positionsByBlock: Object.fromEntries([...cagg.byBlock].sort((a, b) => b[1] - a[1])),
    positionsByBuilding: Object.fromEntries([...cagg.byBuilding].sort((a, b) => b[1] - a[1])),
    positionsByGroup: Object.fromEntries([...cagg.byGroup].sort((a, b) => GROUPS[a[0]].priority - GROUPS[b[0]].priority)),
    otherPositionsByBlock: Object.fromEntries([...oagg.byBlock].sort((a, b) => b[1] - a[1])),
    catalog: Object.fromEntries(Object.entries(CATALOG).map(([id, meta]) => [id, {
      ...meta,
      positions: cagg.byBlock.get(id) || 0,
      otherPositions: oagg.byBlock.get(id) || 0,
      verifiedReverse: reverseRecipes.get(id) || null,
      tools:tools[id],
      verifiedDrop: dropFacts[id],
    }])),
    density: densityOut,
    recoverableTotals,
    adjacency,
    structuralAdjacency,
    processing,
    notes: {
      // 明确排除项（Codex 处理 / 已有 11 类结构材料）。
      excluded: [
        '11 类结构材料（netherite/ancient_debris/diamond/emerald/gold/iron/raw 系列 + gilded_blackstone）',
        '红石块、展示物、机关本体、容器库存',
      ],
      chooseOne: '同一方块多种取得方式择一计算（如精准采集保留方块 vs 普通挖掘掉落资源），不重复累加。',
      costNotGain: '合成成本（制作该方块的花费）不能直接当作拆解收益；拆解收益只按实际可回收资源计算。',
      scope: '只确认模板与正权重引用路径，未推算实际装配次数、朝向、覆盖、可达性或掉落。',
    },
  };
  _cached = result;
  return result;
}

function main({ write = false } = {}) {
  const result = compute();
  if (write) fs.writeFileSync(OUT, JSON.stringify(result, null, 2) + '\n');
  return result;
}

module.exports = {
  files, pins, pinnedJar, GROUPS, CATALOG, ADJACENT_RE,
  vanillaReverseRecipes, vanillaDrop, validateDrop, verifyProcessing, scanTargetBlocks, tplId,
  compute, main,
};
if (require.main === module) {
  const args = process.argv.slice(2);
  assert(!args.length || (args.length === 1 && args[0] === '--write'), 'Usage: node audit.cjs [--write]');
  const result = main({ write: !!args.length });
  if (!args.length) {
    assert.deepEqual(result, JSON.parse(fs.readFileSync(OUT, 'utf8')), 'Building block audit drift');
    console.log('Verified B4 WDA recoverable building materials');
  } else {
    console.log('Wrote results.json');
  }
  console.log('rows', result.totals.scannedRows, 'candidate', result.totals.candidateRows,
    'other', result.totals.otherRows,
    'blocks', Object.keys(result.catalog).length,
    'recoverableTotals', result.recoverableTotals.length,
    'adjacency', result.adjacency.length);
}
