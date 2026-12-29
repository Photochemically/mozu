'use strict';
const {test}=require('node:test');
const assert=require('node:assert/strict'),path=require('node:path'),fs=require('node:fs');
const {createHash}=require('node:crypto');
const {assemble}=require('./build.cjs'),cfg=require('./config.json');
const {archive}=require('../l13/audit-lib.cjs');
const {limboPath}=require('./relic-forging.cjs');
const pack=assemble();
test('0.27 extends exactly one profile and keeps all prior data, recipes and item assets',()=>{
  const old=require('../../outputs/联动试用版-v0.26.0/文件清单.json').files;
  assert.deepEqual(old.map(v=>v.path).sort(),[...pack.files.keys()].sort());
  const drift=old.filter(row=>!row.path.endsWith('.js')&&
    createHash('sha256').update(pack.files.get(row.path).content).digest('hex')!==row.sha256);
  assert.deepEqual(drift.map(r=>r.path),[limboPath]);
  const updated=JSON.parse(pack.files.get(limboPath).content);
  assert.deepEqual([updated.schema,updated.shore,updated.ecology,updated.hazards],[4,'echoes','folio','tide']);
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
  for(const name of ['LimboTrial','LimboField','LimboSurvey','LimboImages','LimboTide','LimboWeather','LimboDuel','LimboScene','LimboShore','LimboTrail','LimboGuard','LimboCover']){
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
test('the illustrated folio contains all 48 private-use glyphs with no replacement of the vanilla font',()=>{
  const root=path.resolve(__dirname,'exchange/src/main/resources/assets/expedition_exchange');
  const font=JSON.parse(fs.readFileSync(path.join(root,'font/limbo.json')));
  const png=fs.readFileSync(path.join(root,'textures/font/limbo.png'));
  assert.deepEqual([png.readUInt32BE(16),png.readUInt32BE(20),png[24],png[25]],[128,384,8,6]);
  assert.equal(font.providers[0].file,'expedition_exchange:font/limbo.png');
  assert.deepEqual([...font.providers[0].chars.join('')].map(c=>c.codePointAt(0)),Array.from({length:48},(_,i)=>0xe200+i));
  assert(!fs.existsSync(path.resolve(root,'../minecraft/font/default.json')));
});
