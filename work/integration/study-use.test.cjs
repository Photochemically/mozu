'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path'),crypto=require('node:crypto');
const {assemble}=require('./build.cjs'),config=require('./config.json'),{plain}=require('./guide.cjs');
const java=id=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange/'+id+'.java'),'utf8');
const live=assemble();
const file=id=>JSON.parse(live.files.get('kubejs/data/expedition/expedition_exchange/'+id+'.json').content);
test('one bounded page in the existing guide, no orphaned links',()=>{
  const use=b=>b.book.pages.map(plain).filter(p=>p.includes('/mozu path master use'));
  const pages=use(live);
  assert.equal(pages.length,1);
  assert.match(pages[0],/^秘艺强化\n[\s\S]*\/mozu gear enhance[\s\S]*\/mozu gear compare/);
  const rows=pages[0].split('\n').reduce((n,v)=>n+Math.max(1,Math.ceil([...v].reduce((s,c)=>s+(c.charCodeAt(0)<128?6:10),0)/110)),0);
  assert(rows<=14,rows);
  for(const id of ['field_start','field_path','milestone_choices','arcane_tempering'])
    assert.deepEqual(use(assemble({...config,modules:{...config.modules,[id]:false}})),[],id);
});
test('published high-tier payout and enhancement stages retain exact ids, yields and costs',()=>{
  const node=file('choices').nodes.find(n=>n.id==='master');
  assert.deepEqual(node.gear,{item:'create:wand_of_symmetry',count:1});
  assert.deepEqual(node.materials,{item:'kubejs:expedition_steelwoven_fiber',count:2});
  const rules=file('tempering').rules;
  const wire=rules.find(r=>r.material===node.materials.item);
  assert.deepEqual([wire.enchantment,wire.cap,wire.units,wire.levels,wire.targets.length],['minecraft:unbreaking',3,1,3,8]);
  assert.equal(rules.reduce((n,r)=>n+r.targets.length,0),15);
});
test('the view only quotes current plans, never writes an item, claim, order or world',()=>{
  const ui=java('StudyUseDesk'),probe=java('StudyUseProbe'),follow=java('WorkFollow');
  assert.match(probe,/SupplyJob\.read[\s\S]*SourceProbe\.read[\s\S]*quote\.applied/);
  assert.match(probe,/RepairWatch\.safe[\s\S]*ArmorBench\.plan\(item\.copy\(\),rule,0\)/);
  assert.match(ui,/Claims\.Status\.READY[\s\S]*reward\(p,data\)/);
  assert.match(java('Exchange'),/StudyUse\.standard\(node\)[\s\S]*SUGGEST_COMMAND/);
  assert.match(follow,/StudyUseDesk\.link/);
  assert.doesNotMatch(probe+ui+java('StudyUse')+java('TemperReceipt'),/\.award\(|\.deliver\(|\.shrink\(|\.give\(|\.grow\(|\.setItem\(|setChanged\(|getCapability\(|getChunk\(|getBlockEntity\(|\.setTag\(|\.putString\(|TickEvent|RUN_COMMAND| confirm/);
});
test('all data, including criteria, recipes and named rewards remain identical to 0.91',()=>{
  const prev=require('../../outputs/联动试用版-v0.91.0/文件清单.json').files;
  assert.equal(live.files.size,prev.length);
  const diff=prev.filter(f=>crypto.createHash('sha256').update(require('./asset-history.cjs').withLegacyToast(live,f.path)).digest('hex')!==f.sha256);
  assert.deepEqual(diff.map(f=>path.basename(f.path)).sort(),['expedition_guide.js','expedition_items.js','expedition_jei.js','expedition_tooltips.js']);
});
