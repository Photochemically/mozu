const fs = require('node:fs');
const path = require('node:path');
const crypto = require('node:crypto');
const defaults = require('./config.json');

function assemble(config = defaults) {
  if (!/^\d+\.\d+\.\d+$/.test(config.version)) throw Error('Invalid package version');
  const modules = [];
  for (const [id, enabled] of Object.entries(config.modules)) {
    if (!/^[a-z_]+$/.test(id) || typeof enabled !== 'boolean') throw Error(`Invalid module flag: ${id}`);
    if (!enabled) continue;
    const mod = JSON.parse(fs.readFileSync(path.join(__dirname,'modules',id+'.json'),'utf8'));
    if (mod.id !== id) throw Error(`Module name mismatch: ${id}`);
    require('./base-workshop.cjs').expand(mod);
    require('./stead-workshop.cjs').expand(mod);
    if(id==='field_start' && !(config.modules.field_path && config.modules.progression))delete mod.resources;
    if(id==='field_rations')require('./field-rations.cjs').expand(mod);
    if(id==='field_finds')require('./field-finds.cjs').expand(mod);
    if(id==='field_outlook' && !(config.modules.field_departure && config.modules.field_goals &&
      (config.modules.field_discoveries || config.modules.field_bestiary || config.modules.limbo_trial))){
      delete mod.jeiInfo;
      delete mod.tooltips;
    }
    if(id==='field_notes' && !(config.modules.field_departure && config.modules.field_journey &&
      (config.modules.field_discoveries || config.modules.field_bestiary || config.modules.limbo_trial))){
      delete mod.jeiInfo;
      delete mod.tooltips;
    }
    if(id==='field_coordination' && !(config.modules.field_departure && config.modules.field_logistics)){
      delete mod.jeiInfo;
      delete mod.tooltips;
    }
    if(id==='field_goals' && !(config.modules.field_departure && (config.modules.field_discoveries || config.modules.field_bestiary || config.modules.limbo_trial))){
      delete mod.jeiInfo;
      delete mod.tooltips;
    }
    if(id==='field_haul' && (!config.modules.field_journey || !config.modules.field_departure)){
      delete mod.jeiInfo;
      delete mod.tooltips;
    }
    if(id==='field_orchard' && !(config.modules.orchard_processing && config.modules.field_market && config.modules.field_care && config.modules.field_brewing)){
      delete mod.resources;
      delete mod.jeiInfo;
    }
    if(id==='field_coast' && !(config.modules.field_rations && config.modules.field_departure && config.modules.field_market && config.modules.field_care && config.modules.field_brewing)){
      delete mod.resources;
      delete mod.recipes;
      delete mod.jeiInfo;
    }
    if(id==='field_market' && (!config.modules.field_brewing || !config.modules.field_care)){
      delete mod.resources;
      delete mod.jeiInfo;
    }
    if(id==='scriptorium')require('./scriptorium.cjs').expand(mod);
    if(id==='batch_lists' && (!config.modules.task_lists || !config.modules.base_depot || !config.modules.station_demand)){
      delete mod.jeiInfo;
      delete mod.tooltips;
    }
    if(id==='task_lists' && (!config.modules.base_depot || !config.modules.station_demand)){
      delete mod.jeiInfo;
      delete mod.tooltips;
    }
    if(id==='station_demand' && !config.modules.base_depot){
      delete mod.jeiInfo;
      delete mod.tooltips;
    }
    if(id==='field_journey' && !config.modules.field_departure){
      delete mod.jeiInfo;
      delete mod.tooltips;
    }
    modules.push(mod);
  }
  require('./field-path.cjs').expand(modules);
  for (const mod of modules) for (const dep of mod.dependsOn) {
    if (!modules.some(m => m.id === dep)) throw Error(`${mod.id} requires enabled module ${dep}`);
  }
  // Recipes and material modules can be turned off independently of the specialty component.
  const specialties=modules.find(m=>m.id==='gear_specialties');
  if(specialties) {
    const materials=Object.assign({},...modules.map(m=>m.materials));
    const table=specialties.resources['kubejs/data/expedition/expedition_exchange/weaves.json'];
    table.rules=table.rules.filter(row=>row.parts.every(token=>{
      const [slot,id]=token.split('/');
      return materials[id]?.stats?.[slot];
    }));
  }
  const files = new Map();
  function write(rel, content, owners) {
    if (!rel.startsWith('kubejs/') || rel.includes('..') || rel.includes('\\')) throw Error(`Unsafe output path: ${rel}`);
    if (files.has(rel)) throw Error(`Two modules write the same path: ${rel}`);
    files.set(rel,{content:Buffer.isBuffer(content) || typeof content === 'string' ? content : JSON.stringify(content,null,2)+'\n',modules:owners});
  }
  const items = new Map(), tooltips = new Map(), languages = {}, languageOwners = {};
  const recipes = {}, materials = {}, jeiInfo = new Map();
  // Each production module owns its own notes, the existing JEI switch gates all of them.
  const privateGoals=modules.find(m=>m.id==='quiet_progress')?.privateGoals;
  const includeJei = modules.some(m => m.id === 'jei_information');
  for (const mod of modules) {
    for (const entry of mod.items || []) {
      if (!/^expedition_[a-z0-9_]+$/.test(entry.id) || items.has(entry.id)) throw Error(`Invalid or duplicate item: ${entry.id}`);
      items.set(entry.id,{...entry,module:mod.id});
    }
    for (const [id, data] of Object.entries(mod.recipes || {})) {
      write(`kubejs/data/expedition/recipes/${id}.json`,data,[mod.id]); recipes[id]=data;
    }
    for (const [id, data] of Object.entries(mod.materials || {})) {
      write(`kubejs/data/expedition/silentgear_materials/${id}.json`,data,[mod.id]); materials[id]=data;
    }
    for (const [rel, data] of Object.entries(mod.resources || {})) {
      const quiet=privateGoals?.[mod.id];
      const privateGoal=quiet?.some(key=>rel==='kubejs/data/expedition/advancements/progression/'+key+'.json');
      if (require('./adventure.cjs').active(config) && (privateGoal || mod.id==='field_path' && rel.startsWith('kubejs/data/expedition/advancements/progression/')))
        data.display.show_toast=false;
      write(rel,data,privateGoal?[mod.id,'quiet_progress']:[mod.id]);
    }
    for (const [rel, source] of Object.entries(mod.binaryResources || {})) {
      if (!/^assets\/[a-z0-9_\/-]+\.png$/.test(source) || source.includes('..')) throw Error(`Unsafe texture source: ${source}`);
      const bytes = fs.readFileSync(path.join(__dirname,source));
      if (!bytes.subarray(0,8).equals(Buffer.from([137,80,78,71,13,10,26,10]))) throw Error(`Invalid PNG: ${source}`);
      if (!/^kubejs\/assets\/[a-z0-9_]+\/textures\/item\/[a-z0-9_]+\.png$/.test(rel)) throw Error(`Invalid texture target: ${rel}`);
      write(rel,bytes,[mod.id]);
    }
    for (const [id, lines] of Object.entries(mod.tooltips || {})) {
      if (!tooltips.has(id)) tooltips.set(id,{lines:[],modules:[]});
      tooltips.get(id).lines.push(...lines); tooltips.get(id).modules.push(mod.id);
    }
    for (const [id, lines] of Object.entries(includeJei ? mod.jeiInfo || {} : {})) {
      if (!/^[a-z0-9_]+:[a-z0-9_]+$/.test(id)) throw Error(`Invalid JEI info item id: ${id}`);
      if (jeiInfo.has(id)) throw Error(`Duplicate JEI info entry: ${id}`);
      if (!Array.isArray(lines) || !lines.length || lines.some(l => typeof l !== 'string' || !l.length)) throw Error(`Invalid JEI info lines for ${id}`);
      jeiInfo.set(id,{lines,module:mod.id});
    }
    for (const [locale, texts] of Object.entries(mod.lang || {})) {
      languages[locale] ||= {}; languageOwners[locale] ||= [];
      for (const [key, value] of Object.entries(texts)) {
        if (Object.hasOwn(languages[locale], key)) throw Error(`Duplicate translation: ${key}`);
        languages[locale][key] = value;
      }
      languageOwners[locale].push(mod.id);
    }
  }
  // Keep the bill tied to the same data that the server loads. Never register an item twice.
  const shop=modules.find(m=>m.id==='workshop_demand');
  if(includeJei && shop) {
    const names={engineer:'结构工程师',machinist:'机械师',electrician:'电工',outfitter:'皮肤商',gunsmith:'军火商'};
    const supports={cobblestone:'圆石',glass:'玻璃',oak_planks:'橡木木板',coal:'煤炭',redstone:'红石粉',string:'线',leather:'皮革'};
    // Show one self-supplied route per lot. Keep all price/count data in the catalogue.
    function preparation(goods,support){
      const n=goods.count;
      switch(goods.item) {
      case 'create:andesite_casing': return '一单可用 '+n+' 根去皮原木和 '+n+' 份安山合金制作。';
      case 'create:large_cogwheel': return '做一单用 '+n+' 根传动杆和 '+2*n+' 块木板，另留交货用橡木板。';
      case 'immersiveengineering:hemp_fiber': return '线也用纤维搓时，基础价一单共备 '+(n+support.count*3)+' 根纤维。';
      case 'immersiveengineering:component_iron': return '工程蓝图做一单需 '+2*n+' 张铁板和 '+n+' 枚铜锭。用自己的板更省。';
      case 'create:electron_tube': return '自备 '+n+' 张铁板和 '+n+' 份磨制玫瑰石英即可做一单。两样都按原价代工，费用超过回款。';
      case 'create:whisk': return '用现成铁板更省。每单用 '+5*n+' 张铁板和 '+2*n+' 份安山合金。';
      case 'create:brass_hand': return '每单用 '+4*n+' 张黄铜板和 '+n+' 份安山合金。优先用自己的黄铜。';
      case 'immersiveengineering:plate_copper': return recipes.press_scrap_copper?'现成铜粒直接压板。每单用 '+9*n+' 粒，不建议买线圈拆料。':null;
      case 'immersiveengineering:plate_iron': return recipes.press_scrap_iron?'直接压板每单用 '+9*n+' 颗铁粒，省去代工费。':null;
      default:return null;
      }
    }
    const demand=shop.resources['kubejs/data/expedition/expedition_exchange/demand.json'].demand;
    for(const {job,level,goods,support,emeralds} of demand) {
      const note=jeiInfo.get(goods.item);
      if(!note)continue; // an optional manufacturing note was switched off
      const other=supports[support.item.replace(/^minecraft:/,'')];
      if(!names[job] || !other || !support.item.startsWith('minecraft:'))throw Error('Unknown buyer or supply '+job);
      note.lines=[...note.lines,`职业房 · ${level}级${names[job]}收购。按基础价，${support.count} 份${other} + 本品 ×${goods.count} 换 ${emeralds} 颗绿宝石。`];
      const tip=preparation(goods,support);
      if(tip)note.lines.push(tip);
    }
  }
  if (modules.some(m=>m.id==='field_discoveries')) {
    for(const [mode,volume] of Object.entries({mine:'拓齐二十陶纹',dive:'沉潮卷拓印两处',ruin:'沙下卷拓印两处',path:'旧址卷拓印两处'})){
      const note=jeiInfo.get('kubejs:expedition_powder_'+mode);
      if(note)note.lines=[...note.lines,'拾遗录 · '+volume+'后上限再加一处。/mozu traces'];
    }
  }
  function checkCustomReferences(value) {
    if (typeof value === 'string' && /^kubejs:[a-z0-9_]+$/.test(value) && !items.has(value.slice(7))) throw Error(`Missing custom item definition: ${value}`);
    if (value && typeof value === 'object') for (const [key, child] of Object.entries(value)) { checkCustomReferences(key); checkCustomReferences(child); }
  }
  for (const mod of modules) checkCustomReferences(mod);
  const header = `// Expedition integration ${config.version}. Generated from work/integration/modules.\n`;
  if (items.size) write('kubejs/startup_scripts/expedition_items.js', header+
    "StartupEvents.registry('item', event => {\n"+
    [...items.values()].map(i=>`  event.create(${JSON.stringify(i.id)}).displayName(${JSON.stringify(i.name)}).texture(${JSON.stringify(i.texture)})${require('./field-rations.cjs').startup(i)}${require('./field-finds.cjs').startup(i)};`).join('\n')+'\n});\n',
    [...new Set([...items.values()].map(i=>i.module))]);
  if (tooltips.size) write('kubejs/client_scripts/expedition_tooltips.js',header+
    'ItemEvents.tooltip(event => {\n'+[...tooltips].map(([id,v])=>`  event.add(${JSON.stringify(id)}, ${JSON.stringify(v.lines)});`).join('\n')+'\n});\n',
    [...new Set([...tooltips.values()].flatMap(v=>v.modules))]);
  // ScriptFileInfo skips this file without JEI. Guard the global as well if event registration is unavailable.
  if (jeiInfo.size) write('kubejs/client_scripts/expedition_jei.js','// requires: jei\n'+header+
    "if (typeof JEIEvents !== 'undefined') {\n  JEIEvents.information(event => {\n"+
    [...jeiInfo].map(([id,v])=>`    event.addItem(${JSON.stringify(id)}, ${JSON.stringify(v.lines)});`).join('\n')+'\n  });\n}\n',
    [...new Set([...jeiInfo.values()].map(v=>v.module))]);
  for (const [locale, texts] of Object.entries(languages)) write(`kubejs/assets/expedition/lang/${locale}.json`,texts,languageOwners[locale]);
  const guideModule = modules.find(m => m.guide);
  let book = null;
  if (guideModule) {
    if(modules.some(m=>m.id==='field_rations')){
      guideModule.guidePages=guideModule.guidePages.map(page=>page.startsWith('初次进入\n')
        ?page.replace('带上食物与光源，记好基地坐标。','带上光源，记好坐标。/mozu food 查行粮和备料。'):page);
    }
    if(modules.some(m=>m.id==='field_departure')){
      guideModule.guidePages=guideModule.guidePages.map(page=>page.startsWith('初次进入\n')
        ?page.replace('有远征交易组件时，输入 /mozu，看下一步、领奖励或按背包查报价。','/mozu 看任务与报价。\n/mozu trip 按目的地查缺什么。'):page);
    }
    if(modules.some(m=>m.id==='field_departure') && modules.some(m=>m.id==='field_logistics')){
      guideModule.guidePages=guideModule.guidePages.map(page=>page.replace('/mozu trip 按目的地查缺什么。','/mozu trip 查缺口、排产或组队。'));
    }
    if(modules.some(m=>m.id==='field_journey') && modules.some(m=>m.id==='field_departure')){
      guideModule.guidePages=guideModule.guidePages.map(page=>page.replace(/\/mozu trip [^。]+。/,'/mozu trip 备料、记行程和补货。'));
    }
    if(modules.some(m=>m.id==='field_bestiary')){
      guideModule.guidePages=guideModule.guidePages.map(page=>page.startsWith('初次进入\n')
        ?page.replace('配方只看材料和工艺。','/mozu notes 异闻录'):page);
    }
    if(config.modules.field_path && config.modules.progression){
      const intro=['初次进入','带光源，记好基地坐标。','/mozu 看下一步。','/mozu path 生活手记','/mozu menu 全部工具'];
      if(config.modules.field_rations)intro.push('/mozu food 查行粮和备料。');
      if(config.modules.field_departure)intro.push('/mozu trip 备料、记行程和补货。');
      if(config.modules.field_bestiary)intro.push('/mozu notes 异闻录');
      guideModule.guidePages=guideModule.guidePages.map(page=>page.startsWith('初次进入\n')?intro.join('\n'):page);
    }
    if(config.modules.field_start && config.modules.field_path && config.modules.progression)
      require('./field-path.cjs').opening(guideModule);
    if(require('./adventure.cjs').active(config)){
      guideModule.guidePages=guideModule.guidePages.map(page=>page.startsWith('初次进入\n')
        ?page.replace('/mozu 看下一步。','/mozu boss 世界变化').replace('/mozu menu 全部工具','/mozu tools 工具'):page);
      guideModule.guide.closing='补领指南\n\n书和铜锭能抄出六页笔记。再加一张纸，可抄录本册。\n\n/mozu tools 可查所有旧工具。旧书仍保留原文。';
    }
    const pages = require('./guide.cjs').pages(guideModule.guide,modules,config.version);
    book = {title:guideModule.guide.title,author:guideModule.guide.author,generation:0,pages};
    const guideVersion = config.guideVersion || config.version;
    if (!/^\d+\.\d+\.\d+$/.test(guideVersion)) throw Error('Invalid guide version');
    const flag = 'expeditionGuideV'+guideVersion.replaceAll('.','');
    const notes=require('./adventure.cjs');
    write('kubejs/server_scripts/expedition_guide.js', notes.active(config)?header+notes.script(book,config.modules.field_rations,config.version,config.modules.limbo_trial):header+
      `const expeditionGuideData = ${JSON.stringify(book,null,2)};\n`+
      "ServerEvents.recipes(event => {\n  event.shapeless(Item.of('minecraft:written_book', expeditionGuideData), ['minecraft:book', 'minecraft:copper_ingot']).id('expedition:field_guide');\n});\n"+
      `PlayerEvents.loggedIn(event => {\n  if (!event.player.persistentData.${flag}) {\n    event.player.give(Item.of('minecraft:written_book', expeditionGuideData));\n    event.player.persistentData.${flag} = true;\n  }\n});\n`,
      modules.filter(m => m.guide || m.guidePages?.length || (m.id==='field_start' && m.resources)).map(m=>m.id));
  }
  return {files,modules,items,recipes,materials,book,jeiInfo};
}

