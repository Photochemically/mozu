'use strict';
const assert=require('node:assert/strict');
const base='expedition:progression/';
const directory='kubejs/data/expedition/advancements/progression/';

function criterion(name,items) {
  if(name==='trade')return {trigger:'minecraft:villager_trade'};
  assert(items.length && new Set(items).size===items.length && items.every(id=>/^[a-z0-9_]+:[a-z0-9_]+$/.test(id)));
  if(name==='eat'||name==='ration')return {trigger:'minecraft:consume_item',conditions:{item:{items}}};
  return {trigger:'minecraft:inventory_changed',conditions:{items:[{items}]}};
}

// All inputs are fresh module copies. A disabled dependency never leaves a dangling reward or requirement.
function expand(modules){
  const get=id=>modules.find(m=>m.id===id);
  const path=get('field_path'),progress=get('progression');
  const quiet=get('quiet_progress');
  if(quiet)for(const [owner,ids] of Object.entries(quiet.privateGoals)){
    const mod=get(owner);
    if(!mod)continue;
    for(const id of ids){
      const display=mod.resources[directory+id+'.json'].display;
      assert.equal(display.show_toast,true,id);
      display.announce_to_chat=false;
    }
  }
  if(quiet && get('milestone_choices') && !path){
    const book=get('milestone_choices');
    book.guidePages=book.guidePages.map(page=>page.startsWith('挑选补给\n')
      ?'挑选补给\n\n用 /mozu rewards 看补给。点「条件」查下一步，「全部路线」看其他做法。\n\n装备和材料二选一，按回车确认。每人每行限领一次。满包可重试。固定奖励照发。':page);
  }
  if(!path || !progress)return;
  // Point to a shortcut only when the journal, route goals and supply planner can all verify it.
  const journey=get('field_journey');
  if(get('field_start') && journey?.jeiInfo && get('field_notes')?.jeiInfo && get('field_goals')?.jeiInfo && get('field_logistics')){
    journey.jeiInfo['minecraft:ender_chest'][1]='途中用 /mozu trip status 查消耗和换装。回家先用 /mozu trip return 看净变化，确认收队再卸货。';
    journey.jeiInfo['minecraft:ender_chest'][3]='在 /mozu trip log 点快补，按现有穿戴和随身材料补同程缺口。亲自开箱才取货。';
    journey.jeiInfo['minecraft:barrel'][1]='用 /mozu trip pack 看眼下能做的一步，悬停查随身缺项。点备料明细查工具与做法，快补需亲自开桶。';
    journey.tooltips['minecraft:ender_chest'][0]='从途中余量或回程记录点快补，亲自开箱补一次。';
    if(get('base_depot') && get('station_demand') && get('task_lists')){
      journey.jeiInfo['minecraft:barrel'][1]='用 /mozu trip pack 看下一步，悬停查缺项。回程在 /mozu trip log 点查在途，盘点后只跟踪分给自己的封包。快补扣除待收量。';
      journey.jeiInfo['minecraft:ender_chest'][3]='在 /mozu trip log 点快补，亲自开箱补未发的缺口。跟踪的货请拆进「远征补给」桶，点开桶收货分批领。取消余单只停止跟踪。';
    }
  }
  const food=get('field_rations'),choices=get('milestone_choices');
  const recipes=food?.rations.map(r=>'ration_'+r.mode)??[];
  for(const id of recipes)assert.equal(food.recipes[id].type,'minecraft:crafting_shaped');
  const data=path.resources={},lang=path.lang={zh_cn:{},en_us:{}};
  const parents=new Set(['root']);
  for(const {id,parent,icon,zh,en,xp,objectives} of path.entries){
    if(id==='provision' && !food)continue;
    assert(parents.has(parent) && !parents.has(id) && /^[a-z_]+$/.test(id),id);
    parents.add(id);
    const title='advancement.expedition.progression.'+id+'.title',desc=title.slice(0,-5)+'desc';
    for(const [locale,lines] of [['zh_cn',zh],['en_us',en]]){
      assert(lines[0] && lines[1]);
      lang[locale][title]=lines[0];
      lang[locale][desc]=lines[1];
    }
    const criteria={};
    for(const [key,items] of Object.entries(objectives)){
      criteria[key]=criterion(key,key==='ration'?recipes.map(r=>'kubejs:expedition_'+r):items);
    }
    assert(Number.isInteger(xp) && xp>=0 && xp<=10);
    const rewards=xp?{experience:xp}:{};
    if(id==='handwork' && food)rewards.recipes=recipes.map(r=>'expedition:'+r);
    data[directory+id+'.json']={parent:base+parent,
      display:{icon:{item:icon},title:{translate:title},description:{translate:desc},
        frame:'task',show_toast:id!=='hearth',announce_to_chat:false},
      criteria,requirements:Object.keys(criteria).map(k=>[k]),...(xp?{rewards}:{})};
  }
  if(!choices)return;
  const anvil=get('arcane_tempering');
  const depart=get('field_departure');
  if(depart&&get('field_start')){
    depart.jeiInfo['minecraft:spyglass'][1]='点「看穿戴」查装备影响。长途先将基础量翻倍，再按已穿装备调整。';
    depart.jeiInfo['minecraft:sea_lantern'][2]='潜水头盔接气且储气至少一半，可少备一份水肺，至少留一份。呼吸与水下速掘不供气。';
  }
  if(anvil&&get('field_start'))anvil.guidePages=anvil.guidePages.map(page=>page.startsWith('秘艺强化\n')?
    ['秘艺强化','/mozu path master use','查余料，主手拿防具。','/mozu gear enhance','先记录。左甲右料，不改名。取件后拿回主手。','/mozu gear compare','十分钟内比用料和经验。',...(depart?['穿好再看出发清单。','/mozu trip dive gear']:[])].join('\n'):page);
  // Keep historical choices byte-for-byte stable for older components and existing installations.
  data['kubejs/data/expedition/expedition_exchange/field_path.json']={
    schema:1,craft:base+'handwork',...(food?{works:base+'provision'}:{})};
  choices.guidePages=choices.guidePages.map(page=>{
    if(page.startsWith('挑选补给\n'))return !quiet
      ?'挑选补给\n\n/mozu rewards 查缺项。初次工业加工、从田里到工坊任选一条，领工坊起步补给。\n\n装备和材料二选一，按回车确认。每人每行限领一次。满包可重试。固定奖励照发。'
      :'挑选补给\n\n/mozu rewards 看补给。点「条件」查下一步，点「全部路线」看其他做法。\n\n初次工业加工、从田里到工坊共用一份。装备材料二选一，回车确认。满包可重试。固定奖励照发。';
    if(page.startsWith('成熟工坊\n'))return ['成熟工坊',
      !get('field_start')?'/mozu path mid 比路线。':get('career_orders')&&get('field_market')?'/mozu path mid 查工位、问价。':'/mozu path mid 查工位。',
      '同格 4 个稳定织物，另带 1 个暗金属锭。再任选一项，顺序不限。',
      '机电合流 · 电子管和铁或钢机械零件。','秘艺入门 · 裂隙珍珠和宝石切割台或回收台。',
      ...(food?['远行前夜 · 黄铜机壳、坚韧布料，吃一份行粮。']:[])].join('\n');
    if(page.startsWith('三条高阶路线\n'))return ['三条高阶路线','工业巅峰、星线与合金、符石与秘宝任选一条，共用一份补给。',
      '/mozu path master',get('field_start')&&get('set_service')?'下一步，急修先留料。':'点「下一步」查工位。',
      ...(get('relic_forging')?['/mozu forge fill routes',get('precision_supply')?'以太、维修与机械师供货':'查以太、维修和加工。']:[]),
      ...(get('field_departure')?['/mozu trip source',...(get('field_journey')?['记下目标，取件后自动核对','/mozu trip next']:[]),...(get('base_depot')&&get('field_journey')?
        ['确认后开「工坊备料」桶']:['按缺料查去处。'])]:[])].join('\n');
    return page;
  });
}
// Keep page identities, one-based navigation and the original one-time grant.
function opening(book){
  const pages=new Map([
    ['上手建议','上手建议\n\n/mozu start 看手边能做的事。四块木板做工作台，做好先放下。没煤时用木板作燃料，把原木烧成木炭。\n\n记下落脚点，封好缺口。先照亮住处，再留一些火把给路上。'],
    ['探索注意','探索注意\n\n/mozu start door 查随身照明、旅粮、垫脚方块和空位。备好退路，先找出口。不要在口袋里试睡。\n\n首次探索按实际落地登记。奖励门和掉进边狱都不计入。'],
    ['补给来源','补给来源\n\n村庄、神殿和失落城市的建筑里可能有补给。\n\n/mozu start kit 查补给用途。九份暗金属碎片摆满工作台，合成一堆再送进高炉。\n\n没记行程用 /mozu start sort。点「怎么花」，先记现状，收好后看结果。']
  ]);
  book.guidePages=book.guidePages.map(page=>{
    if(page.startsWith('初次进入\n'))return page.replace('带光源，记好基地坐标。','/mozu start 从空手到进门');
    return pages.get(page.split('\n',1)[0])??page;
  });
}
function audit(built,{modules},knownItems){
  const active=!!(modules.field_path && modules.progression);
  const food=!!modules.field_rations;
  const read=file=>JSON.parse(built.files.get(file).content);
  const expected={hearth:['light','meal'],harvest:['plot','eat'],fair:['emerald','trade'],
    handwork:['fiber','alloy'],provision:['cloth','casing','ration'],survey:['kit','find']};
  for(const [id,keys] of Object.entries(expected)){
    const file=directory+id+'.json';
    const enabled=active && (id!=='provision'||food);
    assert.equal(built.files.has(file),enabled,id);
    if(!enabled)continue;
    const a=read(file);
    assert(built.files.has(directory+a.parent.slice(base.length)+'.json'));
    assert.deepEqual(a.requirements,keys.map(key=>[key]));
    assert.deepEqual(Object.keys(a.criteria),keys);
    assert.equal(a.display.announce_to_chat,false);
    for(const lang of ['zh_cn','en_us']){
      const table=read('kubejs/assets/expedition/lang/'+lang+'.json');
      for(const key of ['title','description'])assert(table[a.display[key].translate],id);
    }
    const check=item=>assert(item.startsWith('minecraft:') || knownItems.has(item),item);
    check(a.display.icon.item);
    for(const [key,row] of Object.entries(a.criteria)){
      if(key==='trade'){assert.deepEqual(row,{trigger:'minecraft:villager_trade'});continue;}
      const eat=key==='eat'||key==='ration';
      assert.equal(row.trigger,'minecraft:'+(eat?'consume_item':'inventory_changed'));
      const choices=eat?row.conditions.item.items:row.conditions.items[0].items;
      assert(choices.length);
      choices.forEach(check);
    }
    assert.deepEqual(Object.keys(a.rewards||{}),id==='hearth'?[]:id==='handwork'&&food?['experience','recipes']:['experience']);
    if(a.rewards)assert(a.rewards.experience>0 && a.rewards.experience<=10);
    if(id==='handwork' && food){
      const outputs=a.rewards.recipes.map(recipe=>read('kubejs/data/expedition/recipes/'+recipe.slice(11)+'.json').result.item);
      assert.equal(outputs.length,4);
      assert.deepEqual(outputs,read(directory+'provision.json').criteria.ration.conditions.item.items);
    }
  }
  const link='kubejs/data/expedition/expedition_exchange/field_path.json';
  assert.equal(built.files.has(link),!!(active && modules.milestone_choices));
  if(built.files.has(link))assert.deepEqual(read(link),{schema:1,craft:base+'handwork',...(food?{works:base+'provision'}:{})});
  if(modules.milestone_choices){
    const {nodes}=read('kubejs/data/expedition/expedition_exchange/choices.json');
    const requirements=id=>nodes.find(node=>node.id===id).requirements;
    assert.deepEqual(requirements('craft'),[[base+'early_crafting']]);
    assert.deepEqual(requirements('works'),[[base+'mid_processing'],[base+'assembly']]);
  }
}
module.exports={expand,audit,opening};
