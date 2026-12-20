'use strict';
// Run after Gradle build. Never read a jar while the reobfuscation task is writing it.
const test = require('node:test'), assert = require('node:assert/strict');
const fs = require('node:fs'), path = require('node:path'), crypto = require('node:crypto');
const {archive,readNbt} = require('../../audit-lib.cjs');
const {inspect} = require('../../pumpkin-review/audit-pumpkin-review.cjs');
const {openJar,openMc} = require('../../loot-valuation/sources.cjs');
const {pinnedJar} = require('../../loot-static-sources-review/audit.cjs');
const {siteStats} = require('./results.json');
const fixtures = require('../../loot-fixture-review/results.json');
const contents = require('../contents/results.json');
const bridge = path.resolve(__dirname,'../../bridge');
const file = path.join(bridge,'build/libs/expedition-dimdoors-bridge-0.3.0-dev.jar');
const jar = archive(file), json = n=>JSON.parse(jar.read(n));
const source = k=>fs.readFileSync(path.join(bridge,'src/main/java/dev/expedition/bridge',k+'.java'),'utf8')
  .replace(/\/\*[\s\S]*?\*\/|\/\/[^\n]*/g,'').replace(/\s+/g,'');
const mc = openMc(), core = 'expedition_bridge:temple_power';

test('only the two exact potion signatures are eligible and no stocked bottle uses this award route',()=>{
  const wda=pinnedJar('wda'), drinks=[];
  for(const p of contents.pieces) {
    const template=readNbt(wda.read('data/dungeons_arise/structures/'+p.template+'.nbt'));
    for (const s of p.slots) {
      const row=contents.catalog[s.code];
      if(row.source==='inventory') { assert.notEqual(row.track,'review-display'); continue; }
      if(row.id!=='minecraft:potion')continue;
      const stack=template.entities[s.index].nbt.Item;
      assert.equal(s.slot,'frame');
      assert.deepEqual({...stack.tag},{Potion:'minecraft:'+row.variant});
      assert.equal(stack.Count,1);
      drinks.push([stack.tag.Potion,row.review36]);
    }
  }
  assert.deepEqual(drinks.sort(),[['minecraft:strong_healing',108],['minecraft:strong_healing',108],
    ['minecraft:strong_regeneration',144]]);
});

test('trial is confined to new planned WDA builds and keeps the ordinary redstone palette excluded',()=>{
  const material=source('content/wda/MaterialCapture'), tech=source('content/wda/TechSupplyPilot');
  assert(tech.includes('newMaterialCapture(rules.materials(),portal.structureId())'));
  assert(material.includes('if(k!=Kind.REDSTONE_BLOCK)SOURCES.put('));
  assert(material.includes('this.temple=InfestedLayout.TARGET.equals(target)'));
  assert(material.includes('if(temple)for(varp:pairedPower(power,lamps))'));
  assert(material.includes('returntemple&&b==Blocks.REDSTONE_BLOCK?Kind.REDSTONE_BLOCK:Palette.SOURCES.get(b)'));
  assert(!jar.names.some(n=>/expedition_tech\/material_(settle|survey)\.json$/.test(n)));
  assert.equal(fixtures.redstone.lampPairs.find(x=>x.file.includes('infested_temple')).pairs,184);
  assert.equal(fixtures.redstone.linkedUnitsOnce/9-184,42);
});

test('no item, no craft or loot table; trial lamp core reuses a vanilla model with both localizations',()=>{
  const drops=json('assets/expedition_bridge/blockstates/temple_power.json');
  assert.deepEqual(drops.variants,{'':{model:'minecraft:block/chiseled_nether_bricks'}});
  mc.read('assets/minecraft/models/block/chiseled_nether_bricks.json');
  mc.read('assets/minecraft/textures/block/chiseled_nether_bricks.png');
  for(const name of ['zh_cn','en_us'])
    assert(json('assets/expedition_bridge/lang/'+name+'.json')['block.expedition_bridge.temple_power']);
  for (const n of jar.names.filter(n=>/^data\/[^/]+\/(recipes|loot_tables)\/.*\.json$/.test(n)))
    assert(!n.includes('temple_power')&&!jar.read(n).toString().includes(core),n);
  const reg=source('portal/ExpeditionDoors');
  assert(reg.includes('BLOCKS.register("temple_power",()->newPoweredBlock(BlockBehaviour.Properties.copy(Blocks.REDSTONE_BLOCK).pushReaction(PushReaction.BLOCK).noLootTable()))'));
  assert(!reg.includes('newBlockItem('));
  assert(!jar.names.includes('assets/expedition_bridge/models/item/temple_power.json'));
  const move=json('data/create/tags/blocks/non_movable.json');
  assert.equal(move.replace,false);
  assert(move.values.includes(core) && move.values.includes('dimdoors:block_ag_dim_dimdoors_gold_door'));
  assert(json('data/minecraft/tags/blocks/mineable/pickaxe.json').values.includes(core));
  openJar('create-').read('data/create/tags/blocks/non_movable.json');
});