function build(config = defaults) {
  const built = assemble(config);
  const output = path.resolve(__dirname,`../../outputs/联动试用版-v${config.version}`);
  const root = path.join(output,'安装内容');
  // Refuse stale payloads instead of silently shipping files from disabled modules.
  if (fs.existsSync(root)) {
    const walk = dir => fs.readdirSync(dir,{withFileTypes:true}).flatMap(e => e.isDirectory()?walk(path.join(dir,e.name)):[path.join(dir,e.name)]);
    for (const file of walk(root)) {
      const rel = path.relative(root,file).replaceAll('\\','/');
      if (!built.files.has(rel)) throw Error(`Stale payload file; use a fresh version/output: ${rel}`);
    }
  }
  const files = [];
  for (const [rel, entry] of [...built.files].sort(([a],[b])=>a.localeCompare(b))) {
    const target = path.join(root,rel);
    fs.mkdirSync(path.dirname(target),{recursive:true}); fs.writeFileSync(target,entry.content);
    files.push({path:rel,sha256:crypto.createHash('sha256').update(entry.content).digest('hex'),modules:entry.modules});
  }
  fs.writeFileSync(path.join(output,'文件清单.json'),JSON.stringify({version:config.version,files},null,2)+'\n');
  fs.writeFileSync(path.join(output,'模块清单.json'),JSON.stringify({version:config.version,switches:'build-time only; changing source config requires rebuilding and upgrading the complete package',modules:built.modules.map(({id,title,requires,dependsOn})=>({id,title,requires:['kubejs',...requires],dependsOn}))},null,2)+'\n');
  const result = {version:config.version,files:files.length,modules:built.modules.length,recipeJsons:Object.keys(built.recipes).length,materials:Object.keys(built.materials).length,customItems:built.items.size,guidePages:built.book?.pages.length || 0};
  console.log(JSON.stringify(result));
  return {...built,output,root};
}
module.exports = {assemble,build};
if (require.main === module) build(process.argv[2] ? JSON.parse(fs.readFileSync(path.resolve(process.argv[2]),'utf8')) : defaults);
