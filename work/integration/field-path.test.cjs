'use strict';
const test=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const path=require('node:path');
const {assemble}=require('./build.cjs');
const config=require('./config.json');
const {plain}=require('./guide.cjs');
const {release}=require('./asset-history.cjs');
const current=assemble(),before=release(78);
const base='expedition:progression/';
const data='kubejs/data/expedition/';
const file=id=>data+'advancements/progression/'+id+'.json';
const read=(b,f)=>JSON.parse(b.files.get(f).content);
const choices=b=>read(b,data+'expedition_exchange/choices.json').nodes;
const entry=(b,id)=>read(b,file(id));
const off=(...names)=>assemble({...config,modules:{...config.modules,...Object.fromEntries(names.map(n=>[n,false]))}});
const intro=b=>b.book.pages.map(plain).find(p=>p.startsWith('初次进入'));
const ids=['hearth','harvest','fair','handwork','provision','survey'];
const java=name=>fs.readFileSync(path.join(__dirname,'exchange/src/main/java/dev/expedition/exchange',name+'.java'),'utf8');

test('household goals attach to the existing graph and never require parent completion or chat spam',()=>{
  let xp=0;
  for(const id of ids){
    assert(!before.files.has(file(id)));
    const a=entry(current,id);
    let cursor=id;
    const seen=new Set();
    while(cursor!=='root'){
      assert(!seen.has(cursor));seen.add(cursor);
      cursor=entry(current,cursor).parent.slice(base.length);
    }
    assert.equal(a.display.announce_to_chat,false);
    assert.equal(a.display.show_toast,false);
    assert.deepEqual(a.requirements,Object.keys(a.criteria).map(key=>[key]));
    for(const lang of ['zh_cn','en_us']){
      const l=read(current,'kubejs/assets/expedition/lang/'+lang+'.json');
      assert(l[a.display.title.translate] && l[a.display.description.translate]);
    }
    assert(!a.rewards?.loot && !a.rewards?.function);
    xp+=a.rewards?.experience??0;
  }
  assert.equal(xp,34);
});

test('food and trading require a real event, inventory goals need only one alternative at a time',()=>{
  assert.deepEqual(entry(current,'fair').criteria.trade,{trigger:'minecraft:villager_trade'});
  assert.deepEqual(entry(current,'harvest').criteria.eat,{trigger:'minecraft:consume_item',
    conditions:{item:{items:['minecraft:pumpkin_pie','minecraft:honey_bottle','create:honeyed_apple']}}});
  for(const id of ids)for(const [key,c] of Object.entries(entry(current,id).criteria)){
    if(['trade','eat','ration'].includes(key))continue;
    assert.equal(c.trigger,'minecraft:inventory_changed');
    assert.equal(c.conditions.items.length,1);
    assert(c.conditions.items[0].items.length);
  }
  const pottery=entry(current,'survey').criteria.find.conditions.items[0].items.filter(i=>i.endsWith('_pottery_sherd'));
  assert.deepEqual(pottery.sort(),['angler','blade','explorer','mourner','plenty','shelter','snort'].map(k=>'minecraft:'+k+'_pottery_sherd'));
});

test('handwork reveals exactly the four real single meal recipes and only a finished meal counts',()=>{
  const recipes=entry(current,'handwork').rewards.recipes;
  const modes=['mine','dive','ruin','path'];
  assert.deepEqual(recipes,modes.map(m=>'expedition:ration_'+m));
  const items=recipes.map(id=>{
    const r=read(current,data+'recipes/'+id.slice(11)+'.json');
    assert.equal(r.type,'minecraft:crafting_shaped');
    assert.equal(r.result.count,1);
    assert.equal(r.key.H.item,'immersiveengineering:hemp_fiber');
    return r.result.item;
  });
  assert.deepEqual(items,modes.map(m=>'kubejs:expedition_ration_'+m));
  assert.deepEqual(entry(current,'provision').criteria.ration,
    {trigger:'minecraft:consume_item',conditions:{item:{items}}});
});

