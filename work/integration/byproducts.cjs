'use strict';
// Scenarios for the pinned recipes, not a general valuation of power, time or other villagers.
const assert=require('node:assert/strict');
const {assemble}=require('./build.cjs');
const {sources,batch}=require('./economy.cjs');
const {prices,offers,site}=require('./circular.cjs');
const {compareRoutes,settle}=require('./cross-market.cjs');
const ie='immersiveengineering:',mc='minecraft:',cr='create:';
const read=(src,id)=>src.read('data/'+id.replace(':','/recipes/')+'.json');
const woods=['horizontal','vertical','packaged'].map(s=>'treated_wood_'+s);
const prefix='kubejs/data/immersiveengineering/recipes/sawmill/';
const dust={output:{tag:'forge:dusts/wood'},stripping:false};

function lumber(src,built){
  const paths=woods.map(w=>prefix+w+'_slab.json');
  assert.deepEqual([...built.files.keys()].filter(k=>k.startsWith('kubejs/data/immersiveengineering/')).sort(),paths.sort());
  assert.deepEqual(src.tags['forge:dusts/wood'],[ie+'dust_wood']);
  assert.deepEqual(src.tags['forge:treated_wood'].slice().sort(),woods.map(w=>ie+w).sort());
  assert.deepEqual(src.tags['forge:treated_wood_slab'].slice().sort(),woods.map(w=>ie+'slab_'+w).sort());
  const text=Array.from(src.data.keys()).filter(k=>k.includes('/recipes/'));
  const blades=[],saws=[],returns=[];
  for(const path of text){
    const r=src.read(path);
    if(/immersiveengineering:sawblade|forge:sawblades/.test(JSON.stringify(r)))blades.push(path);
    if(r.type===ie+'sawmill')saws.push([path,r]);
    if(![mc+'crafting_shaped',mc+'crafting_shapeless',mc+'stonecutting'].includes(r.type))continue;
    const out=r.result?.item||r.result;
    if(typeof out!=='string')continue;
    // Direct homogeneous reversals. Count each occupied slot, including tag alternatives.
    const ins=r.pattern?[...r.pattern.join('').replaceAll(' ','')].map(c=>r.key[c]):r.ingredients||[r.ingredient];
    if(!ins.length)continue;
    const accepts=(x,id)=>Array.isArray(x)?x.some(i=>accepts(i,id)):x?.item===id||x?.tag&&src.tags[x.tag]?.includes(id);
    returns.push({out,n:r.result?.count??r.count??1,units:ins.length,path,test:id=>ins.every(x=>accepts(x,id))});
  }
  assert.deepEqual(blades,['data/immersiveengineering/recipes/crafting/sawblade.json']);
  assert.deepEqual(src.tags['forge:sawblades'],[ie+'sawblade']);
  assert.equal(saws.length,72);
  const loops=[];
  for(const [path,r] of saws){
    const inputs=[r.input].flat().map(i=>i.item);
    assert(inputs.length && inputs.every(Boolean) && r.result.item,path);
    for(const rev of returns){
      if(!inputs.includes(rev.out) || !rev.test(r.result.item))continue;
      const back=rev.n*(r.result.count||1);
      assert(back<=rev.units,'wood multiplication '+path);
      if(back===rev.units && r.secondaries.length)loops.push(path);
    }
  }
  assert.deepEqual(loops.sort(),paths.map(p=>p.slice('kubejs/'.length)).sort());
  for(const [i,w] of woods.entries()){
    const at=prefix+w+'_slab.json';
    const raw=src.read(at.slice('kubejs/'.length));
    assert.deepEqual(raw,{type:ie+'sawmill',energy:800,input:{item:ie+w},result:{item:ie+'slab_'+w,count:2},secondaries:[dust]});
    const patch=built.files.get(at);
    assert.deepEqual(patch.modules,['industrial_returns']);
    assert.deepEqual(JSON.parse(patch.content),{...raw,secondaries:[]},at);
    const craft=x=>batch(read(src,ie+'crafting/'+x));
    assert.deepEqual(craft(w+'_from_slab'),{components:Array(2).fill(ie+'slab_'+w),result:{item:ie+w}});
    assert.deepEqual(craft(w+'_from_'+woods[(i+2)%3].split('_').pop()),{components:[ie+woods[(i+2)%3]],result:{item:ie+w}});
    assert.deepEqual(craft('stairs_'+w),{components:Array(6).fill(ie+w),result:{item:ie+'stairs_'+w,count:4}});
    assert.deepEqual(read(src,ie+'sawmill/'+w+'_stairs'),{type:ie+'sawmill',energy:1600,
      input:{item:ie+'stairs_'+w},result:{item:ie+w},secondaries:[dust]});
  }
  const paper=read(src,ie+'crafting/paper_from_sawdust');
  assert.deepEqual(paper.ingredients,[...Array(4).fill({tag:'forge:dusts/wood'}),{type:ie+'fluid',amount:1000,tag:mc+'water'}]);
  assert.deepEqual(paper.result,{item:mc+'paper',count:2});
  return {saws:saws.length,directCycles:loops.length,patched:paths.length,bladeReferences:blades.length};
}

