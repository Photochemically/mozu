'use strict';
// Read-only, generated outside the install bundle for a single isolated login.
// An absent result is never treated as evidence of an empty recipe pool.
const fs=require('node:fs'),assert=require('node:assert/strict'),crypto=require('node:crypto');
const ie='immersiveengineering:',mc='minecraft:';
function samples(){
  const rows=[];
  const add=(kind,input,...expected)=>rows.push({kind,input,expected});
  for(const w of ['horizontal','vertical','packaged']){
    const board='treated_wood_'+w;
    add('saw',ie+board,ie+'sawmill/'+board+'_slab',800,[ie+'slab_'+board,2],[],[]);
    add('saw',ie+'stairs_'+board,ie+'sawmill/'+board+'_stairs',1600,[ie+board,1],[],[[ie+'dust_wood',1]]);
  }
  add('saw',mc+'oak_log',ie+'sawmill/oak_log',1600,[mc+'oak_planks',6],[[ie+'dust_wood',1]],[[ie+'dust_wood',1]]);
  add('oven',mc+'oak_log',ie+'cokeoven/charcoal',900,[mc+'charcoal',1],250);
  add('oven',mc+'coal',ie+'cokeoven/coke',1800,[ie+'coal_coke',1],500);
  add('oven',mc+'coal_block',ie+'cokeoven/coke_block',16200,[ie+'coke',1],5000);
  add('fuel',mc+'charcoal',300);
  add('fuel',ie+'coal_coke',1200);
  add('fuel',ie+'coke',12000);
  add('crusher',ie+'slag',ie+'crusher/slag',1600,[ie+'slag_gravel',1],[]);
  add('crusher',ie+'slag_gravel',ie+'crusher/gravel',1600,[mc+'sand',1],[[[mc+'flint',1],100000]]);
  add('crusher',ie+'coke',ie+'crusher/coke_block',4800,[ie+'dust_coke',9],[]);
  add('crusher',ie+'coal_coke',ie+'crusher/coke',2400,[ie+'dust_coke',1],[]);
  for(const type of ['saw','crusher','oven','arc'])add(type,ie+'sawblade',null);
  return rows;
}

// Serialized for Rhino. Never use getActualItemOutputs(), roll a probability or call a machine tick.
function observe(event,requests,stamp){
  console.info('[MOZU_SUPPLY_BEGIN] '+stamp);
  const level=event.server.overworld();
  const api='blusunrize.immersiveengineering.api.crafting.';
  const Saw=Java.loadClass(api+'SawmillRecipe');
  const Oven=Java.loadClass(api+'CokeOvenRecipe');
  const Fuel=Java.loadClass(api+'BlastFurnaceFuel');
  const Crusher=Java.loadClass(api+'CrusherRecipe');
  const Arc=Java.loadClass(api+'ArcFurnaceRecipe');
  const Empty=Java.loadClass('net.minecraft.core.NonNullList');
  const stack=s=>[String(s.id),s.getCount()];
  function outputs(list,random){
    const values=[];
    for(let i=0;i<list.size();i++){
      var x=list.get(i);
      values.push(random?[stack(x.stack().get()),Math.round(x.chance()*1000000)]:stack(x.get()));
    }
    return values;
  }
  function read(kind,item){
    const input=Item.of(item);
    if(input.isEmpty()||String(input.id)!==item)throw Error('Unknown sample '+item);
    if(kind==='fuel')return [Fuel.getBlastFuelTime(level,input)];
    let r=null;
    if(kind==='saw')r=Saw.findRecipe(level,input);
    if(kind==='oven')r=Oven.findRecipe(level,input);
    if(kind==='crusher')r=Crusher.findRecipe(level,input);
    if(kind==='arc')r=Arc.findRecipe(level,input,Empty.withSize(4,Item.of('minecraft:air')));
    if(r==null)return [null];
    const id=String(r.getId());
    if(kind==='arc')return [id];
    if(kind==='oven')return [id,r.time,stack(r.output.get()),r.creosoteOutput];
    if(kind==='saw')return [id,r.getTotalProcessEnergy(),stack(r.output.get()),
      outputs(r.secondaryStripping,false),outputs(r.secondaryOutputs,false)];
    return [id,r.getTotalProcessEnergy(),stack(r.output.get()),outputs(r.secondaryOutputs,true)];
  }
  const rows=requests.map(q=>{
    try{return [q[0],q[1],read(q[0],q[1])];}
    catch(e){return [q[0],q[1],['lookup_failed']];}
  });
  console.info('[MOZU_SUPPLY_RESULT] '+JSON.stringify({stamp:stamp,rows:rows}));
}

const stamp=crypto.createHash('sha256').update(JSON.stringify(samples()))
  .update(observe.toString().replace(/\r/g,'')).digest('hex').slice(0,16);
function script(){
  const queries=samples().map(x=>[x.kind,x.input]);
  return '// Isolated workshop copy only. Remove after use.\nPlayerEvents.loggedIn(event => {\n  ('+
    observe.toString()+')(event,'+JSON.stringify(queries)+',"'+stamp+'");\n});\n';
}
function result(log){
  const start='[MOZU_SUPPLY_BEGIN] ',end='[MOZU_SUPPLY_RESULT] ';
  const [a,b]=log.split(/\r?\n/).filter(s=>s.includes(start)||s.includes(end)).slice(-2);
  assert(a?.endsWith(start+stamp)&&b?.includes(end),'no complete current supply session');
  const data=JSON.parse(b.slice(b.indexOf(end)+end.length));
  assert.equal(data.stamp,stamp);
  const expected=samples(),changes=[];
  assert(Array.isArray(data.rows)&&data.rows.length===expected.length);
  expected.forEach(({kind,input,expected},i)=>{
    const row=data.rows[i];
    assert(Array.isArray(row)&&row.length===3&&row[0]===kind&&row[1]===input&&Array.isArray(row[2]));
    if(!require('node:util').isDeepStrictEqual(row[2],expected))changes.push({kind,input,expected,observed:row[2]});
  });
  return {checked:expected.length,changes};
}
module.exports={samples,script,result};
if(require.main===module){
  const [mode,file,...extra]=process.argv.slice(2);
  assert(file&&!extra.length&&['--emit','--read'].includes(mode),'--emit NEW_FILE.js | --read latest.log');
  if(mode==='--emit'){
    assert(file.endsWith('.js'));
    fs.writeFileSync(file,script(),{flag:'wx'});
  }else{
    const report=result(fs.readFileSync(file,'utf8'));
    console.log(JSON.stringify(report,null,2));
    if(report.changes.length)process.exitCode=2;
  }
}