test('existing payouts, mature line requirement, late game gates, trades and recipes stay intact',()=>{
  const expected=choices(before);
  const broadcast=off("quiet_progress");
  assert.deepEqual(read(current,data+'expedition_exchange/field_path.json'),{
    schema:1,craft:base+'handwork',works:base+'provision'});
  assert.deepEqual(choices(current),expected);
  assert.deepEqual(current.recipes,before.recipes);
  for(const [f,old] of before.files){
    if(!f.startsWith(data))continue;
    assert.equal(broadcast.files.get(f).content,old.content,f);
  }
  assert.deepEqual(choices(off('field_path')),choices(before));
  assert.deepEqual(choices(assemble()),expected);
});

test('module switches remove only the affected goals, links and recipe rewards',()=>{
  const hungry=off('field_rations');
  assert(!hungry.files.has(file('provision')));
  assert(!entry(hungry,'handwork').rewards.recipes);
  const link=data+'expedition_exchange/field_path.json';
  assert.deepEqual(read(hungry,link),{schema:1,craft:base+'handwork'});
  assert(!off('milestone_choices').files.has(link) && !off('field_path').files.has(link));
  assert(!intro(hungry).includes('/mozu food'));
  assert.deepEqual(choices(hungry).find(n=>n.id==='works'),choices(before).find(n=>n.id==='works'));
  for(const b of [off('field_path'),off('progression','milestone_choices')]){
    for(const id of ids)assert(!b.files.has(file(id)));
    assert(!intro(b).includes('/mozu path'));
  }
  assert(off('milestone_choices').files.has(file('handwork')));
  assert(off('field_guide').files.has(file('survey')));
  const noTrip=intro(off('field_departure'));
  assert(!noTrip.includes('/mozu trip') && noTrip.includes('/mozu path'));
});

test('locked archaeology tables, item resources and recipe inputs match the guidance',()=>{
  const {archive}=require('../l13/audit-lib.cjs');
  const cache=process.env.GRADLE_USER_HOME||path.resolve(__dirname,'../l13/gradle-cache');
  const mod=process.env.MOZU_MODS_DIR;
  const jars={};
  for(const [id,filename,sha] of [
    ['minecraft',path.join(cache,'caches/forge_gradle/minecraft_repo/versions/1.20.1/client.jar'),
      '56b71336d2b4fdffd197f56595b0da93e32a946f78f382a299b8f4b92758bb0f'],
    ['create',path.join(mod,'create-1.20.1-6.0.8.jar'),'6fbb910c367dbce8e4fc7e5bf64b6edd4de980906ed00af8e47e4af843c0d9b0'],
    ['immersiveengineering',path.join(mod,'ImmersiveEngineering-1.20.1-10.2.0-183.jar'),
      '061dd0e8e066dc39277736d5607a47a18fee4aff428de3363882f96e5c405aaa']
  ]){
    jars[id]=archive(filename);
    assert.equal(jars[id].sha256,sha,id);
  }
  const direct=(mod,resource)=>JSON.parse(jars[mod].read('data/'+mod+'/'+resource+'.json'));
  const check=id=>{
    const [mod,key]=id.split(':');
    if(mod==='kubejs')return assert(current.items.has(key));
    assert(jars[mod].names.includes('assets/'+mod+'/models/item/'+key+'.json'),id);
  };
  for(const id of ids){
    const a=entry(current,id);
    check(a.display.icon.item);
    for(const {conditions:c} of Object.values(a.criteria))
      (c?.items?.[0].items??c?.item?.items??[]).forEach(check);
  }
  const pottery=['cold','warm'].flatMap(temperature=>
    direct('minecraft','loot_tables/archaeology/ocean_ruin_'+temperature).pools.flatMap(p=>p.entries)
      .map(e=>e.name).filter(id=>id?.endsWith('_pottery_sherd')));
  const finds=entry(current,'survey').criteria.find.conditions.items[0].items;
  assert.deepEqual(finds.filter(i=>i.endsWith('_pottery_sherd')).sort(),pottery.sort());
  const base=id=>direct('minecraft','recipes/'+id);
  assert.deepEqual(base('composter').pattern,['# #','# #','###']);
  assert.equal(base('composter').key['#'].tag,'minecraft:wooden_slabs');
  assert.equal(base('torch').result.count,4);
  assert.deepEqual(base('torch').key.X.map(x=>x.item),['minecraft:coal','minecraft:charcoal']);
  assert.deepEqual(base('bread').pattern,['###']);
  assert.deepEqual(base('pumpkin_pie').ingredients.map(i=>i.item),['minecraft:pumpkin','minecraft:sugar','minecraft:egg']);
  assert.deepEqual(base('compass').key,{'#':{item:'minecraft:iron_ingot'},X:{item:'minecraft:redstone'}});
  const frame=direct('create','recipes/crafting/materials/andesite_alloy');
  assert.deepEqual([frame.pattern,frame.key.A.item,frame.key.B.tag],[['BA','AB'],'minecraft:andesite','forge:nuggets/iron']);
  const fabric=direct('immersiveengineering','recipes/crafting/hemp_fabric');
  assert.deepEqual([fabric.pattern,fabric.key.f.tag,fabric.key.s.tag],[['fff','fsf','fff'],'forge:fiber_hemp','forge:rods/wooden']);
  const lang=JSON.parse(jars.immersiveengineering.read('assets/immersiveengineering/lang/zh_cn.json'));
  assert.equal(lang['item.immersiveengineering.hemp_fabric'],'坚韧布料');
});

