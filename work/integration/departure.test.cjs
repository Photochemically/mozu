'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const path=require('node:path'),fs=require('node:fs'),vm=require('node:vm');
const {createHash}=require('node:crypto');
const {archive}=require('../l13/audit-lib.cjs');
const {assemble}=require('./build.cjs');
const {release}=require('./asset-history.cjs');
const ledger='kubejs/data/expedition/expedition_exchange/departures.json';
const before=release(52),current=release(53);
const vanilla=archive(path.join(process.env.GRADLE_USER_HOME||path.resolve(__dirname,'../l13/gradle-cache'),
  'caches/forge_gradle/minecraft_repo/versions/1.20.1/client.jar'));
assert.equal(vanilla.sha256,'56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f');
const src=name=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange',name+'.java'),'utf8');
test('0.53 never redirects existing drops, recipes or item registration. Off restores 0.52',()=>{
  const {version,modules}=require('../../outputs/联动试用版-v0.52.0/模块清单.json');
  const old=assemble({version,guideVersion:'0.29.0',modules:Object.fromEntries(modules.map(m=>[m.id,true]))});
  const manifest=require('../../outputs/联动试用版-v0.52.0/文件清单.json').files;
  assert.equal(old.files.size,manifest.length);
  for(const row of manifest)
    assert.equal(createHash('sha256').update(old.files.get(row.path).content).digest('hex'),row.sha256,row.path);
  assert.deepEqual(release(53,{field_departure:false}).files,before.files);
  assert.deepEqual([...current.files.keys()].filter(k=>!before.files.has(k)),[ledger]);
  assert.deepEqual(current.items,before.items);
  assert.deepEqual(current.recipes,before.recipes);
  for(const [k,v] of before.files)if(!k.endsWith('.js'))assert.deepEqual(current.files.get(k),v,k);
  assert.equal(current.book.pages.length,99);
  assert.equal(current.book.pages.filter(p=>p.includes('/mozu trip')).length,1);
  assert(current.files.get('kubejs/server_scripts/expedition_guide.js').content.includes('expeditionGuideV0290'));
});
test('survey, food, powders, JEI and guide are independent. No new forced reward or tool',()=>{
  const alone=assemble({version:'0.53.0',modules:{field_departure:true}});
  assert.equal(alone.items.size,0);
  assert.deepEqual([...alone.files.keys()].sort(),['kubejs/client_scripts/expedition_tooltips.js',ledger]);
  const keys=['field_rations','field_finds','field_survey','jei_information','field_guide'];
  for(let mask=0;mask<32;mask++){
    const options=Object.fromEntries(keys.map((key,i)=>[key,!!(mask&(1<<i))]));
    const pack=release(53,options);
    assert.deepEqual(pack.files.get(ledger),alone.files.get(ledger));
    assert.equal(pack.jeiInfo.has('minecraft:torch'),options.jei_information);
    assert.equal(!!pack.book,options.field_guide);
    if(pack.book){
      assert(pack.book.pages.some(page=>page.includes('/mozu trip')));
      assert.equal(pack.book.pages.some(page=>page.includes('/mozu food')),options.field_rations);
    }
    assert.equal(pack.items.has('expedition_ration_dive'),options.field_rations);
    assert.equal(pack.items.has('expedition_powder_dive'),options.field_finds);
  }
});
test('generated client scripts keep existing field tips alongside the travel links',()=>{
  const tips=new Map(),jei=new Map();
  const add=dest=>(id,lines)=>{assert(!dest.has(id));dest.set(id,[...lines]);};
  vm.runInNewContext(current.files.get('kubejs/client_scripts/expedition_tooltips.js').content,
    {ItemEvents:{tooltip:run=>run({add:add(tips)})}});
  vm.runInNewContext(current.files.get('kubejs/client_scripts/expedition_jei.js').content,
    {JEIEvents:{information:run=>run({addItem:add(jei)})}});
  assert(tips.get('minecraft:spyglass').some(s=>s.includes('/mozu gear field')));
  for(const id of ['spyglass','torch','sea_lantern','compass']){
    for(const map of [tips,jei])assert(map.get('minecraft:'+id).some(s=>s.includes('/mozu trip')),id);
  }
  assert.equal(jei.size-before.jeiInfo.size,4);
  assert(jei.get('minecraft:sea_lantern').some(s=>s.includes('备用气罐')));
});

