'use strict';
const {test}=require('node:test');
const assert=require('node:assert/strict'),path=require('node:path'),fs=require('node:fs');
const {createHash}=require('node:crypto');
const {assemble}=require('./build.cjs'),cfg=require('./config.json');
const {archive}=require('../l13/audit-lib.cjs');
const {limboPath}=require('./relic-forging.cjs');
const pack=assemble();
test('folio scale comparison keeps both actors on the same floor and on their own side at all headings',()=>{
  const page=fs.readFileSync(path.join(__dirname,'assets/limbo-gallery.html'),'utf8');
  const body=page.match(/function twins\(parts,angle\)\{[\s\S]*?\n\}/)[0];
  const pair=require('node:vm').runInNewContext('('+body+')');
  const part=Object.freeze([0xffabcd,2,10,-4,4,1,2,3,0,4,6,3,2]);
  for(let i=0;i<360;i++){
    const theta=i*Math.PI/180,s=Math.sin(theta),c=Math.cos(theta);
    const [old,current]=pair([part],theta);
    assert.equal(old[0],current[0]);
    for(let j=2;j<13;j++)if(j!==3)assert.equal(2*old[j],current[j]);
    for(const [p,scale,side]of [[old,.5,-26],[current,1,13]]){
      const x=p[1]-scale*part[1],z=p[3]-scale*part[3];
      assert(Math.abs(x*c+z*s-side)<1e-8);
      assert(Math.abs(-x*s+z*c)<1e-8);
    }
  }
});