test('the reference book stays craftable and all revised pages fit the book',()=>{
  const script=current.files.get('kubejs/server_scripts/expedition_guide.js').content;
  assert(script.includes('expedition:field_guide'));
  assert.equal(current.book.pages.length,before.book.pages.length);
  for(const b of [current,off('field_rations'),off('milestone_choices'),off('field_departure')]){
    assert.match(intro(b),/\/mozu boss.*\n\/mozu path.*\n\/mozu tools/);
    for(const page of b.book.pages.map(plain).filter(p=>/^(初次进入|挑选补给|成熟工坊)\n/.test(p))){
      const lines=page.split('\n').reduce((n,row)=>n+Math.max(1,Math.ceil([...row].reduce((sum,k)=>sum+(k.charCodeAt(0)<128?6:10),0)/110)),0);
      assert(lines<=14,page+' lines '+lines);
    }
  }
});


test('midgame guide follows the same optional routes as the recipe and reward catalog',()=>{
  const page=b=>b.book.pages.map(plain).find(p=>p.startsWith('成熟工坊\n'))||'';
  for(const b of [current,off('field_rations')]){
    assert.match(page(b),/\/mozu path mid.*\n同格 4 个稳定织物，另带 1 个暗金属锭/);
    assert.match(page(b),/机电合流[^\n]*\n秘艺入门/);
    assert.equal(page(b).includes('远行前夜'),b.files.has(file('provision')));
  }
  for(const b of [off('field_path'),off('milestone_choices')])assert(!page(b).includes('/mozu path mid'));
});

