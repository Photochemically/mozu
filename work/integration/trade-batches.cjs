'use strict';
// Whole lots, including spare stock. These are comparisons for specific production paths,
// not an optimizer or a global price for a player's time.
const assert=require('node:assert/strict');
const {batch,assemblyBill,contract,sources}=require('./economy.cjs');
const {shop}=require('./flow.cjs');
const {assemble}=require('./build.cjs');
const c='create:',ie='immersiveengineering:',v='minecraft:',dd='dimdoors:';
const native=(src,id)=>src.read('data/'+id.replace(':','/recipes/')+'.json');
function lots(qty,size){
  assert(Number.isSafeInteger(qty)&&qty>=0&&Number.isSafeInteger(size)&&size>0);
  const times=Math.ceil(qty/size);
  return {times,spare:size*times-qty};
}
function add(map,id,n){if(n)map[id]=(map[id]||0)+n;}
function requirements(recipe,qty,id) {
  const {components,result}=batch(recipe);
  assert.equal(result.item,id);
  const plan=lots(qty,result.count??1);
  const inputs={};
  for(const item of components)add(inputs,item,plan.times);
  return {inputs,...plan};
}
function stockTable(src,built,stock){
  const r=built.recipes,rows=[];
  const sales=stock.demand.filter(s=>s.job!=='all');
  const orders=stock.orders;
  function simulate(sale,name,times,discount,run){
    const goods=sale.goods.count*times,spent={},spare={},visits={};
    let fees=0,fe=0;
    add(spent,sale.support.item,(discount?1:sale.support.count)*times);
    function purchase(id,qty){
      const matches=orders.filter(o=>o.result.item===id);
      assert.equal(matches.length,1,id);
      const [o]=matches,plan=lots(qty,o.result.count);
      add(spent,o.input.item,plan.times*o.input.count);
      add(spare,id,plan.spare);
      visits[id]=Math.ceil(plan.times/o.uses);
      fees+=plan.times*(discount?1:o.emeralds);
    }
    function make(recipe,n,id,substitute={}){
      const plan=requirements(recipe,n,id);
      add(spare,id,plan.spare);
      if(recipe.energy)fe+=plan.times*recipe.energy;
      for(const [key,qty] of Object.entries(plan.inputs)){
        const sub=substitute[key];
        if(sub)sub(qty);else add(spent,key,qty);
      }
    }
    function coils(n){
      const id=ie+'wirecoil_copper',plan=lots(n,stock.lots.get(id));
      add(spare,id,plan.spare);
      fees+=plan.times; // best lot size per emerald, not a guaranteed price
    }
    run({make,purchase,coils,goods,spent,spare});
    const payout=times*sale.emeralds;
    return {name,times,discount,fees,fe,payout,net:payout-fees,spent,spare,visits};
  }
  function line(id,name,run){
    const candidates=sales.filter(d=>d.goods.item===id);
    assert.equal(candidates.length,1,id);
    const [sale]=candidates;
    for(const discount of [false,true])for(let n=1;n<=sale.uses;n++)
      rows.push(simulate(sale,name,n,discount,run));
  }
  const shaft=c+'shaft',large=c+'large_cogwheel',quartz=c+'polished_rose_quartz',
    sheet=c+'iron_sheet',hand=c+'brass_hand',tube=c+'electron_tube',part=ie+'component_iron';
  const buy=(purchase,id)=>n=>purchase(id,n);
  const craft=(make,id,recipe,sub)=>n=>make(recipe,n,id,sub);
  function produce(id,name,recipe){
    line(id,name,({goods,make})=>make(recipe,goods,id));
  }
  produce(c+'andesite_casing','casing',native(src,c+'item_application/andesite_casing_from_log'));
  line(large,'cogs',({goods,make})=>make(native(src,c+'crafting/kinetics/large_cogwheel'),goods,large,{
    [shaft]:craft(make,shaft,native(src,c+'crafting/kinetics/shaft'))}));
  for(const mode of ['blueprint','crafting','mechanical']){
    const recipe=mode==='mechanical'?r.mechanical_iron:native(src,ie+mode+'/component_iron');
    line(part,'components_'+mode,({goods,make,purchase})=>make(recipe,goods,part,{'#forge:plates/iron':buy(purchase,sheet)}));
  }
  produce(part,'components_scrap',r.bill_component_iron);
  line(ie+'plate_iron','iron',({goods,make,purchase})=>make(r.finish_plate_iron,goods,ie+'plate_iron',{[sheet]:buy(purchase,sheet)}));
  line(ie+'plate_copper','copper',({goods,make,coils})=>make(r.press_scrap_copper,goods,ie+'plate_copper',{
    '#forge:nuggets/copper':craft(make,ie+'nugget_copper',r.recover_wirecoil_copper,{[ie+'wirecoil_copper']:coils})}));
  line(c+'whisk','whisk',({goods,make,purchase})=>make(native(src,c+'crafting/kinetics/whisk'),goods,c+'whisk',{
    '#forge:plates/iron':buy(purchase,sheet)}));
  line(tube,'tubes',({goods,make,purchase})=>make(native(src,c+'crafting/materials/electron_tube'),goods,tube,{
    '#forge:plates/iron':buy(purchase,sheet),[quartz]:buy(purchase,quartz)}));
  produce(tube,'tubes_scrap',r.bill_electron_tubes);
  line(hand,'hand',({goods,make,purchase})=>make(native(src,c+'crafting/kinetics/brass_hand'),goods,hand,{
    '#forge:plates/brass':buy(purchase,c+'brass_sheet')}));
  line(hand,'funnel',({goods,make,purchase})=>make(r.bill_brass_hand,goods,hand,{
    [c+'brass_nugget']:craft(make,c+'brass_nugget',r.recycle_brass_funnel,{[c+'brass_funnel']:buy(purchase,c+'brass_funnel')})}));
  produce(dd+'stable_fabric','fabric',r.press_stable_fabric);
  line(ie+'hemp_fiber','hemp',({goods,make,spent})=>{
    const n=spent[v+'string'];delete spent[v+'string'];
    make(native(src,ie+'crafting/string'),n,v+'string',{'#forge:fiber_hemp':q=>add(spent,ie+'hemp_fiber',q)});
    add(spent,ie+'hemp_fiber',goods);
  });
  assert.equal(sales.length,10);
  for(const row of rows){
    assert(Object.keys(row.spent).length>0,'no external input '+row.name);
    if(row.fees>0 && row.net>0){
      assert.equal(row.name,'hand','unexpected margin '+row.name);
      assert(row.discount && row.net<=row.times);
      for(const [id,n] of [[c+'brass_nugget',36],[c+'andesite_alloy',1],[v+'redstone',1]])
        assert.equal(row.spent[id],n*row.times);
    }
  }
  return rows;
}