test('pinned PoweredBlock emits 15; packaged bridge registers it and checks the paired positions',()=>{
  const srg=process.env.MOZU_FORGE_SRG_JAR || path.resolve(bridge,
    '../gradle-cache/caches/forge_gradle/minecraft_user_repo/net/minecraftforge/forge/1.20.1-47.4.10/forge-1.20.1-47.4.10-srg.jar');
  const type='net.minecraft.world.level.block.PoweredBlock';
  const bytes=archive(srg).read(type.replaceAll('.','/')+'.class');
  assert.equal(crypto.createHash('sha256').update(bytes).digest('hex'),'563766d3aed095454e0d9a1c9091d5ce479b6428d48fb01271390a5780feca23');
  const api=inspect(srg,[type]);
  assert.match(api.code(type,'m_7899_').join('\n'),/iconst_1.*ireturn/s);
  assert.match(api.code(type,'m_6378_').join('\n'),/bipush\s+15.*ireturn/s);
  const names=['portal.ExpeditionDoors','content.wda.MaterialCapture','content.wda.DisplayPlacement','content.wda.GemLedger']
    .map(s=>'dev.expedition.bridge.'+s);
  const out=inspect(file,names);
  out.in(names[0],'register','String temple_power',1);
  assert(out.has(names[0],'PoweredBlock."<init>"')===1);
  out.in(names[0],'register','String archive_shelf',1);
  // Both blocks need these flags in their own factory. A class-wide count cannot prove that.
  for(const ctor of ['block/PoweredBlock."<init>"','block/Block."<init>"']) {
    const factories=Array.from({length:16},(_,i)=>'lambda$register$'+i)
      .filter(method=>out.count(names[0],method,ctor));
    assert.equal(factories.length,1,ctor);
    out.in(names[0],factories[0],'PushReaction.BLOCK:',1);
    out.in(names[0],factories[0],'Properties.m_222994_:',1); // noLootTable
  }
  out.in(names[1],'plan','pairedPower:',1);
  out.in(names[2],'collect','potionKey:',1);
  out.in(names[2],'verify','matches:',1);
  assert(out.has(names[3],'MaterialReceipt.validateTarget:')>0);
});

test('replacement assets exist and specialized rates never modify the chest price dictionary',()=>{
  const rule=source('content/wda/DisplayRewards');
  const defs=[...rule.matchAll(/reviewed\(Origin\.(\w+),"([a-z_]+)","([^"]*)",(\d+),"([a-z_]+)",(\d+)\);/g)];
  assert.equal(defs.length,11);
  const slots=contents.catalog.filter(row=>row.track==='review-display');
  for(const [,origin,item,key,price,other,cost] of defs) {
    const row=slots.find(x=>x.id==='minecraft:'+item && (x.variant?'minecraft:'+x.variant:'')===key);
    assert.equal(+price,row.review36,item);
    assert(+cost < +price);
    assert.equal(other==='air', +cost===0);
    if(other!=='air')mc.read('assets/minecraft/models/item/'+other+'.json');
    for(const p of contents.pieces)for(const s of p.slots)
      if(s.code===row.code)assert.equal(origin,s.slot.toUpperCase());
  }
  for(const n of ['settlement-v1','tiers-v1'])assert.deepEqual(json('b4/'+n+'.json'),
    require('../../bridge/src/main/resources/b4/'+n+'.json'));
});

test('published comparison matches current Java test output and covers four sizes, five tiers and two masks',()=>{
  const data=JSON.parse(fs.readFileSync(path.join(bridge,'build/reports/b4-reviewed-slots.json')));
  assert.deepEqual(data,siteStats);
  assert.equal(new Set(data.map(r=>[r.sites,r.tier,r.mask].join('/'))).size,40);
  for(const r of data){
    assert.equal(r.kept+r.substituted+r.empty,28);
    assert.equal(r.oldKeptBefore,r.oldKeptAfter);
    assert(r.blocksKeptAfter<=r.blocksKeptBefore);
  }
});