test('0.33 keeps the 0.32 data and guide entitlement unchanged',()=>{
  assert.equal(cfg.guideVersion,'0.29.0');
  const historical=require('./asset-history.cjs').release(33);
  const old=require('../../outputs/联动试用版-v0.32.0/文件清单.json').files;
  assert.deepEqual(old.map(v=>v.path).sort(),[...historical.files.keys()].sort());
  const drift=old.filter(row=>!row.path.endsWith('.js')&&
    createHash('sha256').update(historical.files.get(row.path).content).digest('hex')!==row.sha256);
  assert.deepEqual(drift.map(r=>r.path),[]);
  const updated=JSON.parse(pack.files.get(limboPath).content);
  assert.deepEqual([updated.schema,updated.drift,updated.sites,updated.shore,updated.ecology,updated.hazards],[6,'crystals','archive','echoes','folio','tide']);
  for(const suit of [false,true]) for(const gear of [false,true]){
    const sample=assemble({...cfg,modules:{...cfg.modules,armor_sets:suit,gear_specialties:gear}});
    assert.deepEqual(JSON.parse(sample.files.get(limboPath).content),updated);
  }
  const disabled=assemble({...cfg,modules:{...cfg.modules,limbo_trial:false}});
  assert.deepEqual([...pack.files.keys()].filter(k=>!disabled.files.has(k)),[limboPath]);
  assert(!disabled.files.has(limboPath));
  assert(!Object.keys(pack.recipes).some(k=>k.includes('limbo_folio')));
});
test('pinned Dimensional Doors still owns Limbo, the fixed clock and the native spawning pool',()=>{
  const pin=require('../mod-audit/manifest.json').find(p=>/^dimdoors/i.test(p.file));
  const dd=archive(path.join(process.env.MOZU_MODS_DIR,pin.file));
  assert.equal(dd.sha256,pin.sha256.toLowerCase());
  const json=p=>JSON.parse(dd.read('data/dimdoors/'+p+'/limbo.json'));
  assert.equal(json('dimension').type,'dimdoors:limbo');
  assert.deepEqual(json('dimension').generator.biome_source,{type:'minecraft:fixed',biome:'dimdoors:limbo'});
  assert.equal(json('dimension_type').fixed_time,6000);
  assert.deepEqual(json('worldgen/biome').spawners.monster,[{type:'dimdoors:monolith',weight:100,minCount:1,maxCount:10}]);
  for(const key of pack.files.keys())assert(!key.startsWith('kubejs/data/dimdoors/'),key);
});
test('bound personal projections have no world spawn, block, chunk load or movement hook',()=>{
  const dir=path.resolve(__dirname,'exchange/src/main/java/dev/expedition/exchange');
  for(const name of ['LimboTrial','LimboField','LimboSurvey','LimboImages','LimboTide','LimboWeather','LimboDuel','LimboScene','LimboShore','LimboTrail','LimboGuard','LimboCover','LimboArchive','LimboRiddle','LimboBackdrop','LimboExcursion','LimboActs','LimboReserve','LimboCurrent','LimboDrift','LimboFinale','LimboInk','LimboRole','LimboLights','LimboHorizon','client/LimboScenery','LimboEffect','client/LimboMotion','client/LimboRenderer','client/LimboShapes']){
    const code=fs.readFileSync(path.join(dir,name+'.java'),'utf8');
    assert(!/\b(addFreshEntity|addWithUUID|getChunk|getBlockState|setBlock|setBlockAndUpdate|changeDimension|teleportTo|setGameMode|setDeltaMovement|forceChunk|setForced|setHealth)\s*\(/.test(code),name);
  }
  const field=fs.readFileSync(path.join(dir,'LimboField.java'),'utf8');
  assert.match(field,/server\.getLevel\(DIM\)/);
  assert.match(field,/level\.players\(\)/);
  assert.match(field,/putInt\("generation",2\)/);
  assert.match(field,/Exchange\.deliver\(p,BOOK/);
  assert.doesNotMatch(field,/\.shrink\(|\.drop\(/);
});
test('DD targeting preserves the original predicate and checks only the current valid seat',()=>{
  const read=name=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange',name+'.java'),'utf8');
  const mix=read('mixin/MonolithTrialMixin'),trial=read('LimboTrial');
  assert.match(mix,/@Pseudo\s+@Mixin\(targets="org\.dimdev\.dimdoors\.entity\.ai\.MonolithAggroGoal"/);
  assert.equal((mix.match(/LimboTrial\.gazeTargets\(original\)/g)||[]).length,2);
  assert.match(trial,/original\.and\(entity->!guardedFromGaze\(entity\)\)/);
  const guard=trial.slice(trial.indexOf('public static boolean guardedFromGaze'),trial.indexOf('private static Pose pose'));
  for(const expr of ['instanceof ServerPlayer','!enabled','active==null','!active.verdict',
    'active.fight.sheltered(p.getUUID(),p.getX(),p.getY(),p.getZ())','dimension().equals(LimboField.DIM)',
    '!p.isSleeping() && eligible(p)','instanceof FakePlayer','GameType.SURVIVAL','getPlayer(p.getUUID())==p'])
    assert.ok(guard.includes(expr),expr);
  assert.doesNotMatch(guard+mix,/setAggro|awardStat|teleportTo|discard\(|getEntities\(|getChunk\(/);
  assert.match(trial,/active\.verdict=false;/);
});
test('shield receipts use live Forge blocking, finish both sides of cover before damage and clear on exit',()=>{
  const scene=fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange/LimboScene.java'),'utf8');
  assert.match(scene,/boolean blocking=LimboDuel\.attacks\(cue\) && p\.isBlocking\(\);\s*var result=edge\.step\(cue,pose,p\.getYRot\(\),swing\(p\),blocking,offset\)/);
  assert.match(scene,/getUseItem\(\)\.canPerformAction\(ToolActions\.SHIELD_BLOCK\)/);
  assert.match(scene,/cover\.pair\(cue\.round\(\),live\)[\s\S]*LimboCover\.report[\s\S]*feedback\.put[\s\S]*for\(var p:wounds\)if\(fight\.has\(p\.getUUID\(\)\)\)LimboWeather\.wound/);
  assert.match(scene,/void remove\(UUID id\).*feedback\.remove\(id\)/);
});
test('automatic departures and victories leave the scene visible and retain all reward actions',()=>{
  const read=name=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange',name+'.java'),'utf8');
  const field=read('LimboField'),trial=read('LimboTrial');
  const observe=field.slice(field.indexOf('private static void observe('),field.indexOf('if(o.kind==Kind.GUEST && o.phase()!=before)'));
  assert.doesNotMatch(observe,/\binfo\(p\)/);
  assert.match(observe,/LimboImages\.depart[\s\S]+bookOffer\(p,mask,result\)[\s\S]+action\("详情","limbo"\)/);
  assert.match(field,/if\(!complete\(mask\)\)return;[\s\S]*?Claims\.Status\.READY\)line\.append\(action\("领取图鉴","limbo book"\)\)/);
  assert.match(field,/bookOffer\(p,mask,line\)/);
  assert.match(trial,/if\(!rules\)LimboField.info\(p\)/);
  assert.match(trial,/if\(win\(.*\)\)\{\s*WorldEvents\.victory\(p\.server,WorldChapter\.Mark\.NAME\);\s*say\(p,"[^"]+"\);\s*EchoStory\.won\(p\);\s*offerPrize\(p,true\);\s*\}\s*else fail/);
  const reader=field.slice(field.indexOf('static int readPage('),field.indexOf('private static java.util.List<Component> chapters('));
  assert.ok(reader.includes('!complete(marks(p))') && reader.includes('number>pages.size()'));
  assert.doesNotMatch(reader,/deliver\(|claim\(|ledger\(|\.put\(|\.setItem\(/);
  assert.match(field,/for\(var page:chapters\(\)\)pages.add/);
  assert.match(trial,/literal\("read"\).*LimboField\.readPage/);
  assert.match(trial,/case WON -> offerPrize\(p,false\)/);
  for(const cmd of ['limbo claim mechanisms','limbo claim steel'])assert.equal(trial.split('"'+cmd+'"').length,2);
  assert.match(trial,/current\.teleportsAtJoin\.put\(p\.getUUID\(\),teleports\(p\)\)/);
  assert.match(trial,/case OUT -> say\(p,departure\(/);
  assert.doesNotMatch(trial,/awardStat|resetStat/);
});
test('every named figure has a local turntable, with no reliance on the display font',()=>{
  const {catalog,views}=require('./assets/limbo-gallery.cjs');
  const names=catalog(fs.readFileSync(path.join(__dirname,'LIMBO_NAMES.md'),'utf8'));
  const ids=names.filter(n=>n.id.startsWith('A')||['B1','B2','B3','B4','C6','D1','D2','D3','E1','E2','E3','E7'].includes(n.id)).map(n=>n.id);
  assert.deepEqual(ids,Object.keys(views));
  for(const key of Object.values(views).flatMap(x=>Object.values(x)))assert.match(key,/^[A-Z_]+[0-3]$/);
  assert.deepEqual(names.map(n=>n.section[0]).filter((x,i,a)=>a.indexOf(x)===i),[...'ABCDEF']);
  const page=fs.readFileSync(path.join(__dirname,'assets/limbo-gallery.html'),'utf8');
  assert(!/<script[^>]+src=|https?:|innerHTML|localStorage|fetch\(/i.test(page));
});
test('every naming row links to its own story and descriptions agree with the preview',()=>{
  const {catalog}=require('./assets/limbo-gallery.cjs');
  const source=fs.readFileSync(path.join(__dirname,'LIMBO_NAMES.md'),'utf8');
  const names=catalog(source);
  const notes=require('./assets/limbo-gallery.cjs').folio(names);
  assert.equal(Object.keys(notes).length,12);
  assert.match(notes.E4,/^末页\n\n/);
  assert.match(notes.A3,/我只下去一只脚/);
  const ids=[7,4,6,7,9,10].flatMap((n,g)=>Array.from({length:n},(_,i)=>'ABCDEF'[g]+(i+1)));
  assert.deepEqual(names.map(n=>n.id),ids);
  const files=path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange');
  const text=fs.readdirSync(files).filter(f=>/^Limbo.*\.java$/.test(f)).map(f=>fs.readFileSync(path.join(files,f),'utf8')).join('\n');
  const changes=[...source.split('<a id="names-old"></a>')[1].matchAll(/^\|([A-F]\d+)\|([^|]+)\|([^|]+)\|$/gm)];
  assert.equal(new Set(changes.map(r=>r[1])).size,27);
  for(const [,id,before,after]of changes){
    const label=after.replace('（简称）','');
    assert.ok(names.find(n=>n.id===id).name.startsWith(label),id);
    assert.ok(text.includes(label) && !text.includes(before),id+' old or missing display text');
  }
  for(const n of names){
    assert(n.story.length>=2 && n.story.join('').length>=75,n.id);
    assert(!n.story.some(s=>s.startsWith('|')||s.includes('<')),n.id);
    for(const token of n.story.join('').matchAll(/[A-F]\d+/g))assert(ids.includes(token[0]));
  }
  assert.throws(()=>catalog(source.replace(/^### A7 · .+$/m,'### A7 · A')));
  assert.throws(()=>catalog(source.replace('id="entry-d7"','id="entry-f7"')));
});
test('the preview resolves depth on either side, independent of drawing order',()=>{
  const {paint}=require('./assets/limbo-turntable.cjs');
  const front=[0xff0000,0,0,2,1,0,0,0,1,0,0,0,1],back=[0x0000ff,0,0,-2,...front.slice(4)];
  for(const parts of [[front,back],[back,front]]){
    const pix=new Uint8ClampedArray(32*32*4),depth=new Float32Array(32*32);
    const sample=(16*32+16)*4;
    paint(pix,depth,32,32,parts,0,0,0,8);
    assert(pix[sample]>pix[sample+2]);
    paint(pix,depth,32,32,parts,Math.PI,0,0,8);
    assert(pix[sample]<pix[sample+2]);
  }
});
test('all eight types of scenery resolve against the locked client block states and models',()=>{
  const client=archive(process.env.MOZU_MC_JAR||path.resolve(__dirname,'../l13/gradle-cache/caches/forge_gradle/minecraft_repo/versions/1.20.1/client.jar'));
  assert(client.read('assets/minecraft/textures/block/white_concrete.png').length);
  assert.equal(client.sha256,'56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f');
  const file=path.resolve(__dirname,'exchange/src/main/java/dev/expedition/exchange/LimboBackdrop.java');
  const names=new Set([...fs.readFileSync(file,'utf8').matchAll(/(?:\b[A-Z]+=|new Piece\()"([a-z_]+)"/g)]
    .map(m=>m[1]));
  assert.equal(names.size,8);
  for(const name of names){
    const data=JSON.parse(client.read('assets/minecraft/blockstates/'+name+'.json'));
    const models=new Set();
    JSON.stringify(data,(key,value)=>{if(key==='model')models.add(value);return value;});
    assert(models.size,name);
    for(const model of models)assert(client.read('assets/minecraft/models/'+model.replace(/^minecraft:/,'')+'.json').length);
  }
});
test('the illustrated folio contains all 48 private-use glyphs with no replacement of the vanilla font',()=>{
  const root=path.resolve(__dirname,'exchange/src/main/resources/assets/expedition_exchange');
  const font=JSON.parse(fs.readFileSync(path.join(root,'font/limbo.json')));
  const png=fs.readFileSync(path.join(root,'textures/font/limbo.png'));
  assert.deepEqual([png.readUInt32BE(16),png.readUInt32BE(20),png[24],png[25]],[128,384,8,6]);
  assert.equal(font.providers[0].file,'expedition_exchange:font/limbo.png');
  assert.deepEqual([...font.providers[0].chars.join('')].map(c=>c.codePointAt(0)),Array.from({length:48},(_,i)=>0xe200+i));
  assert(!fs.existsSync(path.resolve(root,'../minecraft/font/default.json')));
});