function clocks(src){
  const seq=native(src,c+'sequenced_assembly/precision_mechanism');
  const inputs=assemblyBill(seq);
  const byproduct=seq.results.filter(s=>s.item===v+'clock');
  assert.deepEqual(byproduct,[{item:v+'clock'}]);
  assert(seq.results.every(r=>Number.isFinite(r.chance??1)&&(r.chance??1)>0));
  const weight=seq.results.reduce((n,s)=>n+(s.chance??1),0);
  const salvage=native(src,'silentgear:salvaging/clock');
  assert.deepEqual(salvage.ingredient,{item:v+'clock'});
  assert.deepEqual(salvage.results,[{count:4,item:v+'gold_ingot'},{item:v+'redstone'}]);
  const perAttempt={};
  for(const x of inputs)add(perAttempt,x.item||'#'+x.tag,x.count??1);
  // Gross inputs to independent attempts. Other rolls remain byproducts; no resale credit.
  return {weight,perAttempt,meanForOne:Object.fromEntries(Object.entries(perAttempt).map(([k,n])=>[k,n*weight])),
    otherOutputs:seq.results.filter(s=>s.item!==v+'clock').map(s=>({item:s.item,weight:s.chance??1}))};
}

function audit(src=sources(),built=assemble()){
  const stock=shop(src,built);
  for(const metal of ['iron','brass'])assert(src.tags['forge:plates/'+metal].includes(c+metal+'_sheet'));
  assert(src.tags['forge:nuggets/copper'].includes(ie+'nugget_copper'));
  assert(src.tags['forge:fiber_hemp'].includes(ie+'hemp_fiber'));
  return {rows:stockTable(src,built,stock),clock:clocks(src)};
}
if(require.main===module)console.log(JSON.stringify(audit(),null,2));
module.exports={lots,requirements,stockTable,clocks,audit};