function chain(src){
  const native=k=>read(src,ie+k);
  const pack=(id,small,large)=>{
    assert.deepEqual(batch(read(src,id)),{components:Array(9).fill(small),result:{item:large}});
  };
  pack(mc+'coal_block',mc+'coal',mc+'coal_block');
  assert.deepEqual(batch(read(src,mc+'coal')),{components:[mc+'coal_block'],result:{item:mc+'coal',count:9}});
  assert.deepEqual(batch(native('crafting/coke_to_coal_coke')),{components:[ie+'coke'],result:{item:ie+'coal_coke',count:9}});
  const compact=batch(native('crafting/coal_coke_to_coke'));
  assert.deepEqual(compact.result,{item:ie+'coke'});
  assert.deepEqual(compact.components.sort(),[ie+'coal_coke',...Array(8).fill('#forge:coal_coke')].sort());
  const fuels={};
  for(const [id,input,result,time,creosote,tag,burn,product] of [
    ['charcoal',{tag:mc+'logs'},{item:mc+'charcoal'},900,250,'charcoal',300,mc+'charcoal'],
    ['coke',{item:mc+'coal'},{tag:'forge:coal_coke'},1800,500,'coal_coke',1200,ie+'coal_coke'],
    ['coke_block',{item:mc+'coal_block'},{tag:'forge:storage_blocks/coal_coke'},16200,5000,'storage_blocks/coal_coke',12000,ie+'coke']
  ]){
    assert.deepEqual(src.tags['forge:'+tag],[product]);
    const oven=native('cokeoven/'+id),fuel=native('blastfurnace/fuel_'+id);
    assert.deepEqual(oven,{type:ie+'coke_oven',input,result,time,creosote});
    assert.deepEqual(fuel,{type:ie+'blast_furnace_fuel',input:{tag:'forge:'+tag},time:burn});
    fuels[id]={oil:oven.creosote,time:oven.time,burn:fuel.time};
  }
  const blast=native('blastfurnace/steel'),block=native('blastfurnace/steel_block');
  assert.deepEqual(block,{type:ie+'blast_furnace',time:blast.time*9,input:{tag:'forge:storage_blocks/iron'},
    result:{tag:'forge:storage_blocks/steel'},slag:{base_ingredient:blast.slag,count:9}});
  const crush=(id,tag,result,energy,secondaries=[])=>{
    assert.deepEqual(native('crusher/'+id),{type:ie+'crusher',input:{tag:'forge:'+tag},result,energy,secondaries});
  };
  const powder={tag:'forge:dusts/coal_coke'};
  crush('coke','coal_coke',powder,2400);
  crush('coke_block','storage_blocks/coal_coke',{base_ingredient:powder,count:9},4800);
  crush('slag','slag',{item:ie+'slag_gravel'},1600);
  crush('gravel','gravel',{item:mc+'sand'},1600,[{chance:0.1,output:{item:mc+'flint'}}]);
  assert(src.tags['forge:gravel'].includes(ie+'slag_gravel'));
  for(const [name,source,out,n] of [['slag','slag','slag_gravel',1],['coal_coke','coal_coke','dust_coke',1],['coke_block','coke','dust_coke',9]]){
    const r=read(src,cr+'crushing/compat/immersiveengineering/'+name);
    assert.equal(r.type,cr+'crushing');
    assert.deepEqual(r.ingredients,[{item:ie+source}]);
    assert.deepEqual(r.results,[{item:ie+out,...(n===9?{count:9}:{})}]);
  }
  const wood=native('crafting/treated_wood_horizontal');
  assert.equal(wood.type,ie+'shaped_fluid');
  assert.deepEqual(wood.key.b,{type:ie+'fluid',amount:1000,tag:'forge:creosote'});
  assert.deepEqual(wood.key.w,{tag:mc+'planks'});
  assert.deepEqual(wood.pattern,['www','wbw','www']);
  assert.deepEqual(wood.result,{item:ie+'treated_wood_horizontal',count:8});
  const spout=read(src,cr+'filling/compat/immersiveengineering/treated_wood_in_spout');
  assert.equal(spout.type,cr+'filling');
  assert.deepEqual(spout.ingredients,[wood.key.w,{fluidTag:wood.key.b.tag,amount:125}]);
  assert.deepEqual(spout.results,[{item:wood.result.item}]);
  return {...fuels,steelTime:blast.time,oilPerBoard:spout.ingredients[1].amount};
}

// A cold batch with all fuel supplied on demand. Idle ticks spend existing heat, never draw
// another fuel item with no recipe. Do not treat retained heat as a refundable whole item.
function furnace(fuel,time,queue){
  assert(Number.isSafeInteger(fuel)&&fuel>0&&Number.isSafeInteger(time)&&time>0);
  let loaded=0,heat=0,waste=0,steel=0;
  for(const [ingots,idle] of queue){
    assert(Number.isSafeInteger(ingots)&&ingots>0&&ingots<=576);
    assert(Number.isSafeInteger(idle)&&idle>=0);
    const loss=Math.min(idle,heat);
    waste+=loss;
    heat-=loss;
    const required=time*ingots;
    const add=Math.max(0,Math.ceil((required-heat)/fuel));
    loaded+=add;
    steel+=ingots;
    heat+=add*fuel-required;
    assert(heat>=0&&heat<fuel);
  }
  assert.equal(loaded*fuel,heat+waste+steel*time);
  return {loaded,steel,slag:steel,waste,heat};
}