test('actual shaped light bills, not reversible costs or torch-equivalent estimates',()=>{
  const rules=src('DepartureLights');
  const mapping={S:'stick',F:['charcoal','coal'],I:'iron_nugget',T:'torch',G:'glowstone_dust',
    P:'prismarine_shard',C:'prismarine_crystals'};
  for(const [symbol,id] of Object.entries(mapping))if(symbol!=='F')
    assert(rules.includes("case '"+symbol+"' -> \""+id+"\""),id);
  const grids=[...rules.matchAll(/case ([A-Z_]+) -> new Grid\((\d+),(\d+),"([A-Z]+)"\)/g)];
  assert.equal(grids.length,4);
  for(const [,name,width,count,symbols] of grids){
    const id=name.toLowerCase(),r=JSON.parse(vanilla.read('data/minecraft/recipes/'+id+'.json'));
    assert.equal(r.type,'minecraft:crafting_shaped');
    assert.equal(r.result.item,'minecraft:'+id);
    assert.equal(r.result.count??1,+count);
    assert(r.pattern.every(s=>s.length===+width));
    const inputs=[...r.pattern.join('')].map(char=>[r.key[char]].flat().map(c=>c.item).sort());
    assert.deepEqual(inputs,[...symbols].map(c=>[mapping[c]].flat().map(id=>'minecraft:'+id)));
  }
  for(const id of ['torch','soul_torch','lantern','soul_lantern','sea_lantern','glowstone','shroomlight',
    'jack_o_lantern','ochre_froglight','verdant_froglight','pearlescent_froglight']){
    assert(vanilla.names.includes('assets/minecraft/models/item/'+id+'.json'),id);
    assert(rules.includes('"'+id+'"'),id);
  }
});
test('Forge replaces the literal torch stick with a wooden rod tag but we only budget accepted sticks',()=>{
  const cache=process.env.GRADLE_USER_HOME||path.resolve(__dirname,'../l13/gradle-cache');
  const version='1.20.1-47.4.10_mapped_official_1.20.1';
  const forge=archive(path.join(cache,'caches/forge_gradle/minecraft_user_repo/net/minecraftforge/forge',
    version,'forge-'+version+'.jar'));
  const torch=JSON.parse(forge.read('data/minecraft/recipes/torch.json'));
  assert.deepEqual(torch.key[torch.pattern[1]],{tag:'forge:rods/wooden'});
  assert.deepEqual(torch.key[torch.pattern[0]].map(i=>i.item).sort(),['minecraft:charcoal','minecraft:coal']);
  assert.deepEqual(torch.result,{count:4,item:'minecraft:torch'});
  const code=src('DepartureLights');
  assert(code.includes("c=='S' && woodenRod(cell.toJson())"));
  assert(code.includes('!cell.test(stick)'));
  assert(code.includes('raw.getOrDefault(MC+"stick",0)'));
});
test('departure report has no tick handler, player storage, output roll or inventory writes',()=>{
  for(const type of ['Departure','DepartureDesk','DepartureBag','DepartureLights']){
    const code=src(type);
    assert.doesNotMatch(code,/SubscribeEvent|\.shrink\(|\.setItem\(|\.setCount\(|\.addEffect\(|\.consumeAir\(|getOrCreateTag|\.assemble\(|getPersistentData|\.rollResults\(/);
  }
  const bag=src('DepartureBag');
  assert(bag.includes('p.getInventory().items,p.getInventory().offhand'));
  assert(bag.includes('s.is(Items.POTION)'));
  assert(!bag.includes('SPLASH_POTION'));
  assert(bag.includes('FieldSurvey.compass(s)'));
  const pressure=src('FieldSupplies');
  assert(pressure.includes('BacktankUtil.getAir(copy)'));
  assert(!pressure.includes('getCosmeticStacks'));
  assert(!pressure.includes('consumeAir('));
});
