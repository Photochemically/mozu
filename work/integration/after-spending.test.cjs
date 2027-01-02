'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path'),crypto=require('node:crypto');
const {assemble}=require('./build.cjs'),config=require('./config.json'),{plain}=require('./guide.cjs');
const java=id=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange/'+id+'.java'),'utf8');
const follow=java('SpendFollow'),view=java('SpendView'),desk=java('SpendDesk'),probe=java('SpendProbe');
test('one short invitation on the existing page, including a build without journeys',()=>{
  for(const keys of [[],['field_start'],['field_path'],['field_journey'],['progression','milestone_choices']]){
    const built=assemble({...config,modules:{...config.modules,...Object.fromEntries(keys.map(k=>[k,false]))}});
    const pages=built.book.pages.map(plain).filter(page=>page.includes('先记现状'));
    assert.equal(pages.length,keys.some(k=>['field_start','field_path','progression'].includes(k))?0:1);
    for(const page of pages){
      assert.match(page,/\/mozu start sort.*怎么花.*先记现状.*收好后看结果/);
      const lines=page.split('\n').reduce((n,v)=>n+Math.max(1,Math.ceil([...v].reduce((s,c)=>s+(c.charCodeAt(0)<128?6:10),0)/110)),0);
      assert(lines<=14,page);
    }
  }
});
test('personal voluntary note only, separated from existing work and gear receipts',()=>{
  assert.match(java('ReturnDesk'),/clearHands\(p\)[\s\S]*JourneyBook.LIVE[\s\S]*stock.uncertain\(\)[\s\S]*SpendDesk.show/);
  assert.match(desk,/SpendView.isResult\(key\)/);
  assert.match(view,/mark!=null&&key.equals\("mark"\)[\s\S]*return 1;[\s\S]*SpendFollow.mark/);
  assert.match(follow,/book.put\(p.getUUID\(\),p.server.overworld\(\).getGameTime\(\),snapshot\)/);
  for(const hook of ['PlayerChangedDimensionEvent','PlayerLoggedOutEvent','PlayerEvent.Clone'])assert(follow.includes(hook));
  assert.equal(java('Exchange').match(/SpendFollow.reset\(\)/g).length,2);
  for(const surface of ['WorkFollow','GearReceiptView','ReturnDesk'])assert.match(java(surface),/SpendFollow.active\(p\).*SpendView.link\(p\)/);
  assert.doesNotMatch(follow,/sendSystemMessage|final (?:ServerPlayer|ItemStack|SpendProbe|RepairRoster\.Plan) /);
  assert.doesNotMatch(follow+view+java('SpendResult'),/getChunk\(|getBlockEntity\(|getCapability\(|getPersistentData|setChanged\(|\.grow\(|\.shrink\(|\.setItem\(|\.setCount\(|\.putString\(|\.award\(|\.give\(|\.deliver\(|TickEvent|WorkFollow\.(begin|clear)|GearReceipt\.(remove|fromService)/);
});
test('only live recipe candidates are priced, no automatic machine or merchant take attribution',()=>{
  assert.match(probe,/new WorkReceipt.Target\(output,count,bill,gaps,signal\)/);
  for(const raw of ['id,1,slot','bucket,1,null','TUBE_ID,1,null'])assert(probe.includes('add('+raw+',WorkReceipt.Signal.CRAFT,'));
  for(const raw of ['CASING,1','PEARL_ID,1','MasterGoods.FIBER,2'])assert(probe.includes('add('+raw+',null,WorkReceipt.Signal.OTHER,'));
  assert.match(probe,/PLATE,1,null,table\?WorkReceipt.Signal.CRAFT:WorkReceipt.Signal.OTHER/);
  assert.match(probe,/loose.add\(p.getOffhandItem\(\)\)/);
  assert.match(follow,/survival\?mark.crafted.getOrDefault/);
  assert.match(follow,/survival\?mark.taken:Map.of\(\)/);
  assert.match(follow,/bag.getContainerSize\(\)/);
  assert.match(probe,/SpendResult.shortlist\(choices,products,mark.seen,mark.crafted.keySet\(\)/);
  assert.match(desk,/recommend\(b,v.shortlist\(\)\)/);
  assert.match(view,/forward\(b,v.shortlist\(\)/);
  assert.match(view,/row.job\(\).critical\(\)[\s\S]*g.recipe\(\).slot\(\)[\s\S]*b.hasPair\(\)[\s\S]*WorkFollow.tracking[\s\S]*forward\(/);
});
test('all recipes, criteria, cost and reward data are byte-identical to 0.88',()=>{
  const built=assemble(),previous=require('../../outputs/联动试用版-v0.88.0/文件清单.json').files;
  assert.equal(built.files.size,previous.length);
  const diff=previous.filter(f=>crypto.createHash('sha256').update(require('./asset-history.cjs').withLegacyToast(built,f.path)).digest('hex')!==f.sha256);
  assert.deepEqual(diff.map(f=>path.basename(f.path)).sort(),['expedition_guide.js','expedition_items.js','expedition_jei.js','expedition_tooltips.js']);
});