test('all midgame targets follow the actual item predicates including consumption and one stack of four',()=>{
  const hold=(...items)=>({trigger:'minecraft:inventory_changed',conditions:{items:items.map(i=>typeof i==='string'?{items:[i]}:i)}});
  const goals={
    mid_processing:{materials:hold({items:['dimdoors:stable_fabric'],count:{min:4}},'born_in_chaos_v1:dark_metal_ingot')},
    assembly:{tube:hold('create:electron_tube'),component:hold({items:['immersiveengineering:component_iron','immersiveengineering:component_steel']})},
    arcana:{pearl:hold('dimdoors:rift_pearl'),table:hold({items:['apotheosis:gem_cutting_table','apotheosis:salvaging_table']})},
    provision:{cloth:hold('immersiveengineering:hemp_fabric'),casing:hold('create:brass_casing'),
      ration:{trigger:'minecraft:consume_item',conditions:{item:{items:['mine','dive','ruin','path'].map(v=>'kubejs:expedition_ration_'+v)}}}}
  };
  for(const [id,expected] of Object.entries(goals)){
    const a=entry(current,id);
    assert.deepEqual(a.criteria,expected);
    assert.deepEqual(a.requirements,Object.keys(expected).map(k=>[k]));
    assert(java('MidPlan').includes([id,...Object.keys(expected)].map(x=>JSON.stringify(x)).join(',')));
  }
});

