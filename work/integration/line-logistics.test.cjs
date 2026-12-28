'use strict';
const test=require('node:test'),assert=require('node:assert/strict');
const {layout,load,check}=require('./line-logistics.cjs');
const ie='immersiveengineering:',mc='minecraft:';
const stack=(Slot,id,Count)=>({Slot,id,Count});
const hopper=(...Items)=>({id:mc+'hopper',Items});
const barrel=(FluidName,Amount)=>({id:ie+'metalbarrel',tank:Amount?{FluidName,Amount}:{}});
const water=mc+'water',concrete=ie+'concrete';

function steel(){
  const tools=[23,24,25].map(n=>({...stack(n,ie+'graphite_electrode',1),tag:{graphDmg:0}}));
  const a={master:{id:ie+'arc_furnace_master',inventory:{Size:26,Items:tools},processor:[],energy:{energy:0}},
    feed:[hopper(stack(0,mc+'iron_ingot',2),stack(1,ie+'dust_coke',2))],
    output:[hopper(stack(0,mc+'stone',64))],water:[],concrete:[]};
  const b=structuredClone(a);
  b.feed=[hopper()];b.master.inventory.Items.push(stack(0,mc+'iron_ingot',1),stack(14,ie+'dust_coke',1),
    stack(22,ie+'slag',1));
  b.master.inventory.Items.slice(0,3).forEach(s=>s.tag.graphDmg=430);
  b.master.processor.push({recipe:ie+'arcfurnace/steel',process_processTick:30,process_inputSlots:[0,12,13,14,15],
    process_inputAmounts:[1,0,0,1,0],seed:'4'});
  b.output[0].Items.push(stack(1,ie+'ingot_steel',1));
  const c=structuredClone(a);
  c.master.inventory.Items.forEach(s=>s.tag.graphDmg=800);
  c.feed=[hopper()];c.output=[hopper(stack(0,ie+'slag',2),stack(1,ie+'ingot_steel',2))];
  return [a,b,structuredClone(b),c];
}

function mix(){
  const a={master:{id:ie+'mixer_master',inventory:{Size:8,Items:[]},processor:[],tank:{fluids:[]},
      'expedition_exchange:mixer_energy':{energy:3}},
    feed:[hopper(stack(0,mc+'sand',2),stack(1,ie+'slag_gravel',1),stack(2,mc+'clay_ball',1))],
    output:[],water:[barrel(water,500)],concrete:[barrel()]};
  const b=structuredClone(a);
  b.master.inventory.Items=b.feed[0].Items.splice(0);
  b.master.processor.push({recipe:ie+'mixer/concrete',process_processTick:120,process_inputSlots:[0,1,2],process_inputTanks:[0]});
  b.master.tank.fluids=[{FluidName:water,Amount:380},{FluidName:concrete,Amount:40}];
  b.water=[barrel()];b.concrete=[barrel(concrete,80)];
  const c=structuredClone(a);
  c.feed=[hopper()];c.water=[barrel()];c.concrete=[barrel(concrete,500)];
  return [a,b,structuredClone(b),c];
}

test('negative chunk coordinates, repeated endpoints and limited public output',()=>{
  const p={master:[-1,64,0],feed:[[-16,64,1]],output:[[0,64,0]]};
  assert.deepEqual(layout(p),{feed:false,output:true});
  assert.equal(load(p,(x,y,z)=>x).feed[0],-16);
  assert.throws(()=>layout({...p,water:[p.master]}));
  assert.throws(()=>layout({...p,feed:[[1,64,1],[1,64,1]]}));
  assert.throws(()=>layout({...p,feed:[[1,2,0.1]]}));
  assert.throws(()=>layout({...p,other:[]}));
});

test('split steel deliveries survive full output, mixed hopper and non-stock cooldown changes',()=>{
  const frames=steel();
  frames[2].feed[0].TransferCooldown=3;
  assert.deepEqual(check(...frames),{machine:'arc',runs:2,haltedJobs:1,retainedAtStop:1,
    deliveredAtStop:1,delivered:4,unit:'items',recipeFE:409600,wear:800});
});

test('missing, duplicated, imported, misrouted or unpaid steel cannot balance',()=>{
  for(const mutate of [
    f=>f[3].output[0].Items[0].Count--,
    f=>f[3].output[0].Items[1].Count++,
    f=>f[3].output[0].Items[1].Slot=0,
    f=>f[0].feed[0].Items[0].tag={name:'renamed'},
    f=>f[0].feed[0].LootTable='unresolved',
    f=>f[3].master.inventory.Items[1].tag.graphDmg--,
    f=>f[1].master.processor[0].process_inputAmounts[3]=0,
    f=>f[2].output[0].Items[1].Slot=4,
    f=>f[3].master.inventory.Items.push({...f[3].output[0].Items.pop(),Slot:17}),
    f=>f[3].feed[0].Items.push(stack(0,ie+'ingot_steel',1)),
    f=>f[0].master.inventory.Items.push(f[0].feed[0].Items.shift())
  ]){const frames=steel();mutate(frames);assert.throws(()=>check(...frames));}
});

