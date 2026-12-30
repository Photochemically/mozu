'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path'),{createHash}=require('node:crypto');
const {execFileSync}=require('node:child_process');
const {archive}=require('../l13/audit-lib.cjs');
const {assemble}=require('./build.cjs');
const {release}=require('./asset-history.cjs');
const src=name=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange',name+'.java'),'utf8');
const current=release(57),prior=release(56);
const prefix='kubejs/data/expedition/';
const file=prefix+'expedition_exchange/discoveries.json';
const sites=JSON.parse(current.files.get(file).content).discoveries;
const rules=s=>JSON.parse(current.files.get(prefix+'advancements/traces/'+s.id+'.json').content);
const base=process.env.GRADLE_USER_HOME||path.resolve(__dirname,'../l13/gradle-cache');
const vanilla=archive(path.join(base,'caches/forge_gradle/minecraft_repo/versions/1.20.1/client.jar'));
assert.equal(vanilla.sha256,'56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f');

test('0.56 is exactly reproducible and the optional 15 new data files do not replace any loot or recipe',()=>{
  const {modules,version}=require('../../outputs/联动试用版-v0.56.0/模块清单.json');
  const rebuilt=assemble({version,guideVersion:'0.29.0',modules:Object.fromEntries(modules.map(m=>[m.id,true]))});
  const files=require('../../outputs/联动试用版-v0.56.0/文件清单.json').files;
  assert.equal(rebuilt.files.size,files.length);
  for(const r of files)assert.equal(createHash('sha256').update(rebuilt.files.get(r.path).content).digest('hex'),r.sha256,r.path);
  assert.deepEqual(release(57,{field_discoveries:false}).files,prior.files);
  const added=[...current.files.keys()].filter(k=>!prior.files.has(k));
  assert.equal(added.length,15);
  for(const key of added)assert(key===file || key.startsWith(prefix+'advancements/traces/'),key);
  for(const [path,resource] of prior.files)if(!path.endsWith('.js'))assert.deepEqual(current.files.get(path),resource,path);
  assert.deepEqual(current.items,prior.items);
  assert.deepEqual(current.recipes,prior.recipes);
  assert.deepEqual(current.book,prior.book);
});
test('JEI and power bonuses only appear for the enabled combinations',()=>{
  for(let mask=0;mask<8;mask++){
    const field_discoveries=!!(mask&1),field_finds=!!(mask&2),jei_information=!!(mask&4);
    const b=release(57,{field_discoveries,field_finds,jei_information,field_departure:false,field_logistics:false,
      field_journey:false,field_bestiary:false,field_guide:false,field_survey:false,field_rations:false});
    assert.equal(b.files.has(file),field_discoveries);
    assert.equal(b.jeiInfo.has('minecraft:brush'),field_discoveries&&jei_information);
    for(const mode of ['mine','dive','ruin','path']){
      const entry=b.jeiInfo.get('kubejs:expedition_powder_'+mode);
      assert.equal(!!entry,field_finds&&jei_information);
      if(entry)assert.equal(entry.lines.some(l=>l.includes('拾遗录')),field_discoveries);
    }
    assert.equal(b.files.get('kubejs/client_scripts/expedition_tooltips.js').content.includes('/mozu traces'),field_discoveries);
  }
});
function items(value,set=new Set()){
  if(value && typeof value==='object'){
    if(value.type==='minecraft:item')set.add(value.name);
    Object.values(value).forEach(child=>items(child,set));
  }
  return set;
}
test('every suggested object occurs in the corresponding pinned table family, including every vanilla sherd',()=>{
  const all=new Set(),patterns=new Set(),recovered=new Set();
  assert.equal(sites.length,14);
  for(const s of sites){
    const candidates=new Set();
    for(const [name,c] of Object.entries(rules(s).criteria)){
      assert.equal(c.trigger,'minecraft:player_generates_container_loot');
      assert.deepEqual(c.conditions.player,{location:{dimension:'minecraft:overworld'}});
      const table=c.conditions.loot_table;
      assert.match(table,/^minecraft:(archaeology|chests)\/[a-z_]+$/);
      assert.equal(table.split('/').at(-1),name);
      assert(!all.has(table),table);
      all.add(table);
      const data=JSON.parse(vanilla.read('data/minecraft/loot_tables/'+table.slice(10)+'.json').toString());
      items(data,candidates);
    }
    for(const item of candidates)if(item.endsWith('_pottery_sherd'))patterns.add(item);
    for(const item of s.items){
      assert(candidates.has(item),s.id+' '+item);
      assert(vanilla.read('assets/minecraft/models/item/'+item.slice(10)+'.json').length>0);
      if(item.endsWith('_pottery_sherd'))recovered.add(item);
    }
  }
  assert.equal(all.size,17);
  assert.equal([...all].filter(key=>key.includes(':archaeology/')).length,6);
  assert.equal(patterns.size,20);
  assert.deepEqual(recovered,patterns);
  assert(!all.has('minecraft:chests/ancient_city_ice_box'));
  assert(!all.has('minecraft:chests/jungle_temple_dispenser'));
});
test('advancements have no automatic award, recipe grants or inventory criteria',()=>{
  for(const s of sites){
    const a=rules(s);
    assert.deepEqual(Object.keys(a).sort(),['criteria','requirements']);
    assert.deepEqual(a.requirements,[Object.keys(a.criteria)]);
    for(const c of Object.values(a.criteria))assert.deepEqual(Object.keys(c.conditions).sort(),['loot_table','player']);
  }
  assert.equal(new Set(sites.map(s=>s.title)).size,14);
  assert.equal(new Set(sites.map(s=>s.note)).size,14);
});
test('Forge 47.4.10 fires leads before brushing finishes and before a loot container fills',()=>{
  const version='1.20.1-47.4.10_mapped_official_1.20.1';
  const mapped=path.join(base,'caches/forge_gradle/minecraft_user_repo/net/minecraftforge/forge',version,'forge-'+version+'.jar');
  const command=process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin','javap'):'javap';
  const bytes=execFileSync(command,['-classpath',mapped,'-p','-c',
      'net.minecraft.world.level.block.entity.BrushableBlockEntity',
      'net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity',
      'net.minecraft.advancements.critereon.LootTableTrigger',
      'net.minecraft.server.PlayerAdvancements'],{encoding:'utf8',maxBuffer:4*1024*1024});
  const [brush,chest,trigger,award]=bytes.split('Compiled from ').slice(1);
  assert.match(brush,/boolean brush\([\s\S]*Method unpackLootTable:[\s\S]*Method brushingCompleted:/);
  assert.match(brush,/CriteriaTriggers\.GENERATE_LOOT[\s\S]*LootTableTrigger.trigger:[\s\S]*LootTable.getRandomItems:/);
  assert.match(chest,/instanceof.*ServerPlayer[\s\S]*CriteriaTriggers\.GENERATE_LOOT[\s\S]*LootTableTrigger.trigger:[\s\S]*LootTable.fill:/);
  assert.match(trigger,/String loot_table/);
  assert.match(trigger,/String player_generates_container_loot/);
  assert.match(award,/AdvancementProgress.grantProgress:[\s\S]*ForgeEventFactory.onAdvancement/);
});
test('only explicit personal impressions and confirmed choices can write; no chunks, containers or server tick',()=>{
  const desk=src('DiscoveryDesk'),exchange=src('Exchange');
  assert.match(desk,/instanceof LootTableTrigger.TriggerInstance[\s\S]*\.matches\(ResourceLocation.parse\(table\)\)/);
  assert.match(desk,/if\(seen\(p,s\)\)leads.add\(s\);[\s\S]*\.copy\(before,leads,carried\(p\)\)/);
  assert.match(desk,/instanceof FakePlayer[\s\S]*isSpectator\(\)[\s\S]*containerMenu==p\.inventoryMenu/);
  assert.equal(desk.match(/if\(!eligible\(p\)\)/g).length,3);
  assert.equal(desk.match(/literal\("confirm"\)/g).length,2);
  assert.equal(desk.match(/ClickEvent.Action.SUGGEST_COMMAND/g).length,2);
  assert.doesNotMatch(desk,/getChunk|getBlockEntity|getLevel\(|shrink\(|\.give\(|\.drop\(|\.award\(|TickEvent|\.setItem\(/);
  const found=desk.indexOf('static void found('),read=desk.indexOf('static Journal read(');
  assert(found>=0 && read>found,'missing discovery notice or journal reader');
  assert.doesNotMatch(desk.slice(found,read),/deliver|put\(|\.copy\(/);
  assert.match(exchange,/Claims\.deliverTo/);
  assert.match(desk,/private static int collect[\s\S]*setHoverName[\s\S]*enchant\([\s\S]*return deliver\(p,r.node,"gear",j::qualifies,item\)/);
  for(const name of ['brush','fishing_rod','shears'])assert(vanilla.read('assets/minecraft/models/item/'+name+'.json').length>0);
});
test('existing signals retain precedence, private tool bonuses surface in all three readouts',()=>{
  const watch=src('FieldSurvey');
  assert.match(watch,/BestiaryWatch\.observe[\s\S]*DiscoveryDesk.enabled\(\)[\s\S]*Items.BRUSH[\s\S]*DiscoveryDesk.copy[\s\S]*FieldFind.of/);
  for(const cls of ['FieldSurvey','DepartureDesk','FindShelf'])assert.match(src(cls),/DiscoveryDesk.trained\(p,/);
  assert.match(watch,/FieldLens.sweep[\s\S]*hits\(\).isEmpty\(\)[\s\S]*stack.shrink\(1\)[\s\S]*JourneyLog.powder/);
});