test('midgame planning does not rewrite any shipped 0.79 recipe, trade, advancement or payout',()=>{
  const {createHash}=require('node:crypto');
  const current=off('quiet_progress','field_start');
  const original=require('../../outputs/联动试用版-v0.79.0/文件清单.json').files.filter(f=>f.path.startsWith('kubejs/data/'));
  assert(original.length>100);
  for(const row of original){
    assert.equal(createHash('sha256').update(current.files.get(row.path).content).digest('hex'),row.sha256,row.path);
  }
});
test('midgame inspection is requested by the player and never loads chunks, opens storage or delivers items',()=>{
  const all=['MidDesk','MidPlan','MidProbe','MidReserve'].map(java).join('\n');
  assert.match(all,/WorkScan.inspect\(p,true\)/);
  assert.match(java('WorkScan'),/getChunkNow\(cx,cz\)/);
  assert.match(java('WorkScan'),/if\(chunk==null\)continue/);
  assert.match(all,/getRecipeManager\(\).byKey/);
  assert.match(java('Exchange'),/then\(MidDesk.commands\(\)\)/);
  assert.match(java('TradeDesk'),/MidReserve.read\(player\)/);
  assert.doesNotMatch(all,/getChunk\(|getBlockEntity|getCapability|setItem\(|getPersistentData|\.award\(|\.give\(|SubscribeEvent|\.deliver\(|\.shrink\(|\.grow\(|RUN_COMMAND/);
});

test('higher workshop guidance keeps the three alternatives and the six real inventory receipts',()=>{
  assert.deepEqual(choices(current).find(n=>n.id==='master').requirements,[[base+'late_tech',base+'resonance']]);
  assert.equal(read(current,data+'expedition_exchange/routes.json').master,base+'mysticism');
  const goals={
    resonance:{woven:['kubejs:expedition_steelwoven_fiber'],sheet:['create:sturdy_sheet'],
      alloy:['silentgear:crimson_steel_ingot','silentgear:azure_electrum_ingot']},
    mysticism:{socket:['apotheosis:sigil_of_socketing'],refine:['apotheosis:sigil_of_enhancement','apotheosis:reforging_table'],
      focus:['kubejs:expedition_astral_fiber','enigmaticlegacy:enchanter_pearl']}
  };
  for(const [id,rows] of Object.entries(goals)){
    const a=entry(current,id);
    assert.deepEqual(a.requirements,Object.keys(rows).map(k=>[k]));
    for(const [key,items] of Object.entries(rows))
      assert.deepEqual(a.criteria[key],{trigger:'minecraft:inventory_changed',conditions:{items:[{items}]}});
  }
});
test('guide exposes only enabled supply channels and keeps the master choice optional',()=>{
  const page=b=>b.book.pages.map(plain).find(p=>p.startsWith('三条高阶路线\n'))??'';
  assert.match(page(current),/任选一条[\s\S]*\/mozu path master[\s\S]*\/mozu forge fill routes[\s\S]*机械师供货/);
  assert(!page(off('relic_forging')).includes('/mozu forge fill routes'));
  assert(!page(off('precision_supply')).includes('机械师供货'));
  for(const b of [off('field_path'),off('milestone_choices')])assert(!page(b).includes('/mozu path master'));
});
test('workshop advice preserves all shipped 0.82 recipes, trades, goals and payouts',()=>{
  const {createHash}=require('node:crypto');
  const current=off('quiet_progress','field_start');
  const prior=require('../../outputs/联动试用版-v0.82.0/文件清单.json').files.filter(f=>f.path.startsWith('kubejs/data/'));
  const paths=[...current.files.keys()].filter(k=>k.startsWith('kubejs/data/'));
  assert.equal(paths.length,prior.length);
  for(const row of prior)
    assert.equal(createHash('sha256').update(current.files.get(row.path).content).digest('hex'),row.sha256,row.path);
});
test('reading stock or a workshop quote never purchases, loads storage, reserves or delivers items',()=>{
  const all=['MasterDesk','MasterPlan','MasterReturn','MasterProbe','MasterSupply','SupplyChoice','WorkshopQuote'].map(java).join('\n');
  assert.match(java('Exchange'),/then\(MasterDesk.commands\(\)\)/);
  assert.match(java('TradeDesk'),/WorkshopQuote.opened\(player,menu,profession,level\)/);
  assert.match(java('WorkshopQuote'),/p.containerMenu!=menu/);
  assert.match(java('MasterReturn'),/data.contains\(JourneyBook.LIVE\)/);
  assert.doesNotMatch(all,/getChunk\(|getBlockEntity|getCapability|setItem\(|getPersistentData|\.award\(|\.give\(|SubscribeEvent|\.deliver\(|\.shrink\(|\.grow\(|RUN_COMMAND|\.takeItem\(|\.setUses\(/);
});

test('material sourcing, journey and the dedicated barrel appear only with their modules',()=>{
  const page=b=>b.book.pages.map(plain).find(p=>p.startsWith('三条高阶路线\n'))??'';
  assert.match(page(current),/\/mozu trip source[\s\S]*工坊备料/);
  for(const k of ['field_departure','field_journey','base_depot']){
    const content=page(off(k));
    assert(!content.includes('工坊备料'));
    assert.equal(content.includes('/mozu trip source'),k!=='field_departure');
  }
});
test('source book and trip preview do not trigger a transfer, route change or auto-loot',()=>{
  const ui=java('SourceDesk');
  for(const key of ['OutlookDesk','JourneyDesk'])assert.match(java(key),/SourceDesk\.outlook\(p,/);
  assert.match(ui,/SUGGEST_COMMAND/);
  assert.match(ui,/confirm\("按缺口取料",job\.command\(\)\+" take"\)/);
  assert.match(ui,/DepartureBag\.personal\(p,stop\.kit\(\)\)[\s\S]*bag\.target\(kit,true\)\.missing\(JourneyLog\.stock/);
  assert.doesNotMatch(ui+java('SourceMap')+java('SourceProbe'),/TickEvent|RUN_COMMAND|getBlockEntity|getChunk\(|setItem\(|\.give\(|\.shrink\(|\.grow\(|\.teleport/);
  const tr=java('DepotTransfer');
  const start=tr.indexOf('private static void receive(');
  const end=tr.indexOf('var result=plan.apply(',start);
  assert(start>=0 && end>start);
  const receive=tr.slice(start,end);
  assert.match(receive,/new Access\(p,menu,new Goods\([^;]+\),true\)/);
  assert.equal(tr.match(/!accessible\(slot,receiving\)/g)?.length,2);
  assert.match(receive,/SourceProbe.read[\s\S]*SourceBill.limit\(request.limit\(\),quote.eligible\(\)\)[\s\S]*!request.take\(\)[\s\S]*request.expires\(\)[\s\S]*\.owns\([\s\S]*SupplyRefill.valid/);
  assert.match(tr,/JourneyBook.LIVE/);
  assert.match(tr,/TravelRecord.ACTIVE/);
  assert.match(java('DepotTickets'),/MATERIAL_BARREL="工坊备料"/);
  assert.match(java('MaterialRun'),/RefillPlan.apply\(slots,edits\)/);
});
test('next action refresh is a read-only request with no background workshop scan',()=>{
  const scan=java('WorkScan');
  const work=['WorkDesk','WorkOrder','WorkFloor','WorkScan'].map(java).join('\n');
  assert.match(scan,/RANGE=4;/);
  assert.match(scan,/getChunkNow\(cx,cz\)[\s\S]*if\(chunk==null\)continue/);
  assert.match(scan,/getBlockEntities\(\).get\(cursor\)/);
  assert.match(scan,/getSpeed\(\)[\s\S]+isSpeedRequirementFulfilled\(\)/);
  assert.match(scan,/getHeatLevelOf\(under\)[\s\S]*SUPERHEATED.testBlazeBurner/);
  assert.doesNotMatch(work,/getChunk\(|getBlockEntity\(|getCapability\(|setItem\(|setChanged\(|\.apply\(access\)|getPersistentData|\.award\(|\.give\(|SubscribeEvent|TickEvent|\.deliver\(|\.shrink\(|\.grow\(|RUN_COMMAND|\.insertItem\(|\.extractItem\(|DepotTransfer/);
  assert.match(java('SourceDesk'),/if\(op.equals\("next"\)\)WorkDesk.show/);
  assert.match(java('Exchange'),/personal.contains\(SupplyJob.KEY\).*"trip next"/);
  assert.match(java('JourneyDesk'),/SourceDesk.next\(\)/);
  for(const file of ['MasterDesk','ForgeDesk','SourceDesk'])assert.match(java(file),/WorkDesk.link/);
});
test('compact recipe guidance stays in the existing book and hides the bookmark command when unavailable',()=>{
  const page=b=>b.book.pages.map(plain).find(p=>p.startsWith('三条高阶路线\n'))??'';
  assert.match(page(current),/下一步[\s\S]*\/mozu trip next/);
  assert.equal(current.book.pages.length,99);
  for(const key of ['field_path','field_journey','field_departure','milestone_choices'])
    assert(!page(off(key)).includes('/mozu trip next'));
  assert(page(off('base_depot')).includes('/mozu trip next'));
});
test('follow-up is private, bounded, and waits for a settled inventory and a live bookmark',()=>{
  const follow=java('WorkFollow'),source=java('SourceDesk'),root=java('Exchange');
  assert.match(source,/if\(follow \|\| op.equals\("pin"\)\)WorkFollow.begin/);
  assert.match(source,/root.remove\(SupplyJob.KEY\);[\s\S]*WorkFollow.clear/);
  assert.match(source,/literal\("pause"\).*WorkFollow.pause/);
  assert.match(source,/return confirm\("记为目标",job.command\(\)\+" pin"\)/);
  assert.match(java('WorkDesk'),/if\(step!=null\)nav.append\(SourceDesk.followLink/);
  assert.match(root,/EVENT_BUS.register\(WorkFollow.class\)/);
  assert.equal(root.match(/WorkFollow.reset\(\)/g).length,2);
  for(const e of ['PlayerLoggedOutEvent','PlayerChangedDimensionEvent','PlayerEvent.Clone','ItemSmeltedEvent',
    'ItemCraftedEvent','AdvancementProgressEvent.ProgressType.REVOKE','TickEvent.Phase.END'])assert(follow.includes(e));
  assert.match(follow,/Map<UUID,Watch> ACTIVE/);
  assert.match(follow,/JourneyLog.eligible\(p\)[\s\S]*w.window.valid[\s\S]*JourneyDesk.clearHands\(p\)[\s\S]*baseline.addedStock[\s\S]*SupplyJob.read[\s\S]*advance\(p,w,current,take\)/);
  assert.match(follow,/getContainerSize\(\)[\s\S]*standard\(s\)[\s\S]*isSameItemSameTags\(product,s\)/);
  assert.match(follow,/WorkScan.inspect\(p\)[\s\S]*SourceProbe.read[\s\S]*baseline.compare[\s\S]*order.pending\(\)/);
  assert.match(java('MasterDesk'),/order.track\(goals\);[\s\S]*goals.removeAll\(overlap.keySet\(\)\)/);
  const hooks=follow.slice(follow.indexOf('private static void taken'),follow.indexOf('private static void advance'));
  assert.doesNotMatch(hooks,/WorkScan|SourceProbe|WorkDesk.show|\.award\(/);
  assert.doesNotMatch(follow+java('WorkReceipt'),/DepotTransfer|\.give\(|\.award\(|\.deliver\(|\.shrink\(|\.grow\(|setItem\(|setChanged\(|getPersistentData|\.extractItem\(|\.insertItem\(|getCapability\(|getChunk\(|getBlockEntity\(/);
});
test('short path and full path use the same tasks, with available rewards still first',()=>{
  const src=java('Exchange'),path=java('FieldPath');
  assert.match(src,/literal\("all"\).*FieldPath.show\(.*true\)/);
  assert.match(src,/if\(choice!=null\)[\s\S]*else if\(work!=null\)[\s\S]*else if\(task!=null\)/);
  assert.match(path,/visible\(paths,all\)[\s\S]*"全部手记","path all"[\s\S]*for\(var task:visible\)/);
  assert.match(path,/if\(all\)return paths;/);
});
test('follow-up guidance fits the same book page with disabled components',()=>{
  for(const b of [current,off('relic_forging'),off('field_departure'),off('field_journey'),off('base_depot'),off('precision_supply')]){
    const page=b.book.pages.map(plain).find(p=>p.startsWith('三条高阶路线\n'));
    assert.equal(page.includes('取件后自动核对'),page.includes('/mozu trip next'));
    const height=page.split('\n').reduce((n,row)=>n+Math.max(1,Math.ceil([...row].reduce((sum,k)=>sum+(k.charCodeAt(0)<128?6:10),0)/110)),0);
    assert(height<=14,page+' lines '+height);
  }
});
test('only the eight older public announcements change across the last survival build',()=>{
  const previous=require('../../outputs/联动试用版-v0.84.0/文件清单.json');
  const broadcast=assemble({...config,version:'0.84.0',modules:{...config.modules,quiet_progress:false,field_start:false}});
  assert.equal(broadcast.files.size,previous.files.length);
  for(const {path:f,sha256} of previous.files)
    assert.equal(require('node:crypto').createHash('sha256').update(broadcast.files.get(f).content).digest('hex'),sha256,f);
  const expected=new Set(['early_crafting','early_expedition','mid_processing','late_tech','assembly','arcana','resonance','mysticism'].map(file));
  for(const {path:f,sha256} of previous.files){
    if(!f.startsWith('kubejs/data/'))continue;
    let content=require('./asset-history.cjs').withLegacyToast(current,f);
    if(expected.delete(f)){
      assert(current.files.get(f).modules.includes("quiet_progress"));
      const a=JSON.parse(content);
      assert.equal(a.display.announce_to_chat,false);
      assert.equal(a.display.show_toast,true);
      a.display.announce_to_chat=true;
      content=JSON.stringify(a,null,2)+'\n';
    }
    assert.equal(require('node:crypto').createHash('sha256').update(content).digest('hex'),sha256,f);
  }
  assert.equal(expected.size,0);
  for(const b of [current,off('field_path'),off('milestone_choices'),off('field_rations')]){
    assert.equal(entry(b,'early_crafting').display.show_toast,false);
    assert.equal(entry(b,'early_crafting').display.announce_to_chat,false);
    const page=b.book.pages.map(plain).find(p=>p.startsWith('挑选补给'));
    if(b.files.has(data+'expedition_exchange/choices.json'))assert.match(page,/全部路线[\s\S]*回车确认/);
    else assert.equal(page,undefined);
  }
});

test('a receipt only advertises actual catalog choices, with a neutral separator between confirmations',()=>{
  const src=java('Exchange');
  const btn=src.slice(src.indexOf('private static MutableComponent button('),src.indexOf('private static String claimed('));
  assert.match(btn,/SUGGEST_COMMAND,PATH\+node.id\(\)\+" "\+option\+" confirm"/);
  assert.doesNotMatch(btn,/RUN_COMMAND/);
  assert.match(src,/Component.empty\(\).append\(button\(n,"gear",true\)\).append\(" "\).append\(button\(n,"materials",true\)\)/);
  assert.match(src,/literal\("all"\).executes\(c->details/);
  assert.match(src,/command.isEmpty\(\)\?"\/mozu":"\/mozu "\+command/);
  assert.match(src,/Claims.deliverTo[\s\S]*boolean milestone=catalog\(\).nodes\(\).contains\(node\);[\s\S]*if\(milestone && result==Claims.Status.FULL\)[\s\S]*action\("重新选择","rewards "/);
  assert.match(src,/if\(milestone\)\{[\s\S]*status\(player,n\)==Claims.Status.READY/);
  for(const key of ['FieldPath','MasterDesk','MidDesk','WorkDesk']){
    assert.match(java(key),/Exchange.rewardLink/);
    assert.doesNotMatch(java(key),/查看补给|即可领成熟工坊补给/);
  }
});
test('notifications coalesce behind the workshop tick with no saved flags or automated delivery',()=>{
  const src=java('Exchange');
  assert.equal(src.match(/notices.reset\(\)/g).length,2);
  assert.match(src,/notices.leave\(p.getUUID\(\)\)/);
  assert.match(src,/EventPriority.LOWEST[\s\S]*notices.waiting[\s\S]*notices.drain[\s\S]*rewardState\(p,id\)==Claims.Status.READY/);
  assert.match(src,/DiscoveryDesk.found\(player,key\); return;/);
  assert.match(java('WorkFollow'),/row.append\(Exchange.researchReceipt\(p,complete\)\)[\s\S]*!fixed && !complete/);
  assert.match(src,/!notices.known\(p.getUUID\(\),"master"\)\)return rewardLink/);
  assert.match(java('SourceDesk'),/MasterDesk.completed\(p,job\)\)return;[\s\S]*SourceProbe.read\(p,job\)/);
  assert.match(java('SourceDesk'),/if\(op.equals\("pin"\)\)\{[\s\S]*WorkDesk.finished\(job,order\)[\s\S]*return 0;[\s\S]*root.put\(SupplyJob.KEY/);
  assert.doesNotMatch(java('RewardInbox')+java('Growth'),/deliver|\.give\(|getPersistentData|\.award\(|ServerPlayer|ItemStack|CompoundTag|static final Map/);
});
test('all prior tools are still reachable and the read-only dashboard never claims on a click',()=>{
  const src=java('Exchange');
  const menu=src.slice(src.indexOf('static int menu('),src.indexOf('static MutableComponent profession('));
  const home=src.slice(src.indexOf('private static int home('),src.indexOf('private static void group('));
  for(const key of ['orders bag','orders hand','service','yield','gear show','gear parts','gear swap','gear plan','service set',
    'care','market','brew','atlas','depot','trip','notes','traces','gear field','finds','food','gear set','shelves',
    'precision','machines','plants','forge','limbo'])assert(menu.includes(',"'+key+'")'),key);
  for(const key of ['path','tools all','trip','depot'])assert(home.includes(',"'+key+'")'),key);
  assert(home.indexOf('if(choice!=null)')<home.indexOf('if(task!=null)'));
  assert(src.includes('ClickEvent.Action.SUGGEST_COMMAND'));
  assert.doesNotMatch(java('FieldPath'),/getPersistentData|\.award\(|\.give\(|SubscribeEvent|\.deliver\(|\bclaim\b/);
});
