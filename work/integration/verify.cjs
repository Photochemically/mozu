// Static inspection only. Does not load Minecraft, Rhino, Forge or a world.
const fs = require('node:fs'), path = require('node:path'), crypto = require('node:crypto');
const assert = require('node:assert/strict'), vm = require('node:vm');
const {assemble} = require('./build.cjs');
const config = require('./config.json'), references = require('./references.json');
const {parsed, raw} = require('../audit.cjs');
const built = assemble(config);
const output = path.resolve(__dirname,`../../outputs/联动试用版-v${config.version}`);
const root = path.join(output,'安装内容');
const manifest = JSON.parse(fs.readFileSync(path.join(output,'文件清单.json')));
const checks = [];
function test(name, fn) { fn(); checks.push(name); }
const hash = bytes => crypto.createHash('sha256').update(bytes).digest('hex');
const walk = dir => fs.readdirSync(dir,{withFileTypes:true}).filter(e=>dir!==__dirname||e.name!=='exchange').flatMap(e=>e.isDirectory()?walk(path.join(dir,e.name)):[path.join(dir,e.name)]);
test('源码与发布文件一致；JSON、JavaScript 语法、路径和文件指纹通过', () => {
  assert.equal(manifest.files.length,built.files.size);
  assert.equal(walk(root).length,built.files.size);
  for (const entry of manifest.files) {
    const target = path.resolve(root,entry.path);
    assert(target.startsWith(root+path.sep));
    const bytes = fs.readFileSync(target);
    assert.deepEqual(bytes,Buffer.from(built.files.get(entry.path).content));
    assert.equal(hash(bytes),entry.sha256);
    if (target.endsWith('.json')) JSON.parse(bytes.toString('utf8'));
    if (target.endsWith('.js')) new vm.Script(bytes.toString('utf8'),{filename:target});
    if (target.endsWith('.png')) {
      assert.equal(bytes.readUInt32BE(16),16); assert.equal(bytes.readUInt32BE(20),16);
      assert(bytes.subarray(0,8).equals(Buffer.from([137,80,78,71,13,10,26,10])));
    }
    assert(entry.modules.every(id=>built.modules.some(m=>m.id===id)));
  }
  for (const file of walk(__dirname).filter(f=>f.endsWith('.json')||f.endsWith('.cjs'))) {
    const s=fs.readFileSync(file,'utf8'); if(file.endsWith('.json'))JSON.parse(s);else new vm.Script(s,{filename:file});
  }
});
test('模块迁移保留第一阶段所有配方、材料和城市规则；覆盖范围仍限定在联动文件', () => {
  const previous = JSON.parse(fs.readFileSync(path.resolve(__dirname,'../../outputs/联动试用版-v0.1.0/文件清单.json')));
  for (const entry of previous.files) {
    assert(built.files.has(entry.path));
    if (entry.path.includes('/data/')) assert.equal(hash(built.files.get(entry.path).content),entry.sha256,entry.path);
  }
  for (const rel of built.files.keys()) {
    if (rel.includes('/data/') && !rel.startsWith('kubejs/data/expedition/')) {
      const owner=built.files.get(rel).modules;
      if(/^kubejs\/data\/apotheosis\/recipes\/salvaging\/(common|uncommon|rare|epic|mythic)_material\.json$/.test(rel))
        assert.deepEqual(owner,['affix_salvage']);
      else if(/^kubejs\/data\/silentgear\/tags\/items\/grader_catalysts\/tier[234]\.json$/.test(rel))
        assert.deepEqual(owner,['affix_grading']);
      else if(/^kubejs\/data\/immersiveengineering\/recipes\/sawmill\/treated_wood_(horizontal|vertical|packaged)_slab\.json$/.test(rel))
        assert.deepEqual(owner,['industrial_returns']);
      else if(/^kubejs\/data\/enigmaticlegacy\/recipes\/(super_magnet_ring|ender_ring|mining_charm|extradimensional_eye)\.json$/.test(rel))
        assert.deepEqual(owner,['advanced_crafting']);
      else if(require('./relic-forging.cjs').paths.includes(rel))assert.deepEqual(owner,['relic_forging']);
      else assert.equal(rel,'kubejs/data/lostcities/lostcities/conditions/chestloot.json');
    }
    assert(!rel.includes('runtime_probe'));
  }
});
const sourceData = Object.values(raw).flatMap(mod=>Object.entries(mod).filter(([p])=>p.endsWith('.json')).flatMap(([p,s])=>{try{return [[p,JSON.parse(s)]]}catch{return []}}));
const indexes = fs.readdirSync(path.join(__dirname,'../mod-audit')).filter(f=>f.endsWith('.index.txt')).flatMap(f=>fs.readFileSync(path.join(__dirname,'../mod-audit',f),'utf8').split(/\r?\n/));
const knownItems = new Set(indexes.flatMap(p=>{const m=p.match(/^assets\/([^/]+)\/models\/item\/(.+)\.json$/);return m?[m[1]+':'+m[2]]:[]}));
// A few items have custom model loaders; language keys are additional local resource evidence.
for(const[p,v]of sourceData.filter(([p])=>/\/lang\/en_us\.json$/.test(p))) for(const key of Object.keys(v)) {
  const m=key.match(/^(?:item|block)\.([^.]+)\.(.+)$/);if(m)knownItems.add(m[1]+':'+m[2]);
}
for(const id of ['paper','feather','white_banner','map','chest','brush','book','ender_chest','barrel','bread','sweet_berries','apple','coal','charcoal','torch','compass','sea_lantern','pointed_dripstone','glow_lichen','prismarine_shard','brick','cracked_stone_bricks','cracked_deepslate_tiles','golden_carrot','pufferfish','phantom_membrane','iron_helmet','smithing_table','crafting_table','armor_stand','anvil','spyglass','copper_ingot','magma_cream','iron_ingot','gunpowder','string','paper','flint','book','written_book','stick','dried_kelp','iron_nugget','gold_nugget','dragon_breath','amethyst_shard','obsidian','shulker_shell','netherite_scrap','end_rod','blaze_powder','blaze_rod','ender_pearl','ghast_tear','netherite_ingot','crying_obsidian','emerald','bone','rotten_flesh'])knownItems.add('minecraft:'+id);
test('工坊照明承接原灯芯、灯泡与启用条件，封装成对扣玻璃，铁板按一锭一板核对',()=>{
  const sources=new Map(sourceData);
  const {items,outputs}=require('./lighting.cjs').audit(built,(mod,recipe)=>
    sources.get('data/'+mod+'/recipes/'+recipe+'.json'));
  assert.equal(outputs.length,(config.modules.industrial_lighting?3:0)+(config.modules.hanging_lights?6:0));
  for(const id of items)knownItems.add(id);
});
test('基地建造与生活生产逐项复核原件、材料、产量、配方归属与启用条件',()=>{
  const sources=new Map(sourceData);
  const {items}=require('./base-audit.cjs').audit(built,(mod,recipe)=>
    sources.get('data/'+mod+'/recipes/'+recipe+'.json'));
  for(const item of items)knownItems.add(item);
});
test('基地种植、备餐、日用品与职业房联动核对原件、产量和交易边界',()=>{
  const sources=new Map(sourceData);
  const {items}=require('./farm-audit.cjs').audit(built,(mod,name)=>sources.get('data/'+mod+'/recipes/'+name+'.json'));
  for(const item of items)if(item.startsWith('minecraft:'))knownItems.add(item);
});
test('牧场、纺织、皮料、蜂场和家具逐格核对原件、加工数量及流体收支',()=>{
  const sources=new Map(sourceData);
  const {items}=require('./stead-audit.cjs').audit(built,(mod,name)=>sources.get('data/'+mod+'/recipes/'+name+'.json'));
  for(const item of items)if(item.startsWith('minecraft:'))knownItems.add(item);
});
test('备药问价与流浪商人换货可以独立启用，蜂产品只作第二格实物',()=>{
  for(const key of ['carrot','gold_ingot','redstone','glowstone','honeycomb','pufferfish'])knownItems.add('minecraft:'+key);
  function check(key,id,on,expected){
    const file=built.files.get('kubejs/data/expedition/expedition_exchange/'+key+'.json');
    assert.equal(!!file,!!on);
    if(file){
      assert.deepEqual(JSON.parse(file.content),expected);
      assert.deepEqual(file.modules,[id]);
    }
  }
  const cfg=config.modules;
  check('market','field_market',cfg.field_market && cfg.field_brewing && cfg.field_care,{"schema":1,"market":[{"minutes":10,"bottles":5}]});
  check('wandering','wandering_barter',cfg.wandering_barter,{"schema":1,"wandering":[{"emeralds":2,"input":"minecraft:honeycomb","units":2,"output":"minecraft:pufferfish","count":1,"uses":2},{"emeralds":1,"input":"minecraft:honey_bottle","units":1,"output":"minecraft:fermented_spider_eye","count":2,"uses":2}]});
});
test('果树栽培、八种原木剥皮和林肥可独立使用，问价随前置开关停用',()=>{
  const active=!!(config.modules.field_orchard && config.modules.orchard_processing && config.modules.field_market && config.modules.field_care && config.modules.field_brewing);
  const rule=built.files.get('kubejs/data/expedition/expedition_exchange/orchard.json');
  assert.equal(!!rule,active);
  if(active)assert.deepEqual(JSON.parse(rule.content),{schema:1,orchard:[{oak:1,dark:4,apples:4}]});
  const trees='oak dark_oak spruce birch jungle acacia cherry mangrove'.split(' ');
  for(const key of ['apple','rotten_flesh','oak_planks','rooted_dirt','bone_meal','oak_sapling','dark_oak_sapling',
    ...trees.flatMap(t=>[t+'_log','stripped_'+t+'_log'])])knownItems.add('minecraft:'+key);
  for(const key of ['mulch','oak','dark_oak',...trees.map(t=>'strip_'+t)])
    assert.equal(!!built.recipes['grove_'+key],!!config.modules.orchard_processing);
});
test('沿海行粮沿用潜潮莓果并限用散装原料，海带和鱼肥可独立关闭',()=>{
  const cfg=config.modules;
  const active=!!(cfg.field_coast && cfg.field_rations && cfg.field_departure && cfg.field_market && cfg.field_care && cfg.field_brewing);
  const rule=built.files.get('kubejs/data/expedition/expedition_exchange/coast.json');
  assert.equal(!!rule,active);
  if(active)assert.deepEqual(JSON.parse(rule.content),{"schema":1,"coast":[{"cod":3,"bucket":2,"kelp":2}]});
  for(const name of ['cod','salmon','cod_bucket','salmon_bucket','tropical_fish_bucket','pufferfish_bucket','tropical_fish',
    'kelp','dried_kelp','bone_meal','cooked_cod','cooked_salmon','sweet_berries'])knownItems.add('minecraft:'+name);
  for(const fish of ['cod','salmon']){
    const r=built.recipes['coast_wrap_'+fish];
    assert.equal(!!r,active);
    if(!r)continue;
    assert.equal(r.type,'create:mixing');
    assert.equal(r.heatRequirement,'heated');
    assert.deepEqual(r.ingredients,['minecraft:cooked_'+fish,'minecraft:dried_kelp','minecraft:dried_kelp',
      'minecraft:sweet_berries','minecraft:pufferfish','immersiveengineering:hemp_fiber'].map(item=>({type:'forge:nbt',item})));
    assert.deepEqual(r.results,[{item:'kubejs:expedition_ration_dive',count:1}]);
  }
  for(const name of ['coast_kelp','coast_fertilizer'])assert.equal(!!built.recipes[name],!!cfg.coast_processing);
});
test('远征备品规则与蜂蜜调配独立开关，工作盆只取流体和普通原料',()=>{
  for(const id of ['bucket','milk_bucket','bee_nest','honey_block'])knownItems.add('minecraft:'+id);
  const file=built.files.get('kubejs/data/expedition/expedition_exchange/care.json');
  assert.equal(!!file,!!config.modules.field_care);
  if(file){
    assert.deepEqual(JSON.parse(file.content),{schema:1,care:[{honey:1,milk:1}]});
    assert.deepEqual(file.modules,['field_care']);
  }
  const recipes=Object.entries(built.recipes).filter(([key])=>key.startsWith('care_'));
  assert.equal(recipes.length,config.modules.honey_processing?2:0);
  for(const [key,r] of recipes){
    assert.deepEqual(built.files.get('kubejs/data/expedition/recipes/'+key+'.json').modules,['honey_processing']);
    assert.deepEqual(r.conditions,[{type:'forge:mod_loaded',modid:'create'}]);
    assert.equal(r.type,'create:mixing');
    assert.equal(r.heatRequirement,'heated');
    assert.deepEqual(r.ingredients.filter(i=>i.amount),key==='care_eyes'?[{fluidTag:'forge:honey',amount:250}]:
      [{fluidTag:'forge:milk',amount:1000},{fluidTag:'forge:honey',amount:250}]);
    assert(r.ingredients.filter(i=>!i.amount).every(i=>i.type==='forge:nbt' && i.item && !i.nbt));
    assert.deepEqual(r.results,key==='care_eyes'?[{item:'minecraft:fermented_spider_eye',count:3}]:[{item:'minecraft:cake',count:1}]);
  }
});
test('备药只发批量规则，玻璃搅拌和酿造原料冲压只用普通材料',()=>{
  for(const id of ['glass_bottle','brewing_stand','nether_wart','suspicious_stew','potion','fermented_spider_eye',
    'glistering_melon_slice','melon_slice','brown_mushroom','spider_eye','slime_ball'])knownItems.add('minecraft:'+id);
  const file=built.files.get('kubejs/data/expedition/expedition_exchange/brewing.json');
  assert.equal(!!file,!!config.modules.field_brewing);
  if(file){
    assert.deepEqual(JSON.parse(file.content),{schema:1,brewing:[{batch:3}]});
    assert.deepEqual(file.modules,['field_brewing']);
  }
  const recipes=Object.entries(built.recipes).filter(([key])=>key.startsWith('brew_'));
  assert.equal(recipes.length,config.modules.herbal_workshop?5:0);
  for(const [key,r] of recipes){
    assert.deepEqual(built.files.get('kubejs/data/expedition/recipes/'+key+'.json').modules,['herbal_workshop']);
    assert.deepEqual(r.conditions,[{type:'forge:mod_loaded',modid:'create'}]);
    assert.equal(r.type,key==='brew_bottles'?'create:mixing':'create:compacting');
    assert.equal(r.results.length,1);
    assert.equal(r.results[0].count,key==='brew_bottles'?3:1);
    assert(r.ingredients.every(i=>i.type==='forge:nbt' && i.item && !i.tag && !i.nbt && i.item!=='minecraft:potion'));
  }
});
test('测绘手记只发个人规则，工作盆和机械手只接无附加数据的空白原料',()=>{
  for(const id of ['ink_sac','glow_ink_sac','item_frame','glow_item_frame','filled_map','writable_book'])knownItems.add('minecraft:'+id);
  const file=built.files.get('kubejs/data/expedition/expedition_exchange/atlas.json');
  assert.equal(!!file,!!config.modules.field_atlas);
  if(file){
    assert.deepEqual(JSON.parse(file.content),{schema:1,atlas:[{points:8}]});
    assert.deepEqual(file.modules,['field_atlas']);
  }
  const recipes=Object.entries(built.recipes).filter(([key])=>key.startsWith('atlas_'));
  assert.equal(recipes.length,config.modules.chart_press?4:0);
  for(const [key,r] of recipes){
    assert.deepEqual(built.files.get('kubejs/data/expedition/recipes/'+key+'.json').modules,['chart_press']);
    assert.deepEqual(r.conditions,['create','silentgear'].map(modid=>({type:'forge:mod_loaded',modid})));
    assert.equal(r.type,key==='atlas_frame'?'create:deploying':'create:compacting');
    assert.equal(r.results.length,1);
    assert.equal(r.results[0].count,1);
    assert(r.ingredients.every(i=>i.type==='forge:nbt' && i.item && !i.tag && !i.nbt &&
      !['filled_map','writable_book','written_book','enchanted_book'].includes(i.item.split(':')[1])));
  }
});
test('合并清单只提供优先顺序和开桶盘点，缺少单项清单或站点时隐藏入口',()=>{
  const file=built.files.get('kubejs/data/expedition/expedition_exchange/batches.json');
  knownItems.add('minecraft:name_tag');
  assert.equal(!!file,!!config.modules.batch_lists);
  if(!file)return;
  assert.deepEqual(JSON.parse(file.content),{schema:1,batches:[{limit:4}]});
  assert.deepEqual(file.modules,['batch_lists']);
  const m=built.modules.find(m=>m.id==='batch_lists');
  assert.deepEqual(m.requires,['create','expedition_exchange']);
  assert(!m.recipes && !m.items && !m.materials);
  for(const prop of ['jeiInfo','tooltips'])assert.equal(!!m[prop],!!(config.modules.task_lists && config.modules.base_depot && config.modules.station_demand));
});
test('书房加工固定用水、普通装订与蓝图纸产量，不改灌注或消耗成书',()=>{
  for(const id of ['blue_dye','cartography_table','lectern','bookshelf','enchanting_table'])knownItems.add('minecraft:'+id);
  const recipes=Object.entries(built.recipes).filter(([key])=>key.startsWith('library_'));
  assert.equal(recipes.length,config.modules.scriptorium?7:0);
  for(const [key,row] of recipes){
    assert.deepEqual(built.files.get('kubejs/data/expedition/recipes/'+key+'.json').modules,['scriptorium']);
    assert.deepEqual(row.conditions,['create','immersiveengineering','silentgear'].map(modid=>({type:'forge:mod_loaded',modid})));
    assert.equal(row.results.length,1);
    assert(!row.ingredients.some(i=>i.item?.endsWith('book') || i.item && i.nbt || i.tag?.startsWith('forge:')));
    if(row.results[0].item==='minecraft:paper'){
      assert.equal(row.results[0].count,2);
      assert.equal(row.ingredients.length,5);
      assert.deepEqual(row.ingredients[4],{fluid:'minecraft:water',amount:1000,nbt:{}});
    }
    if(key==='library_blueprint')assert.deepEqual(row.results,[{item:'silentgear:blueprint_paper',count:4}]);
  }
});
test('单项生产清单只新增盘点设置和说明，两个前置模块缺一时关闭提示',()=>{
  const file=built.files.get('kubejs/data/expedition/expedition_exchange/tasks.json');
  assert.equal(!!file,!!config.modules.task_lists);
  for(const id of ['writable_book','bookshelf','emerald'])knownItems.add('minecraft:'+id);
  if(!file)return;
  assert.deepEqual(JSON.parse(file.content),{schema:1,tasks:[{minutes:10}]});
  assert.deepEqual(file.modules,['task_lists']);
  const m=built.modules.find(m=>m.id==='task_lists');
  assert.deepEqual(m.requires,['create','expedition_exchange']);
  assert(!m.recipes && !m.items && !m.materials);
  for(const prop of ['jeiInfo','tooltips'])assert.equal(!!m[prop],!!(config.modules.base_depot && config.modules.station_demand));
});
test('四站需求的参数、原材料和开关一致',()=>{
  const file=built.files.get('kubejs/data/expedition/expedition_exchange/stations.json');
  assert.equal(!!file,!!config.modules.station_demand);
  knownItems.add('minecraft:hay_block');
  if(!file)return;
  assert.deepEqual(JSON.parse(file.content),{schema:1,stations:[{radius:8,baskets:1}]});
  assert.deepEqual(file.modules,['station_demand']);
  const m=built.modules.find(m=>m.id==='station_demand');
  assert.deepEqual(m.requires,['create','expedition_exchange']);
  assert(!m.recipes && !m.items && !m.materials);
  assert.equal(!!m.jeiInfo,!!config.modules.base_depot);
  assert.equal(!!m.tooltips,!!config.modules.base_depot);
});
test('基地分拣和配送逐项核对原件、空容器展开与投料数量',()=>{
  const sources=new Map(sourceData);
  const checked=require('./depot-audit.cjs').audit(built,(mod,name)=>sources.get('data/'+mod+'/recipes/'+name+'.json'));
  for(const id of checked.items)knownItems.add(id);
});
const shelfRules=require('./shelf-workshop.cjs');
const nativeShelves=new Map(sourceData.filter(([p])=>p.startsWith('data/apotheosis/recipes/')));
test('附魔工坊保留神化原方、灌注和每条配方七格原料，另两格限无附加数据的工件',()=>{
  const rows=shelfRules.audit(built,key=>nativeShelves.get(key));
  assert.equal(rows.length,config.modules.shelf_workshop?7:0);
  for(const {before} of rows)for(const input of before)if(input.item?.startsWith('minecraft:'))knownItems.add(input.item);
});
for(const id of built.items.keys())knownItems.add('kubejs:'+id);
function allItemRefs(value,result = new Set()) {
  if(!value || typeof value!=='object')return result;
  for(const[key,child]of Object.entries(value)) {
    if(key==='item'&&typeof child==='string')result.add(child);
    else allItemRefs(child,result);
  }
  return result;
}
test('新增配方和材料的物品引用在本地模组资源中有依据；自定义物品均已定义',()=>{
  const service=built.files.get('kubejs/data/expedition/expedition_exchange/service.json');
  if(service)for(const row of JSON.parse(service.content).service)
    for(const id of [...row.targets,row.material])assert(knownItems.has(id),id);
  for(const id of allItemRefs({recipes:built.recipes,materials:built.materials}))assert(knownItems.has(id),id);
  for (const item of built.items.values()) {
    const match=item.texture.match(/^expedition:item\/([a-z0-9_]+)$/);
    if(match)assert(built.files.has(`kubejs/assets/expedition/textures/item/${match[1]}.png`),item.texture);
  }
  for(const m of built.modules) for(const id of Object.keys(m.tooltips||{}))assert(knownItems.has(id),id);
  const knownTags = new Set(sourceData.flatMap(([p])=>{const m=p.match(/^data\/([^/]+)\/tags\/items\/(.+)\.json$/);return m?[m[1]+':'+m[2]]:[]}));
  function tags(v){if(v&&typeof v==='object')for(const[k,x]of Object.entries(v)){if(k==='tag')assert(knownTags.has(x),x);else tags(x);}}
  // The cache contains mod JARs, not Forge's base copper tags. Unchanged v0.1
  // recipes are covered by the migration hash check; inspect new recipes here.
  for (const mod of built.modules.filter(m=>['resource_processing','astral_fiber','apotheosis_support','steelwoven_fiber'].includes(m.id))) tags(mod.recipes);
});
test('下一趟仅关联已启用的行前目标和个人图鉴，无需行程记录或新增配方',()=>{
  const key='kubejs/data/expedition/expedition_exchange/outlook.json';
  const mod=built.modules.find(m=>m.id==='field_outlook');
  assert.equal(built.files.has(key),!!config.modules.field_outlook);
  if(!mod)return;
  assert(!mod.items&&!mod.recipes&&!mod.guidePages);
  assert.deepEqual(Object.keys(mod.resources),[key]);
  assert.deepEqual(JSON.parse(built.files.get(key).content),{schema:1,outlook:[{pageSize:5}]});
  const active=!!(config.modules.field_departure && config.modules.field_goals &&
      (config.modules.field_discoveries || config.modules.field_bestiary || config.modules.limbo_trial));
  assert.equal(!!mod.tooltips,active);
  assert.equal(!!mod.jeiInfo,active);
});
test('远征见闻依赖行程和个人图鉴，数据只控制分页',()=>{
  const key='kubejs/data/expedition/expedition_exchange/notes.json';
  const mod=built.modules.find(m=>m.id==='field_notes');
  assert.equal(built.files.has(key),!!config.modules.field_notes);
  if(!mod)return;
  assert(!mod.items&&!mod.recipes&&!mod.guidePages);
  assert.deepEqual(Object.keys(mod.resources),[key]);
  assert.deepEqual(JSON.parse(built.files.get(key).content),{schema:1,notes:[{pageSize:5}]});
  const active=!!(config.modules.field_departure && config.modules.field_journey &&
      (config.modules.field_discoveries || config.modules.field_bestiary || config.modules.limbo_trial));
  assert.equal(!!mod.tooltips,active);
  assert.equal(!!mod.jeiInfo,active);
});
test('小队约定由远征清单与临时小队共同启用，只新增分工开关和提示',()=>{
  const key='kubejs/data/expedition/expedition_exchange/coordination.json';
  const mod=built.modules.find(m=>m.id==='field_coordination');
  assert.equal(built.files.has(key),!!config.modules.field_coordination);
  if(!mod)return;
  assert(!mod.items&&!mod.recipes&&!mod.guidePages);
  assert.deepEqual(Object.keys(mod.resources),[key]);
  assert.deepEqual(JSON.parse(built.files.get(key).content),{schema:1,coordination:[{directions:true,tools:true,supplies:true}]});
  const available=!!(config.modules.field_logistics && config.modules.field_departure);
  assert.equal(!!mod.tooltips,available);
  assert.equal(!!mod.jeiInfo,available);
});
test('行前目标仅从已启用的个人记录生成，不增加配方、奖励或物品',()=>{
  const key='kubejs/data/expedition/expedition_exchange/goals.json';
  const mod=built.modules.find(m=>m.id==='field_goals');
  assert.equal(built.files.has(key),!!config.modules.field_goals);
  if(!mod)return;
  assert(!mod.items&&!mod.recipes&&!mod.guidePages);
  assert.deepEqual(Object.keys(mod.resources),[key]);
  assert.deepEqual(JSON.parse(built.files.get(key).content),{schema:1,goals:[{pageSize:5}]});
  assert.equal(!!mod.tooltips,!!(config.modules.field_departure && (config.modules.field_discoveries || config.modules.field_bestiary || config.modules.limbo_trial)));
});
test('回程整理仅添加个人查询配置和提示，依赖行程与出发清单',()=>{
  const key='kubejs/data/expedition/expedition_exchange/haul.json';
  const mod=built.modules.find(m=>m.id==='field_haul');
  assert.equal(built.files.has(key),!!config.modules.field_haul);
  if(!mod)return;
  assert(!mod.items&&!mod.recipes&&!mod.guidePages);
  assert.deepEqual(Object.keys(mod.resources),[key]);
  assert.deepEqual(JSON.parse(built.files.get(key).content),{schema:1,haul:[{pageSize:5}]});
  assert.equal(!!mod.tooltips,!!(config.modules.field_departure && config.modules.field_journey));
});
test('拾遗录核对原表线索、二十陶纹和个人拓印入口',()=>{
  const file='kubejs/data/expedition/expedition_exchange/discoveries.json';
  const prefix='kubejs/data/expedition/advancements/traces/';
  const on=!!config.modules.field_discoveries;
  assert.equal(built.files.has(file),on);
  assert.equal([...built.files.keys()].filter(k=>k.startsWith(prefix)).length,on?14:0);
  if(!on)return;
  const data=JSON.parse(built.files.get(file).content);
  assert.equal(data.schema,1);
  assert.equal(data.discoveries.length,14);
  const tables=new Set(),sherds=new Set();
  for(const site of data.discoveries){
    assert(site.items.length>0 && site.items.length<=12);
    for(const id of site.items)if(id.endsWith('_pottery_sherd'))sherds.add(id);
    const a=JSON.parse(built.files.get(prefix+site.id+'.json').content);
    assert.deepEqual(Object.keys(a).sort(),['criteria','requirements']);
    assert.deepEqual(a.requirements,[Object.keys(a.criteria)]);
    for(const [key,criterion] of Object.entries(a.criteria)){
      const table=criterion.conditions.loot_table;
      assert(!tables.has(table) && table.startsWith('minecraft:') && table.endsWith('/'+key));
      assert.deepEqual(criterion,{trigger:'minecraft:player_generates_container_loot',
        conditions:{player:{location:{dimension:'minecraft:overworld'}},loot_table:table}});
      tables.add(table);
    }
  }
  assert.equal(tables.size,17);
  assert.equal(sherds.size,20);
});
test('异闻录仅增加个人图鉴数据和提示，不改物品或掉落',()=>{
  const key='kubejs/data/expedition/expedition_exchange/bestiary.json';
  assert.equal(built.files.has(key),!!config.modules.field_bestiary);
  if(built.book)assert.equal(built.book.pages.some(page=>page.includes('/mozu notes')),!!config.modules.field_bestiary);
  if(!config.modules.field_bestiary)return;
  const mod=built.modules.find(m=>m.id==='field_bestiary');
  assert(!mod.items&&!mod.recipes&&!mod.guidePages);
  assert.deepEqual(Object.keys(mod.resources),[key]);
  const data=JSON.parse(built.files.get(key).content);
  assert.equal(data.schema,1);
  assert.equal(data.bestiary.length,20);
  assert.equal(new Set(data.bestiary.map(p=>p.entity)).size,20);
  for(const row of data.bestiary){
    assert.deepEqual(Object.keys(row).sort(),['detail','entity','note','warning']);
    for(const key of ['note','detail','warning'])assert(row[key].length>0 && row[key].length<=84);
  }
});
test('行程与一次补货仅增加规则、说明和查询入口',()=>{
  const path='kubejs/data/expedition/expedition_exchange/journey.json';
  assert.equal(built.files.has(path),!!config.modules.field_journey);
  if(!config.modules.field_journey)return;
  const module=built.modules.find(m=>m.id==='field_journey');
  assert(!module.recipes && !module.items && !module.guidePages);
  assert.deepEqual(Object.keys(module.resources),[path]);
  assert.deepEqual(JSON.parse(built.files.get(path).content),{schema:1,journey:[{refillSeconds:90}]});
});
test('途中与回程快补提示只在个人见闻与生产清单同时可用时显示',()=>{
  const flags=config.modules;
  const available=!!(flags.field_start && flags.field_path && flags.progression && flags.field_departure && flags.field_journey &&
    flags.field_notes && flags.field_goals && flags.field_logistics &&
    (flags.field_discoveries || flags.field_bestiary || flags.limbo_trial));
  const journey=built.modules.find(m=>m.id==='field_journey');
  assert.equal(!!journey?.tooltips?.['minecraft:ender_chest']?.some(text=>text.includes('快补')),available);
  assert.equal(!!journey?.jeiInfo?.['minecraft:barrel']?.some(text=>text.includes('快补')),available);
});
test('返程跟单说明随基地任务和个人快补一起裁剪',()=>{
  const m=config.modules;
  const journey=built.modules.find(mod=>mod.id==='field_journey');
  const ready=!!(journey?.tooltips?.['minecraft:ender_chest']?.some(s=>s.includes('快补')) && m.base_depot && m.station_demand && m.task_lists);
  for(const [key,word] of [['minecraft:barrel','查在途'],['minecraft:ender_chest','开桶收货']])
    assert.equal(!!journey?.jeiInfo?.[key]?.some(text=>text.includes(word)),ready);
});
test('远征生产配方与临时队伍边界',()=>{
  const field='kubejs/data/expedition/expedition_exchange/logistics.json';
  assert.equal(built.files.has(field),!!config.modules.field_logistics);
  if(!config.modules.field_logistics)return;
  assert.deepEqual(JSON.parse(built.files.get(field).content),{schema:1,logistics:[{members:4,range:16,minutes:5}]});
  const mod=built.modules.find(m=>m.id==='field_logistics');
  assert.equal(Object.keys(mod.recipes).length,5);
  assert(!mod.items && !mod.guidePages);
  for(const r of Object.values(mod.recipes)){
    assert.equal(r.results.length,1);
    if(r.type==='immersiveengineering:bottling_machine')assert.equal(r.fluid.amount,250);
    else {
      assert.equal(r.type,'create:deploying');
      assert.deepEqual(r.results,[{item:'minecraft:torch',count:4}]);
    }
  }
});
test('远征清单只提供四条建议路线，无配方、奖励或额外注册物',()=>{
  const file='kubejs/data/expedition/expedition_exchange/departures.json',on=config.modules.field_departure;
  assert.equal(built.files.has(file),!!on);
  if(!on)return;
  const mod=built.modules.find(m=>m.id==='field_departure');
  assert.deepEqual(Object.keys(mod.resources),[file]);
  assert(!mod.recipes && !mod.items && !mod.guidePages);
  const {schema,departures}=JSON.parse(built.files.get(file).content);
  assert.equal(schema,1);
  assert.deepEqual(departures.map(r=>r.mode),['mine','dive','ruin','path']);
  for(const row of departures)for(const [k,max] of Object.entries({lights:32,meals:4,powders:8}))
    assert(Number.isInteger(row[k]) && row[k]>=1 && row[k]<=max,k);
  if(built.book)assert(built.book.pages.some(page=>page.includes('/mozu trip')));
});
test('显迹粉原料独占，两条工业路线等产量，关闭模块时移除清单',()=>{
  const {ledger,startup,modes}=require('./field-finds.cjs');
  assert.equal(built.files.has(ledger),!!config.modules.field_finds);
  if(!built.files.has(ledger))return;
  const {finds}=JSON.parse(built.files.get(ledger).content);
  assert.deepEqual(finds.map(f=>f.mode),modes.flatMap(m=>[m,m,m]));
  assert.equal(new Set(finds.map(f=>f.input)).size,12);
  const script=built.files.get('kubejs/startup_scripts/expedition_items.js').content;
  for(const {mode,input,item,count} of finds){
    const stem='powder_'+mode,key=stem+'_'+input.split(':')[1];
    assert.equal(item,'kubejs:expedition_'+stem);
    assert(knownItems.has(input) && [1,2,3].includes(count));
    assert.deepEqual(built.recipes[key+'_mill'],{type:'create:milling',ingredients:[{item:input}],
      processingTime:180,results:[{item,count}]});
    assert.deepEqual(built.recipes[key+'_crush'],{type:'immersiveengineering:crusher',
      input:{item:input},energy:1600,result:{item,count},secondaries:[]});
    assert(script.includes(startup(built.items.get(item.slice(7)))));
    assert(built.files.has('kubejs/assets/expedition/models/item/'+stem+'.json'));
  }
});
test('远征行粮由同一份清单登记，单次随身制作或加热搅拌，不消耗已做好的行粮',()=>{
  const {ledger,wrap}=require('./field-rations.cjs');
  assert.equal(built.files.has(ledger),!!config.modules.field_rations);
  if(!built.files.has(ledger))return;
  const rows=JSON.parse(built.files.get(ledger).content).rations;
  assert.deepEqual(rows.map(r=>r.mode),['mine','dive','ruin','path']);
  const script=built.files.get('kubejs/startup_scripts/expedition_items.js').content;
  for(const r of rows){
    const id='ration_'+r.mode,one=built.recipes[id],two=built.recipes[id+'_mix'];
    assert.deepEqual(one,{type:'minecraft:crafting_shaped',category:'misc',pattern:['FC','H '],
      key:{F:{item:r.food},C:{item:r.hand},H:{item:wrap}},result:{item:r.item,count:1}});
    assert.deepEqual(two,{type:'create:mixing',heatRequirement:'heated',
      ingredients:[r.food,r.food,r.basin,wrap].map(item=>({item})),results:[{item:r.item,count:2}]});
    const item=built.items.get(r.item.slice(7));
    assert.deepEqual(item.food,{effect:r.effect,seconds:r.seconds});
    assert(built.files.has('kubejs/assets/expedition/models/item/'+id+'.json'));
    assert(script.includes(require('./field-rations.cjs').startup(item)));
  }
});
test('新增配方沿用原生格式；数量、加热条件、模具与织造参数有效',()=>{
  const stage2=built.modules.filter(m=>['resource_processing','astral_fiber','apotheosis_support','steelwoven_fiber'].includes(m.id));
  for(const mod of stage2)for(const[id,r]of Object.entries(mod.recipes)){
    const outputs=r.results || [r.result];
    assert(outputs.every(v=>v?.item && Number.isInteger(v.count??1)&&(v.count??1)>0&&(v.count??1)<=64),id);
    if(r.type.startsWith('create:')){
      assert(Array.isArray(r.ingredients)&&r.ingredients.length>0&&r.ingredients.length<=64,id);
      assert(r.results.length<=4);
      if(r.type==='create:mixing')assert.equal(r.heatRequirement,'heated');
      if(r.type==='create:pressing')assert.equal(r.ingredients.length,1);
    }else if(r.type==='immersiveengineering:arc_furnace'){
      assert(r.input.item&&r.energy>0&&r.time>0);assert.deepEqual(r.additives,[]);
    }else if(r.type==='immersiveengineering:metal_press'){
      assert(r.input.item&&r.energy>0);assert.equal(r.mold,'immersiveengineering:mold_plate');
    }else if(r.type==='dimdoors:shaped_tesselating'){
      assert(r.weavingtime>0);assert(r.pattern.length>0&&r.pattern.length<=3);
      const width=r.pattern[0].length;assert(width>0&&width<=3&&r.pattern.every(s=>s.length===width));
      for(const char of r.pattern.join(''))assert(char===' '||r.key[char]);
    }else assert.fail(`Unexpected type ${r.type}`);
  }
});
function inputs(r){
  if(r.pattern)return r.pattern.join('').split('').filter(x=>x!==' ').map(x=>r.key[x]);
  return r.ingredients || [r.input || r.ingredient];
}
function outputs(r){return r.results || [typeof r.result==='string'?{item:r.result}:r.result];}
function quantities(ingredients){
  const result={};
  for(const i of ingredients){
    const key=i.item??'#'+i.tag;
    result[key]=(result[key]||0)+(i.count??1);
  }
  return result;
}
test('暗金属新增加工与原有碎片、金属堆、粒、锭、块转换均守恒',()=>{
  const mass=Object.fromEntries(Object.entries({pieceofdarkmetal:1,pileof_dark_metal:9,dark_metal_nugget:1,dark_metal_ingot:9,dark_metal_block:81}).map(([id,n])=>['born_in_chaos_v1:'+id,n]));
  let checked=0;
  for(const r of [...Object.values(references).filter(r=>r.type?.startsWith('minecraft:')),...Object.values(built.modules.find(m=>m.id==='resource_processing').recipes)]){
    const a=inputs(r),b=outputs(r);
    if(!a.every(i=>i?.item in mass)||!b.every(i=>i?.item in mass))continue;
    const sum=values=>values.reduce((s,i)=>s+mass[i.item]*(i.count||1),0);
    assert.equal(sum(a),sum(b));checked++;
  }
  assert.equal(checked,10);
});
test('两种星纤维加工消耗一致；神化增产保留核心材料成本与冒险模块条件',()=>{
  const fiber=built.modules.find(m=>m.id==='astral_fiber').recipes;
  assert.deepEqual(quantities(inputs(fiber.astral_fiber_weaving)),quantities(inputs(fiber.astral_fiber_mixing)));
  assert.deepEqual(outputs(fiber.astral_fiber_weaving),outputs(fiber.astral_fiber_mixing));
  const apo=built.modules.find(m=>m.id==='apotheosis_support').recipes;
  const condition=references['data/apotheosis/recipes/sigil_of_rebirth.json'].conditions;
  for(const r of Object.values(apo))assert.deepEqual(r.conditions,condition);
  for(const name of ['pressing','metal_press']){
    const r=apo['sigil_blank_'+name];assert.deepEqual(quantities(inputs(r)),{'apotheosis:gem_fused_slate':1});
    assert.deepEqual(outputs(r),[{item:'kubejs:expedition_sigil_blank'}]);
  }
  for(const name of ['rebirth','unnaming']){
    const original=references[`data/apotheosis/recipes/sigil_of_${name}.json`];
    const newer=apo[`sigil_${name}_mixing`];
    const cost=quantities(inputs(newer));cost['apotheosis:gem_fused_slate']=cost['kubejs:expedition_sigil_blank'];delete cost['kubejs:expedition_sigil_blank'];
    assert.deepEqual(cost,quantities(inputs(original)));
    assert.equal(newer.results[0].count,original.result.count+1);
  }
  const newOutputs=Object.values(apo).flatMap(outputs).map(i=>i.item);
  assert(!newOutputs.includes('apotheosis:gem_dust')&&!newOutputs.includes('apotheosis:gem_fused_slate'));
  const woven=built.modules.find(m=>m.id==='steelwoven_fiber');
  if(woven){
    assert.deepEqual(quantities(inputs(woven.recipes.steelwoven_fiber_weaving)),quantities(inputs(woven.recipes.steelwoven_fiber_mixing)));
    assert.deepEqual(outputs(woven.recipes.steelwoven_fiber_weaving),outputs(woven.recipes.steelwoven_fiber_mixing));
    assert.equal(woven.recipes.steelwoven_fiber_weaving.weavingtime>0,true);
  }
});
test('新材料限定部件种类；特性与属性来自已有材料系统；输入没有现成材料冲突',()=>{
  const existing=sourceData.filter(([p])=>p.includes('/silentgear_materials/')).map(([,v])=>v);
  const traits=new Set(existing.flatMap(m=>Object.values(m.traits||{}).flat().map(t=>t.name)));
  const stats=new Set(existing.flatMap(m=>Object.values(m.stats||{}).flatMap(s=>Object.keys(s))));
  const textures=new Set(existing.flatMap(m=>Object.values(m.model||{}).flat().map(t=>t.texture)));
  for(const name of ['astral_fiber','mutant_bone','steelwoven_fiber','hemp_fabric','dark_plate','rose_tip','sturdy_lining','electrum_binding','enduring_lining','sigil_coating','crimson_steel_finish','azure_electrum_finish','tyrian_steel_finish','rift_tip','etherium_finish']){
    const m=built.materials[name];
    if(!m)continue;
    for(const key of Object.values(m.stats).flatMap(s=>Object.keys(s)))assert(stats.has(key),key);
    for(const trait of Object.values(m.traits||{}).flat())assert(traits.has(trait.name),trait.name);
    for(const layer of Object.values(m.model).flat())assert(textures.has(layer.texture),layer.texture);
    for(const id of allItemRefs(m.crafting_items))assert(!existing.some(e=>allItemRefs(e.crafting_items).has(id)),id);
  }
  if(config.modules.dark_lining)assert.deepEqual(Object.keys(built.materials.dark_plate.stats),['lining']);
  if(config.modules.hemp_grip)assert.deepEqual(Object.keys(built.materials.hemp_fabric.stats),['grip']);
  assert.deepEqual(Object.keys(built.materials.astral_fiber.stats).sort(),['binding','cord']);
  assert.deepEqual(Object.keys(built.materials.mutant_bone.stats),['rod']);
  assert.equal(built.materials.mutant_bone.crafting_items.main,undefined);
  assert.deepEqual(Object.keys(built.materials.mutant_bone.crafting_items.subs),['rod']);
  if(built.materials.steelwoven_fiber)assert.deepEqual(Object.keys(built.materials.steelwoven_fiber.stats).sort(),['binding','cord']);
});
test('逐个关闭模块后仍可组装且没有缺失自定义物品；指南只收录启用模块页面',()=>{
  const moduleDefs=new Map(Object.keys(config.modules).map(id=>[id,JSON.parse(fs.readFileSync(path.join(__dirname,'modules',id+'.json'),'utf8'))]));
  for(const id of Object.keys(config.modules)){
    const off=new Set([id]);
    let grown=true;
    while(grown){
      grown=false;
      for(const m of Object.keys(config.modules)){
        if(!off.has(m)&&(moduleDefs.get(m).dependsOn||[]).some(d=>off.has(d))){off.add(m);grown=true;}
      }
    }
    const c={...config,modules:{...config.modules}};
    for(const m of off)c.modules[m]=false;
    const variant=assemble(c);assert(!variant.modules.some(m=>off.has(m.id)));
    for(const ref of allItemRefs({recipes:variant.recipes,materials:variant.materials}))if(ref.startsWith('kubejs:'))assert(variant.items.has(ref.slice(7)),ref);
    for(const ref of variant.jeiInfo.keys())if(ref.startsWith('kubejs:'))assert(variant.items.has(ref.slice(7)),ref);
    if(id==='field_guide')assert.equal(variant.book,null);
    else assert.equal(variant.book.pages.length,2+variant.modules.reduce((n,m)=>n+(m.guidePages||[]).length,0));
  }
});
test('七套防具只接受原物品，双件数值与套装提示一致',()=>{
  if(!config.modules.armor_sets)return;
  const mod=built.modules.find(m=>m.id==='armor_sets');
  const table=JSON.parse(built.files.get('kubejs/data/expedition/expedition_exchange/suits.json').content);
  assert.equal(table.schema,1);
  assert.deepEqual(table.sets.map(row=>row.pair),[10,50,16,16,4,2,1]);
  const ids=table.sets.flatMap(({family})=>(family.endsWith('_diving')?['helmet','boots']:
    ['helmet','chestplate','leggings','boots']).map(slot=>family+'_'+slot));
  assert.equal(new Set(ids).size,24);
  assert.deepEqual(ids.sort(),Object.keys(mod.tooltips).sort());
  for(const id of ids)assert(knownItems.has(id) && mod.tooltips[id][0].includes('/mozu gear set'),id);
});
test('部件专长逐项校验材料槽位、配对、数值和成品提示',()=>{
  if(!config.modules.gear_specialties)return;
  const mod=built.modules.find(m=>m.id==='gear_specialties');
  const table=JSON.parse(built.files.get('kubejs/data/expedition/expedition_exchange/weaves.json').content);
  assert.equal(table.schema,1);
  const unique=new Set();
  for(const {effect,parts,rate} of table.rules) {
    assert(Number.isInteger(rate) && rate>0 && rate<=25);
    assert(parts.length>0 && parts.length<=2);
    const slots=parts.map(token=>{
      const [slot,id]=token.split('/');
      assert(built.materials[id]?.stats[slot],token);
      return slot;
    });
    assert.equal(new Set(slots).size,slots.length);
    unique.add(effect+':'+[...parts].sort().join(','));
  }
  assert.equal(unique.size,table.rules.length);
  for(const id of Object.keys(mod.tooltips))assert(knownItems.has(id) && mod.tooltips[id][0].includes('/mozu gear parts'),id);
});
test('精加工只收普通原料，每份额外收费，成品分级不超过 A',()=>{
  if(!config.modules.precision_finishing)return;
  const routes=built.modules.find(m=>m.id==='precision_finishing').recipes;
  assert.equal(Object.keys(routes).length,8);
  for(const [name,r] of Object.entries(routes)) {
    const basin=r.type==='create:mixing', inputs=basin?r.ingredients:r.inputs;
    assert.equal(inputs.length,3);
    assert.equal(inputs[0].type,'forge:nbt');
    assert(!inputs[0].nbt);
    const out=basin?r.results[0]:r.result;
    assert.deepEqual(out.nbt,{SGear_Grade:basin?'C':'A'});
    assert.equal(out.count??1,1);
    assert.equal(out.item,inputs[0].item.replace('_ingot','_dust').replace('create:rose_quartz','create:polished_rose_quartz'),name);
    assert(knownItems.has(out.item));
  }
});
test('指南页格式、长度与更新标记有效；发布包不含运行探针',()=>{
  assert(built.book.pages.length<100);
  built.book.pages.forEach(p=>assert(require('./guide.cjs').plain(p).length<180));
  if(require('./adventure.cjs').active(config))assert.match(built.files.get('kubejs/server_scripts/expedition_guide.js').content,/expedition:field_notes/);
  else assert(built.files.get('kubejs/server_scripts/expedition_guide.js').content.includes('expeditionGuideV'+(config.guideVersion||config.version).replaceAll('.','')));
  // This is an IE block name. No script or other probe-like file may pass the shipping gate.
  const sensor='kubejs/data/expedition/recipes/strip_machine_connector_probe.json';
  for(const f of manifest.files.filter(f=>f.path.includes('probe'))){
    assert.equal(f.path,sensor);
    assert.deepEqual(f.modules,['machine_workshop']);
    assert.deepEqual(built.recipes.strip_machine_connector_probe.ingredients[0],
      {type:'forge:nbt',item:'immersiveengineering:connector_probe'});
  }
  const probe=fs.readFileSync(path.resolve(__dirname,'../expedition_runtime_probe.js'),'utf8');
  new vm.Script(probe);assert(probe.includes('isAmmoOfGun(gun, stack)'));assert(!probe.includes('isAmmoOfGun(stack, gun)'));
});
test('JEI 信息页引用有效物品、无重复、无被禁来源描述', () => {
  const notes={field_orchard:4,orchard_processing:3,field_coast:8,coast_processing:3,field_market:4,wandering_barter:2,field_care:4,honey_processing:3,field_brewing:5,herbal_workshop:4,field_atlas:4,chart_press:2,batch_lists:1,scriptorium:3,task_lists:3,station_demand:3,base_depot:5,depot_lines:4,depot_conveyors:3,flax_cultivation:3,pasture_fittings:4,spinning_house:3,wool_furnishings:6,hide_workshop:4,apiary_kitchen:5,homestead_joinery:4,field_mill:3,farm_cycle:4,kitchen_oven:3,soup_pot:4,home_supplies:6,farm_orders:3,garden_pigments:5,window_press:3,colour_workshop:3,site_building:7,hemp_interiors:4,carved_glass:3,fixture_workshop:3,industrial_lighting:3,hanging_lights:6,field_outlook:1,field_notes:1,field_coordination:1,field_goals:1,field_haul:1,field_discoveries:1,field_bestiary:1,field_journey:2,field_logistics:4,field_departure:4,field_finds:4,field_rations:4,gear_receipts:1,gear_decisions:1,part_fitting:1,loadout_review:1,set_service:1,field_survey:4,plant_trunk:3,plant_load:3,plant_flow:4,plant_meter:5,plant_workshop:6,machine_workshop:15,wire_workshop:8,factory_stock:6,precision_supply:1,shelf_workshop:7,precision_finishing:2,gear_specialties:6,armor_sets:5,relic_workshop:4,master_books:1,jei_information:14,milestone_choices:3,master_outfits:5,arcane_tempering:2, industrial_alloys:2,gear_alloys:2,wire_weaving:1,slate_processing:1,dark_lining:1,hemp_grip:1,workshop_assembly:3,woven_transport:1,rose_tip:1,sturdy_lining:1,workshop_recovery:5,sigil_workshop:2,electrum_binding:1,enduring_lining:1,sheet_finishing:2,advanced_metallurgy:3,industrial_kits:2,powder_finishing:3,affix_grading:5,industrial_service:1,reclaimed_orders:2,site_recovery:5,rift_metallurgy:2,ether_industry:3,scrap_components:2,scrap_sheets:2,socket_workshop:1,thread_press:1,workshop_demand:3,field_barter:1,wire_recovery:1,scrap_parts:1,industrial_returns:8};
  for(const [id,count] of Object.entries(notes))if(config.modules[id] && (id!=='batch_lists' || config.modules.task_lists && config.modules.station_demand && config.modules.base_depot) && (id!=='task_lists' || config.modules.station_demand && config.modules.base_depot) && (id!=='station_demand' || config.modules.base_depot) && (id!=='field_journey' || config.modules.field_departure) && (id!=='field_haul' || config.modules.field_journey && config.modules.field_departure)
    && (id!=='field_outlook' || config.modules.field_departure && config.modules.field_goals &&
      (config.modules.field_discoveries || config.modules.field_bestiary || config.modules.limbo_trial))
    && (id!=='field_notes' || config.modules.field_departure && config.modules.field_journey &&
      (config.modules.field_discoveries || config.modules.field_bestiary || config.modules.limbo_trial))
    && (id!=='field_orchard' || config.modules.orchard_processing && config.modules.field_market && config.modules.field_care && config.modules.field_brewing)
    && (id!=='field_coast' || config.modules.field_rations && config.modules.field_departure && config.modules.field_market && config.modules.field_care && config.modules.field_brewing)
    && (id!=='field_market' || config.modules.field_brewing && config.modules.field_care)
    && (id!=='field_coordination' || config.modules.field_departure && config.modules.field_logistics)
    && (id!=='field_goals' || config.modules.field_departure && (config.modules.field_discoveries || config.modules.field_bestiary || config.modules.limbo_trial)))
    assert.equal(Object.keys(built.modules.find(m=>m.id===id).jeiInfo).length,count,id);
  // Inspect source keys before JSON.parse can silently collapse duplicate item IDs.
  const ids = built.modules.filter(m=>m.jeiInfo).flatMap(m=>{
    const source=fs.readFileSync(path.join(__dirname,'modules',m.id+'.json'),'utf8');
    const matches=[...source.matchAll(/"([a-z0-9_]+:[a-z0-9_]+)"\s*:\s*\[/g)].map(match=>match[1]);
    // Tooltips often refer to the same item. Count both sections explicitly.
    assert.deepEqual(matches.sort(),[...Object.keys(m.jeiInfo),...Object.keys(m.tooltips||{})].sort());
    return Object.keys(m.jeiInfo);
  });
  assert.deepEqual(ids.sort(), [...built.jeiInfo.keys()].sort());
  const banned = [/掉率/, /爆率/, /概率/, /几率/, /必掉/, /必出/, /隐藏奖励/, /首领秘密/];
  for (const [id, v] of built.jeiInfo) {
    assert(knownItems.has(id), `JEI info item not known: ${id}`);
    assert(v.lines.length >= 1 && v.lines.length <= 8, `JEI info lines out of range for ${id}`);
    const seen = new Set();
    for (const line of v.lines) {
      assert(line.length >= 2 && line.length <= 80, `JEI info line length out of range for ${id}: ${line}`);
      assert(!seen.has(line), `duplicate JEI info line for ${id}: ${line}`);
      seen.add(line);
      for (const re of banned) assert(!re.test(line), `banned source phrase in ${id}: ${line}`);
    }
  }
  for (const id of built.jeiInfo.keys()) {
    if (id.startsWith('kubejs:')) assert(built.items.has(id.slice(7)), `JEI info references undefined custom item ${id}`);
  }
});
test('JEI 可选客户端脚本只注册 information，模拟缺少 JEIEvents 时跳过注册', () => {
  const mod = built.modules.find(m => m.id === 'jei_information');
  assert(mod, 'jei_information module enabled');
  assert(mod.requires.includes('jei'), 'jei_information requires jei');
  const src = built.files.get('kubejs/client_scripts/expedition_jei.js');
  assert(src, 'jei script generated');
  const text = Buffer.isBuffer(src.content) ? src.content.toString('utf8') : src.content;
  assert(text.startsWith('// requires: jei\n'));
  vm.runInNewContext(text, Object.create(null));
  const registered = new Map();
  let callbacks = 0;
  vm.runInNewContext(text, {JEIEvents:{information(fn) {
    callbacks++;
    fn({addItem(id,lines) {
      assert(!registered.has(id));
      registered.set(id, Array.from(lines));
    }});
  }}});
  assert.equal(callbacks,1);
  assert.deepEqual(registered, new Map([...built.jeiInfo].map(([id,v])=>[id,v.lines])));
  assert(text.includes('JEIEvents.information(event => {'), 'jei script uses JEIEvents.information');
  assert.equal((text.match(/event\.addItem\(/g) || []).length, built.jeiInfo.size, 'one addItem per info entry');
  assert(!/JEIEvents\.(hideItems|hideFluids|removeCategories|removeRecipes|addItems|subtypes)/.test(text), 'jei script only uses information event');
});
test('关闭 jei_information 后不生成 JEI 脚本，其余客户端产物不受影响', () => {
  const off = {...config, modules: {...config.modules, jei_information: false}};
  const variant = assemble(off);
  assert(!variant.files.has('kubejs/client_scripts/expedition_jei.js'), 'jei script absent when module off');
  assert.equal(variant.jeiInfo.size, 0, 'jeiInfo empty when module off');
  assert(variant.files.has('kubejs/client_scripts/expedition_tooltips.js'), 'tooltips unaffected');
});
test('JEI 语言资源为 3 个按键名，无格式参数/颜色码，无命名空间冲突，关模块后移除', () => {
  const jeiLang = built.files.get('kubejs/assets/jei/lang/zh_cn.json');
  assert(jeiLang, 'jei lang resource present');
  const text = Buffer.isBuffer(jeiLang.content) ? jeiLang.content.toString('utf8') : jeiLang.content;
  const jei = JSON.parse(text);
  assert.deepEqual(jei, {
    'key.jei.showBookmarkTooltipFeatures': '显示书签详情',
    'key.jei.quickMove': '快速移动幽灵物品',
    'key.jei.shareToChat': '分享物品到聊天'
  });
  for (const [k, v] of Object.entries(jei)) {
    assert(!/%/.test(v), `no format params in ${k}`);
    assert(!/[§&][0-9a-fklmnor]/i.test(v), `no color/style codes in ${k}`);
  }
  const loc = built.modules.find(m => m.id === 'localization_zh_cn');
  for (const rel of Object.keys(loc.resources || {})) assert(!rel.includes('/jei/lang/'), 'no jei namespace in localization module');
  const off = {...config, modules: {...config.modules, jei_information: false}};
  assert(!assemble(off).files.has('kubejs/assets/jei/lang/zh_cn.json'), 'jei lang removed when module off');
});
test('材料信息与织造顺序、数量、弹药型号及冒险模块条件一致', () => {
  const info = id=>built.jeiInfo.get(id).lines.join('\n');
  for (const [name,order] of [['astral_fiber','稳定织物、星尘、稳定织物'],['steelwoven_fiber','星纤维、钢板、星纤维']]) {
    const recipe=built.recipes[name+'_weaving'];
    const terms={'dimdoors:stable_fabric':'稳定织物','enigmaticlegacy:astral_dust':'星尘','kubejs:expedition_astral_fiber':'星纤维','forge:plates/steel':'钢板'};
    assert.equal(inputs(recipe).map(i=>terms[i.item||i.tag]).join('、'),order);
    assert(info(recipe.result.item).includes(order+'，得到 '+recipe.result.count+' 个'));
  }
  for(const [name,label,ammo] of [['load_9mm','9mm','tacz:9mm'],['load_556','5.56×45','tacz:556x45']]) {
    const r=built.recipes[name], out=r.results[0];
    assert.equal(out.nbt.AmmoId,ammo);
    assert(info(r.ingredients[0].item).includes(out.count+' 发 '+label));
  }
  for (const id of ['apotheosis:gem_fused_slate','kubejs:expedition_sigil_blank']) assert(info(id).includes('神化冒险模块'));
});
test('生活手记只累计个人进度，两条工坊备选保留原节点和成熟产线，行粮可独立关闭',()=>{
  require('./field-path.cjs').audit(built,config,knownItems);
});
test('成长成就保留个人弹窗，阶段与备选路线不向公共聊天重复播报',()=>{
  const progression='kubejs/data/expedition/advancements/progression/';
  for(const [id,file] of built.files)if(id.startsWith(progression)){
    const {display}=JSON.parse(file.content);
    const muted=file.modules.includes('quiet_progress');
    assert.equal(muted,!!config.modules.quiet_progress && !id.endsWith('/root.json') && !file.modules.includes('field_path'),id);
    assert.equal(display.announce_to_chat,!muted && !id.endsWith('/root.json') && !file.modules.includes('field_path'),id);
    assert.equal(display.show_toast,!require('./adventure.cjs').active(config) && !['root.json','hearth.json'].includes(id.slice(progression.length)),id);
  }
});
test('中期路线手册标出同格数量，远行分支跟随行粮开关',()=>{
  const m=config.modules;
  if(!m.field_guide || !m.progression || !m.field_path || !m.milestone_choices)return;
  const page=built.book.pages.map(require('./guide.cjs').plain).find(p=>p.startsWith('成熟工坊\n'));
  assert(page?.includes(m.field_start?'/mozu path mid 查工位':'/mozu path mid 比路线') && page.includes('同格 4 个稳定织物') && page.includes('暗金属锭'));
  assert.equal(page.includes('问价'),!!(m.field_start&&m.career_orders&&m.field_market));
  assert.equal(page.includes('远行前夜'),!!m.field_rations);
});
test('高阶研习仍为任选一条，手册能找到合并备料与渠道比较',()=>{
  const m=config.modules;
  if(!m.field_guide || !m.progression || !m.field_path || !m.milestone_choices)return;
  const page=built.book.pages.map(require('./guide.cjs').plain).find(p=>p.startsWith('三条高阶路线\n'));
  assert(page?.includes('/mozu path master') && page.includes('任选一条'));
  assert.equal(page.includes('急修先留料'),!!(m.field_start&&m.set_service));
  const use=built.book.pages.map(require('./guide.cjs').plain).filter(p=>p.includes('/mozu path master use'));
  assert.equal(use.length,m.field_start&&m.arcane_tempering?1:0);
  if(use.length){
    assert.match(use[0],/gear enhance[\s\S]*gear compare/);
    assert.equal(use[0].includes('/mozu trip dive gear'),!!m.field_departure);
  }
  assert.equal(page.includes('/mozu forge fill routes'),!!m.relic_forging);
});
test('材料目标入口与远征、工坊备料桶的启用状态相符',()=>{
  const m=config.modules;
  if(!m.field_guide || !m.progression || !m.field_path || !m.milestone_choices)return;
  const page=built.book.pages.map(require('./guide.cjs').plain).find(p=>p.startsWith('三条高阶路线\n'));
  assert.equal(page.includes('/mozu trip source'),!!m.field_departure);
  assert.equal(page.includes('工坊备料'),!!(m.field_departure && m.field_journey && m.base_depot));
});
test('高阶工序沿用现有指南页，按个人行程开关显示重查命令',()=>{
  const m=config.modules;
  if(!m.field_guide || !m.progression || !m.field_path || !m.milestone_choices)return;
  const page=built.book.pages.map(require('./guide.cjs').plain).find(p=>p.startsWith('三条高阶路线\n'));
  assert(page.includes('下一步'));
  assert.equal(page.includes('/mozu trip next'),!!(m.field_departure && m.field_journey));
});
test('落脚与首次进门复用手记，四项行装建议可独立停用',()=>{
  const m=config.modules,enabled=!!(m.field_start&&m.field_path&&m.progression);
  const file=built.files.get('kubejs/data/expedition/expedition_exchange/first_steps.json');
  assert.equal(!!file,enabled);
  if(enabled){
    assert.deepEqual(JSON.parse(file.content),{schema:1,firstSteps:[{lights:8,meals:3,blocks:16,slots:2}]});
    assert.deepEqual(file.modules,['field_start']);
  }
  if(m.field_guide){
    const pages=built.book.pages.map(require('./guide.cjs').plain);
    for(const cmd of ['/mozu start','/mozu start kit','/mozu start door'])
      assert.equal(pages.some(page=>page.includes(cmd)),enabled,cmd);
  }
});
test('回家整理与原有起步开关一致，没有重复发书',()=>{
  if(!config.modules.field_guide)return;
  const page=built.book.pages.map(require('./guide.cjs').plain).find(p=>p.startsWith('补给来源'));
  assert.equal(page.includes('/mozu start sort'),!!(config.modules.field_start&&config.modules.field_path&&config.modules.progression));
  assert.equal((built.files.get('kubejs/server_scripts/expedition_guide.js').content.match(/event\.player\.give\(/g)||[]).length,require('./adventure.cjs').active(config)?0:1);
});
test('花料后手动核对接在同一页，关掉起步或成长时不留入口',()=>{
  const m=config.modules;
  if(!m.field_guide)return;
  const pages=built.book.pages.map(require('./guide.cjs').plain).filter(p=>p.includes('先记现状'));
  assert.equal(pages.length,m.field_start&&m.field_path&&m.progression?1:0);
  for(const page of pages)assert(page.includes('怎么花')&&page.includes('收好后看结果'));
});
test('归来取舍复用起步入口与现有持有条件，无独立任务或二次发书',()=>{
  const m=config.modules;
  if(m.field_guide){
    const links=built.book.pages.map(require('./guide.cjs').plain).filter(p=>p.includes('怎么花'));
    assert.equal(links.length,m.field_start&&m.field_path&&m.progression?1:0);
    for(const page of links)assert(page.includes('/mozu start sort')&&page.includes('没记行程'));
  }
  if(m.field_start&&m.field_path&&m.progression){
    const raw=built.files.get('kubejs/data/expedition/advancements/progression/mid_processing.json');
    const r=JSON.parse(raw.content).criteria.materials;
    assert.equal(r.trigger,'minecraft:inventory_changed');
    assert.deepEqual(r.conditions.items,[{items:['dimdoors:stable_fabric'],count:{min:4}},{items:['born_in_chaos_v1:dark_metal_ingot']}]);
  }
});
test('取件后核对只在可记目标的版本出现，保留原有领取和进度数据',()=>{
  const m=config.modules;
  if(!m.field_guide)return;
  const page=built.book.pages.map(require('./guide.cjs').plain).find(p=>p.startsWith('三条高阶路线\n'))||'';
  assert.equal(page.includes('取件后自动核对'),!!(m.field_guide&&m.progression&&m.field_path&&m.milestone_choices&&m.field_departure&&m.field_journey));
  if(!m.field_path || !m.progression || !m.milestone_choices)return;
  const data='kubejs/data/expedition/';
  const defs=JSON.parse(built.files.get(data+'expedition_exchange/choices.json').content);
  assert.equal(defs.nodes.filter(x=>x.id==='master').length,1);
  for(const id of ['mysticism','resonance']){
    const path=data+'advancements/progression/'+id+'.json';
    const row=built.files.get(path);
    if(!row)continue;
    const a=JSON.parse(row.content);
    assert.deepEqual(a.requirements,Object.keys(a.criteria).map(k=>[k]));
  }
});
test('交易引用和节点来源完整，组件数据没有缺失物品、悬空成就或空奖励',()=>{
  const file=name=>JSON.parse(built.files.get('kubejs/data/expedition/expedition_exchange/'+name+'.json').content);
  const vanilla=new Set('iron_ingot gold_ingot copper_ingot copper_block quartz slime_ball shield cobblestone oak_planks leather redstone coal glass string'.split(' ').map(id=>'minecraft:'+id));
  function valid(id){
    assert(knownItems.has(id)||vanilla.has(id),id);
  }
  function check(row){
    valid(row.item);
    assert(Number.isInteger(row.count)&&row.count>=1&&row.count<=64);
  }
  if(config.modules.precision_supply){
    const wheel=file('wheels');
    assert.deepEqual(wheel,{schema:1,orders:[{"job":"machinist","level":3,"emeralds":3,"input":{"item":"create:andesite_alloy","count":3},"result":{"item":"create:cogwheel","count":10},"uses":2,"xp":5}]});
    check(wheel.orders[0].input);check(wheel.orders[0].result);
  }
  if(config.modules.career_orders){
    const {orders}=file('careers');
    assert.equal(orders.length,15);
    for(const order of orders){
      check(order.input);check(order.result);
      assert(order.emeralds>0 && order.input.item!==order.result.item);
    }
  }
  if(config.modules.master_books){
    const {books}=file('manuals');
    assert.equal(books.length,5);
    assert.equal(new Set(books.map(o=>o.job)).size,5);
    assert.equal(new Set(books.map(o=>o.enchantment)).size,5);
    for(const o of books){
      check(o.input);
      assert(o.rank>=1 && o.rank<=4 && o.emeralds>=12 && o.emeralds<=32);
    }
  }
  if(config.modules.relic_workshop){
    const {sets,upgrades}=file('relics');
    const slots=['helmet','chestplate','leggings','boots'];
    assert.deepEqual([sets.length,new Set(sets.map(s=>s.family)).size,upgrades.length],[3,3,4]);
    for(const group of sets){
      valid(group.material);
      for(const slot of slots){
        valid(group.family+'_'+slot);
        const parts=upgrades.filter(r=>r.slots.includes(slot)).map(r=>r.material);
        assert.equal(parts.length,2);
        assert.equal(new Set([group.material,...parts]).size,3);
        parts.forEach(valid);
      }
    }
  }
  if(config.modules.master_outfits){
    const {orders}=file('outfits');
    assert.equal(new Set(orders.map(o=>o.job)).size,5);
    for(const o of orders){
      check(o.input);check(o.result);
      assert(o.level===5&&o.uses===1&&o.rank===3&&o.emeralds>=10);
    }
  }
  if(config.modules.arcane_tempering){
    const pairs=new Set();
    for(const r of file('tempering').rules){
      valid(r.material);
      for(const target of r.targets){
        valid(target);
        assert(!pairs.has(target+'/'+r.material));
        pairs.add(target+'/'+r.material);
      }
    }
    assert.equal(pairs.size,15);
  }
  if(config.modules.field_barter){
    const supply=file('barter');
    check(supply.support);check(supply.goods);
    assert.deepEqual(supply,{"schema":1,"support":{"item":"minecraft:bone","count":8},"goods":{"item":"minecraft:rotten_flesh","count":24},"emeralds":1,"uses":3,"xp":4});
  }
  if(config.modules.workshop_demand){
    const {demand}=file('demand');
    assert.equal(demand.length,10);
    for(const row of demand){
      check(row.support);check(row.goods);
      assert([2,4].includes(row.level)&&row.support.item!==row.goods.item);
    }
  }
  if(config.modules.milestone_choices){
    const {nodes}=file('choices');
    const routes=file('routes');
    assert.deepEqual(routes,{schema:1,works:'expedition:progression/arcana',master:'expedition:progression/mysticism'});
    assert.equal(nodes.length,4);
    for(const node of nodes){
      check(node.gear);check(node.materials);
      assert(node.requirements.length>0&&node.requirements.every(g=>g.length>0));
      for(const id of node.requirements.flat().concat(routes[node.id]||[])){
        assert(/^expedition:progression\/[a-z_]+$/.test(id));
        const path='kubejs/data/expedition/advancements/'+id.slice(11)+'.json';
        assert(built.files.has(path),id);
        const advancement=JSON.parse(built.files.get(path).content);
        if(['assembly','resonance','arcana','mysticism'].some(key=>id.endsWith('/'+key))){
          for(const criterion of Object.values(advancement.criteria))
            for(const row of criterion.conditions.items)row.items.forEach(valid);
        }
      }
    }
  }
});
test('初期加工四选一，中期同时持有，后期五个条件可分次达成', () => {
  const node=id=>JSON.parse(built.files.get('kubejs/data/expedition/advancements/progression/'+id+'.json').content);
  const early=node('early_crafting'), mid=node('mid_processing'), late=node('late_tech');
  assert.deepEqual(early.requirements,[['crafted_any']]);
  assert.deepEqual(early.criteria.crafted_any.conditions.items,[{items:[
    'kubejs:expedition_sigil_blank','kubejs:expedition_pistol_casing_batch',
    'kubejs:expedition_rifle_casing_batch','born_in_chaos_v1:pileof_dark_metal']}]);
  assert.deepEqual(mid.criteria.materials.conditions.items,[{items:['dimdoors:stable_fabric'],count:{min:4}},{items:['born_in_chaos_v1:dark_metal_ingot']}]);
  assert.deepEqual(late.requirements,[['ammo9'],['ammo556'],['rebirth'],['unnaming'],['dark']]);
  assert.deepEqual(late.requirements.map(([id])=>late.criteria[id].conditions.items[0].count?.min??1),[30,18,7,7,1]);
});
test('玩家指南章节齐全且无内部编号/命令/权重/未开放内容', () => {
  const text = built.book.pages.map(require('./guide.cjs').plain).join('\n');
  for (const s of ['初次进入', 'JEI 配方查询', '科技侧', '神秘侧', '材料已经相通', '补给来源', '维度门基础', '特殊怪物'])
    assert(text.includes(s), `missing guide section ${s}`);
  const banned = [
    /camp_|monastery_|oak_camp|loot_house|loot_fort|loot_towers|fort_sites|bic_|thornborn_|plague_asylum/,
    /\/expedition/,
    /权重|预算|候选池|验收门|工程门|测试门|点数/,
    /终局合成|水中合成|受管探索|物品栏左侧|必定显示|必掉/,
    /\bWDA\b|\bL12\b|\bL13\b|\bBiC\b|\bMM\b/
  ];
  for (const re of banned) assert(!re.test(text), `forbidden content in guide: ${re}`);
});
const sawOverrides=[...built.files.keys()].filter(key=>key.startsWith('kubejs/data/immersiveengineering/recipes/'));
test('防腐木仅覆盖可复原的三条锯台阶配方，主产和用电保留',()=>{
  assert.equal(sawOverrides.length,config.modules.industrial_returns?3:0);
  for(const file of sawOverrides){
    const wood=path.basename(file,'_slab.json');
    assert.deepEqual(JSON.parse(built.files.get(file).content),{
      type:'immersiveengineering:sawmill',energy:800,input:{item:'immersiveengineering:'+wood},
      result:{item:'immersiveengineering:slab_'+wood,count:2},secondaries:[]});
  }
});
const overrides=[...built.files.keys()].filter(key=>key.startsWith('kubejs/data/apotheosis/recipes/salvaging/'));
const catalysts=[...built.files.keys()].filter(key=>key.startsWith('kubejs/data/silentgear/tags/items/grader_catalysts/'));
const serviceFile=built.files.get('kubejs/data/expedition/expedition_exchange/service.json');
const serviceIds=serviceFile?JSON.parse(serviceFile.content).service.flatMap(group=>group.targets):[];
if(config.modules.relic_workshop){
  const doc=JSON.parse(built.files.get('kubejs/data/expedition/expedition_exchange/relics.json').content);
  for(const group of doc.sets)for(const slot of ['helmet','chestplate','leggings','boots'])serviceIds.push(group.family+'_'+slot);
}
test('五档词缀拆解、分级标签与工业维护按模块隔离',()=>{
  const enabled=config.modules;
  assert.equal(overrides.length,enabled.affix_salvage?5:0);
  for(const file of overrides){
    const row=JSON.parse(built.files.get(file).content);
    const tier=path.basename(file,'_material.json');
    assert.deepEqual(row,{type:'apotheosis:salvaging',conditions:[{type:'apotheosis:module',module:'adventure'}],
      input:{type:'apotheosis:affix_item',rarity:'apotheosis:'+tier},
      outputs:[{stack:{item:'apotheosis:'+tier+'_material'},min_count:1,max_count:tier==='common'?1:2}]});
  }
  assert.equal(catalysts.length,enabled.affix_grading?3:0);
  for(const file of catalysts){
    const tier={tier2:'rare',tier3:'epic',tier4:'mythic'}[path.basename(file,'.json')];
    assert.deepEqual(JSON.parse(built.files.get(file).content),{replace:false,values:[{id:'apotheosis:'+tier+'_material',required:false}]});
  }
  assert.equal(serviceIds.length,(enabled.industrial_service?14:0)+(enabled.relic_workshop?12:0));
  assert.equal(new Set(serviceIds).size,serviceIds.length);
});
test('结果核对仅提供个人临时记录与说明，未加入配方',()=>{
  const key='kubejs/data/expedition/expedition_exchange/receipts.json';
  const data=built.files.get(key);
  assert.equal(!!data,!!config.modules.gear_receipts);
  if(data){
    assert.deepEqual(JSON.parse(data.content),{schema:1,minutes:10,slots:6});
    const mod=built.modules.find(m=>m.id==='gear_receipts');
    assert.deepEqual(mod.recipes,{});
    assert.deepEqual(mod.dependsOn,[]);
    assert.deepEqual(mod.requires,['expedition_exchange']);
    assert.deepEqual(Object.keys(mod.resources),[key]);
  }
});
test('三案对照只提供查询，不新增物品或锻造途径',()=>{
  const data=built.files.get('kubejs/data/expedition/expedition_exchange/decisions.json');
  assert.equal(!!data,!!config.modules.gear_decisions);
  if(data){
    assert.deepEqual(JSON.parse(data.content),{schema:1,page:6,parts:2,spares:1});
    const mod=built.modules.find(m=>m.id==='gear_decisions');
    assert.deepEqual(mod.recipes,{});
    assert.deepEqual(mod.dependsOn,[]);
    assert.deepEqual(mod.requires,['expedition_exchange']);
    assert.deepEqual(Object.keys(mod.resources),['kubejs/data/expedition/expedition_exchange/decisions.json']);
  }
});
test('部件试装锁定原配方，开关不增加合成途径',()=>{
  const data=built.files.get('kubejs/data/expedition/expedition_exchange/fitting.json');
  assert.equal(!!data,!!config.modules.part_fitting);
  if(data){
    assert.deepEqual(JSON.parse(data.content),{schema:1,parts:2,recipe:'silentgear:swap_gear_part'});
    const original='data/silentgear/recipes/swap_gear_part.json';
    const tables=Object.values(raw).filter(files=>files[original]).map(files=>JSON.parse(files[original]));
    assert.deepEqual(tables,[{type:'silentgear:swap_gear_part',category:'misc'}]);
    assert(!built.files.has('kubejs/'+original));
    const mod=built.modules.find(m=>m.id==='part_fitting');
    assert.deepEqual(mod.recipes,{});
    assert.deepEqual(mod.requires,['expedition_exchange','silentgear']);
  }
});
test('换装对照可独立开关，只引入查询配置和客户端提示',()=>{
  const data=built.files.get('kubejs/data/expedition/expedition_exchange/loadout.json');
  assert.equal(!!data,!!config.modules.loadout_review);
  if(data){
    assert.deepEqual(JSON.parse(data.content),{schema:1,page:6,slots:2});
    const mod=built.modules.find(m=>m.id==='loadout_review');
    assert.deepEqual(mod.recipes,{});
    assert.deepEqual(mod.dependsOn,[]);
    assert.deepEqual(mod.requires,['expedition_exchange']);
  }
});
test('整套维护开关与阈值独立，未引入额外配方',()=>{
  const slot=built.files.get('kubejs/data/expedition/expedition_exchange/roster.json');
  assert.equal(!!slot,!!config.modules.set_service);
  if(slot){
    assert.deepEqual(JSON.parse(slot.content),{schema:1,low:20,critical:5});
    assert.deepEqual(built.modules.find(m=>m.id==='set_service').recipes,{});
  }
});
const advancedRecipeCount=[...built.files.keys()].filter(k=>built.files.get(k).modules.includes('advanced_crafting') && k.startsWith('kubejs/data/enigmaticlegacy/recipes/')).length;
const forging=require('./relic-forging.cjs');
const etheriumCount=forging.paths.filter(path=>built.files.has(path)).length;
test('以太四件保留基础成本，四类法石或工业件二选一，边狱只开独立事件',()=>{
  assert.equal(etheriumCount,config.modules.relic_forging?4:0);
  if(etheriumCount){
    const data=new Map(Object.values(raw).flatMap(mod=>Object.entries(mod).filter(([key])=>key.includes('/recipes/'))));
    const rows=forging.audit(built,{data,read:key=>JSON.parse(data.get(key))});
    assert(forging.plans(rows).every(p=>p.ingots===24));
  }
  assert.equal(built.files.has(forging.limboPath),!!config.modules.limbo_trial);
  if(config.modules.limbo_trial)assert.deepEqual(JSON.parse(built.files.get(forging.limboPath).content),forging.ticket);
});
const market=require('./master-materials.cjs');
const gradedBuyers=config.modules.master_materials?market.stock(built).length:0;
test('四项强力配方保留原生开关和核心，高阶回收按五职业三档拆分',()=>{
  assert.equal(gradedBuyers,config.modules.master_materials?5:0);
  assert.equal(advancedRecipeCount,config.modules.advanced_crafting?4:0);
  if(advancedRecipeCount){
    // Preserve verify.cjs's existing offline contract. Tests additionally read every pinned archive.
    const data=new Map(Object.values(raw).flatMap(mod=>Object.entries(mod).filter(([key])=>key.includes('/recipes/'))));
    market.rules(built,{data,read:key=>JSON.parse(data.get(key))});
  }
});
const result={version:config.version,status:'static_checks_passed',checks,counts:{files:manifest.files.length,modules:built.modules.length,shelfRoutes:built.modules.find(m=>m.id==='shelf_workshop')?Object.keys(shelfRules.swaps).length:0,recipeJsons:Object.keys(built.recipes).length,advancedRecipeCount,etheriumCount,gradedOrders:gradedBuyers*3,salvageOverrides:overrides.length,sawOverrides:sawOverrides.length,catalystTags:catalysts.length,serviceTargets:serviceIds.length,materials:Object.keys(built.materials).length,guidePages:built.book.pages.length,jeiInfoEntries:built.jeiInfo.size},limitation:`Only static checks. No Minecraft launch/reload, machine processing, combat, world generation or save roundtrip performed for v${config.version}.`};
fs.writeFileSync(path.join(output,'静态检查结果.json'),JSON.stringify(result,null,2)+'\n');
console.log(JSON.stringify(result,null,2));