test('concrete conservation includes the partial conversion, external receiver and idle reload',()=>{
  const frames=mix();
  frames[2].master.processor[0].process_inputAmounts=[];
  assert.deepEqual(check(...frames),{machine:'mixer',runs:1,haltedJobs:1,retainedAtStop:40,
    deliveredAtStop:80,delivered:500,unit:'mB',recipeFE:3000});
});

test('wrong fluid, one mB leakage, extra supply, shifted charge and conversion drift are rejected',()=>{
  for(const mutate of [
    f=>f[1].concrete[0].tank.FluidName=water,
    f=>f[1].master.tank.fluids[0].Amount--,
    f=>f[0].water[0].tank.Amount++,
    f=>f[2].master['expedition_exchange:mixer_energy'].energy--,
    f=>f[2].master.processor[0].process_processTick++,
    f=>f[3].concrete[0].tank.Amount++,
    f=>f[2].master.processor[0].process_inputAmounts=[2,1,1],
    f=>f[3].concrete[0].tank.Tag={custom:1},
    f=>f[0].feed[0].Items[0].Count--,
    f=>f[1].water=[]
  ]){const frames=mix();mutate(frames);assert.throws(()=>check(...frames));}
});

// Minimal region fixtures run through the production decoder, including null-prototype
// NBT compounds, signed coordinates, long job seeds, byte slots and input int arrays.
function region(x,blocks){
  const parts=[];
  const byte=n=>parts.push(Buffer.from([n]));
  const int=n=>{const b=Buffer.alloc(4);b.writeInt32BE(n);parts.push(b);};
  const str=v=>{const bytes=Buffer.from(v);assert(bytes.length<256);byte(0);byte(bytes.length);parts.push(bytes);};
  function compound(obj){
    for(const [name,v] of Object.entries(obj)){
      const id=name==='seed'?4:typeof v==='string'?8:typeof v==='number'?
        (['Slot','Count'].includes(name)?1:3):Array.isArray(v)?(name.startsWith('process_input')?11:9):10;
      byte(id);str(name);
      switch(id){
        case 1:byte(v);break;
        case 3:int(v);break;
        case 4:int(0);int(Number(v));break;
        case 8:str(v);break;
        case 9:byte(10);int(v.length);v.forEach(compound);break;
        case 10:compound(v);break;
        case 11:int(v.length);v.forEach(int);break;
      }
    }
    byte(0);
  }
  byte(10);str('');compound({xPos:x,zPos:0,Status:'minecraft:full',block_entities:blocks});
  const bytes=require('node:zlib').deflateSync(Buffer.concat(parts));
  assert(bytes.length+5<=4096);
  const data=Buffer.alloc(12288);
  data.writeUInt32BE(0x201,(x&31)*4);data.writeUInt32BE(bytes.length+1,8192);
  data[8196]=2;bytes.copy(data,8197);
  return data;
}

for(const [fixture,expected] of [[steel,4],[mix,500]]){
  test('four closed region copies through the CLI: '+fixture.name,t=>{
    const fs=require('node:fs'),path=require('node:path'),os=require('node:os');
    const root=fs.mkdtempSync(path.join(os.tmpdir(),'mozu-closed-line-'));
    const files=[],dirs=[root];
    t.after(()=>{
      for(const f of files)fs.unlinkSync(f);
      for(const d of dirs.reverse())fs.rmdirSync(d);
    });
    const write=(file,body)=>{fs.writeFileSync(file,body,{flag:'wx'});files.push(file);return file;};
    const plan={master:[-1,64,0],feed:[[0,64,0]],...(fixture===steel?
      {output:[[1,64,0]]}:{water:[[1,64,0]],concrete:[[2,64,0]]})};
    const file=write(path.join(root,'plan.json'),JSON.stringify(plan));
    const frames=fixture();
    const worlds=frames.map((s,i)=>{
      const dir=path.join(root,String(i)),area=path.join(dir,'region');
      for(const p of [dir,area]){fs.mkdirSync(p);dirs.push(p);}
      const blocks=[...s.feed,...s.output,...s.water,...s.concrete].map((b,x)=>({x,y:64,z:0,...b}));
      s.feed[0].Items.forEach(st=>st.tag={});
      write(path.join(area,'r.-1.0.mca'),region(-1,[{x:-1,y:64,z:0,...s.master}]));
      write(path.join(area,'r.0.0.mca'),region(0,blocks));
      return dir;
    });
    const run=paths=>require('node:child_process').spawnSync(process.execPath,
      [require.resolve('./line-logistics.cjs'),file,...paths],{encoding:'utf8'});
    const result=run(worlds);
    assert.equal(result.status,0,result.stderr);
    const report=JSON.parse(result.stdout);
    assert.deepEqual(report.across,{feed:true,output:true});
    assert.equal(report.delivered,expected);
    assert(!result.stdout.includes(root));
    const invalid=run([worlds[0],worlds[1],worlds[1],worlds[3]]);
    assert.equal(invalid.status,1);
    assert.equal(invalid.stdout,'');
    assert(!invalid.stderr.includes(root));
  });
}