// Split the same coal stock before processing. Whole blocks and remaining coal never double count.
function distill(chain,coal,blocks,planks,spout){
  for(const n of [coal,blocks,planks])assert(Number.isSafeInteger(n)&&n>=0&&n<=4096);
  const loose=coal-blocks*9;
  assert(loose>=0);
  const oil=chain.coke.oil*loose+chain.coke_block.oil*blocks;
  const ticks=chain.coke.time*loose+chain.coke_block.time*blocks;
  const unit=spout?1:8;
  const boards=unit*Math.floor(Math.min(planks,oil/chain.oilPerBoard)/unit);
  return {blocks,loose,oil,ticks,boards,planksLeft:planks-boards,oilLeft:oil-boards*chain.oilPerBoard};
}

function buyers(stock){
  const result={};
  for(const [key,range] of [['treatedWood',[4,6]],['coalCoke',[8,16]]]){
    const hits=stock.filter(x=>x.key===key);
    assert.deepEqual(hits,[{key,range,mode:'EMERALD_FOR_ITEM',uses:16,xp:2,multiplier:.05}]);
    result[key]=[range[0],Math.ceil(range[0]/2)];
  }
  return result;
}

// Price risk over pooled batches, keeping metals separate. 54 units = one emerald.
// Steel 2 ingots/emerald, Al 3 wires/emerald, Cu and electrum worst case 1 wire/emerald.
// Even if all 9-grain batches can be sold fractionally the bound must stay below cost.
function scrap(src,built,stock){
  const {lots}=prices(src,stock);
  site(src,built,stock);
  const {rows}=compareRoutes(src,built);
  settle(rows);
  const factor={steel:3,aluminum:4,copper:12,electrum:12};
  const result=[];
  for(const [item,lot] of lots){
    const [r,...others]=Object.values(built.recipes).filter(r=>r.type===cr+'crushing'&&r.ingredients[0].item===item);
    assert(r && !others.length,item);
    const bill={};
    for(const out of r.results){
      const m=out.item.slice((ie+'nugget_').length);
      assert(Object.hasOwn(factor,m) && !bill[m]);
      assert.deepEqual(out,{item:ie+'nugget_'+m,count:out.count});
      bill[m]=lot*out.count;
    }
    const units=Object.entries(bill).reduce((n,[m,g])=>n+factor[m]*g,0);
    assert(units<54,item+' exceeds the discounted buyback bound');
    let peak=0;
    for(let n=1;n<=64;n++){
      let receipts=0;
      for(const [m,g] of Object.entries(bill)){
        const available=n*g;
        receipts+=m==='steel'?Math.floor(available/18):Math.floor(Math.floor(available/9)*2/(m==='aluminum'?3:1));
      }
      assert(receipts<n && receipts*54<=n*units,item);
      peak=Math.max(peak,receipts/n);
    }
    result.push({item,lot,bill,units,peak});
  }
  return result;
}

// Pinned 0.13 field samples: the eight single rods/wires gave four grains each, with empty
// additive slots. Model a repeat of that sample; never infer a live recipe from an item name.
function refeed(grains,pressCost,grainsPerForm=4){
  assert(Number.isInteger(grains)&&grains>0&&grains<=4096);
  assert(Number.isInteger(pressCost)&&pressCost>0);
  assert(Number.isInteger(grainsPerForm)&&grainsPerForm>=0&&grainsPerForm*2<9,'non-decreasing metal loop');
  let left=grains,passes=0,batches=0;
  while(left>=9){
    const n=Math.floor(left/9);
    left=left%9+2*n*grainsPerForm;
    passes++;
    batches+=n;
  }
  assert.equal(left+batches*(9-2*grainsPerForm),grains);
  return {left,passes,batches,pressFE:batches*pressCost,arcFE:batches*2*51200,wearPerElectrode:batches*2*100};
}
function audit(src=sources(),built=assemble(),stock=offers(src)){
  const wood=lumber(src,built),supply=chain(src),prices=buyers(stock);
  const market=scrap(src,built,stock);
  const loose=distill(supply,9,0,40,true),packed=distill(supply,9,1,40,true);
  const continuous=furnace(supply.coke_block.burn,supply.steelTime,[[9,0],[1,0]]);
  const idle=furnace(supply.coke_block.burn,supply.steelTime,[[9,0],[1,1200]]);
  const reprocessed=refeed(64,built.recipes.press_wire_steel.energy);
  return {wood,prices,loose,packed,continuous,idle,reprocessed,market};
}
module.exports={audit,lumber,chain,furnace,distill,buyers,scrap,refeed};
if(require.main===module)console.log(JSON.stringify(audit(),null,2));
