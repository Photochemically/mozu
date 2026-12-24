'use strict';
// Derive the reference independently of the exported observations. No registry or game launch.
const assert=require('node:assert/strict');
const {createHash}=require('node:crypto');
const {readFileSync}=require('node:fs');
const {join}=require('node:path');
const {archive,readNbt}=require('./audit-lib.cjs');
const jobs={engineer:'turntable',machinist:'craftingtable',electrician:'circuit_table',outfitter:'shader_banner',gunsmith:'workbench'};
const themes=['desert','plains','savanna','snowy','taiga'];
function random(seed,salt){
  // java.util.Random.nextInt, including the power of two path and signed rejection.
  const mult=0x5deece66dn,mask=(1n<<48n)-1n;
  assert.equal(BigInt.asIntN(64,BigInt(seed)).toString(),seed);
  let v=(BigInt(seed)^salt^mult)&mask;
  return bound=>{
    assert.ok(Number.isInteger(bound)&&bound>0&&bound<=2147483647);
    for(;;){
      v=(v*mult+11n)&mask;
      const bits=Number(v>>17n);
      if((bound&(bound-1))===0)return Math.floor(bound*bits/2147483648);
      if(bits-bits%bound+bound-1<=2147483647)return bits%bound;
    }
  };
}
function houseFor(job,seed){
  assert.ok(Object.hasOwn(jobs,job));
  return themes[random(seed,0x484f555345n)(5)]+'_'+job;
}
function cherry(seed){
  const roll=random(seed,0x504f434b45544cn)(100);
  const job=Object.keys(jobs)[random(seed,0x434845525259n)(5)];
  const map='dungeons_arise:'+(roll<70?'small_prairie_house':roll<90?'merchant_campsite':'monastery');
  return {map,job,house:houseFor(job,seed)};
}
let cache;
function reference(){
  if(cache)return cache;
  const rows=readFileSync(join(__dirname,'bridge/src/main/resources/field-v1.tsv'),'utf8').trim().split(/\r?\n/);
  const result=new Map();
  for(const isHouse of [false,true]){
    const pin=require('../mod-audit/manifest.json').find(p=>p.file.startsWith(isHouse?'ImmersiveEngineering-':'born_in_chaos_'));
    const file=process.env[isHouse?'MOZU_IE_JAR':'MOZU_BIC_JAR']||join(process.env.MOZU_MODS||'bridge/libs',pin.file);
    const jar=archive(file);
    assert.equal(jar.sha256,pin.sha256.toLowerCase(),'模组原件指纹不符');
    for(const row of rows){
      const [id,template,w,h,d,depth,hash,tier,cost]=row.split('\t');
      if(isHouse!==(tier==='0'))continue;
      const raw=jar.read('data/'+(isHouse?'immersiveengineering':'born_in_chaos_v1')+'/structures/'+template+'.nbt');
      assert.equal(createHash('sha256').update(raw).digest('hex'),hash,id);
      const n=readNbt(raw),job=isHouse?id.split('_')[1]:null;
      assert.deepEqual(n.size,[+w,+h,+d]);
      const station=[],crates=[],counts={};
      let stone;
      for(const b of n.blocks){
        const name=n.palette[b.state].Name;
        let key;
        if(isHouse&&name==='immersiveengineering:'+jobs[job]){key='STATION';station.push(b.pos);}
        else if(isHouse&&b.nbt?.id==='minecraft:bed')key='BED';
        else if(isHouse&&b.nbt?.id==='immersiveengineering:woodencrate'){key='CRATE';crates.push(b.pos);}
        else if(!isHouse&&name.startsWith('born_in_chaos_v1:tombstone_')){key='MEMORIAL';stone=name;}
        else if(!isHouse&&b.nbt?.Items?.length)key='STOCK';
        else if(/(?:_planks|_bricks|:bricks|_slab|sandstone|cobblestone|_log)$/.test(name)
             ||name==='immersiveengineering:treated_wood_horizontal')key='SHELL';
        if(key)counts[key]=(counts[key]||0)+1;
      }
      assert.ok(counts.SHELL>0);
      if(isHouse)assert.ok(station.length===(['electrician','gunsmith'].includes(job)?2:1)&&counts.BED===2&&crates.length===2);
      else assert.ok(counts.MEMORIAL===1&&counts.STOCK>0);
      result.set(id,{size:n.size,buried:+depth,job,station,crates,counts,stone,tier:+tier,cost:+cost});
    }
  }
  assert.equal(result.size,44);
  return cache=result;
}
module.exports={reference,houseFor,random,cherry};
