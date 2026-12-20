'use strict';
// Fixed-seed Luck 0 model. Pipe draws to the actual compiled rule, never reimplement it here.
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {spawnSync}=require('node:child_process');
const {createHash}=require('node:crypto');
const {sampler,random}=require('../large/draw.cjs');
const {results,resource,resolved}=require('./build.cjs');
const report=require(results),rules=require(resource);
const output=path.join(__dirname,'forecast.json');
const round=n=>Number(n.toFixed(4));
const trials=2048;
function calculate(){
  const bridge=path.resolve(__dirname,'../../bridge');
  const cache=process.env.GRADLE_USER_HOME||path.resolve(bridge,'../gradle-cache');
  const gson=process.env.MOZU_GSON_JAR||path.join(cache,'caches/modules-2/files-2.1/com.google.code.gson/gson/2.10.1',
    'b3add478d4382b78ea20b1671390a858002feb6c','gson-2.10.1.jar');
  assert.equal(createHash('sha256').update(fs.readFileSync(gson)).digest('hex'),
    '4241c14a7727c34feea6507ec801318a3d4a90f070e4525681079fb94ee4c593','gson-2.10.1');
  const classes=path.join(bridge,'build/classes/java/main');
  assert(fs.existsSync(path.join(classes,'dev/expedition/bridge/domain/ExteriorBudget.class')),'run :compileJava first');
  const {tables,variants}=resolved(),model=sampler(tables),alternatives=variants.map(t=>sampler(t));
  const ids=Object.keys(rules.unit36),index=new Map(ids.map((id,i)=>[id,i]));
  const lines=ids.map(id=>'+'+id),labels=[];
  for(const row of report.rows)for(let v=0;v<row.scenarios.length;v++) {
    const {id}=row,draw=(row.scenarios.length===1?model:alternatives[v])(id);
    const rng=random('exterior-v1',id,v);
    const scenario=row.scenarios.length===1?'base':v?'literature':'no_literature';
    lines.push('#'+rules.roots[id].hosts[0]+' '+id+' '+trials);
    labels.push({id,scenario});
    for(let i=0;i<trials;i++)lines.push(draw(rng).map(({id,count})=>{
      assert(index.has(id)&&count>0&&count<=64,id);
      return index.get(id)+' '+count;
    }).join(' '));
  }
  const cp=[classes,path.join(bridge,'src/main/resources'),gson].join(path.delimiter);
  const run=spawnSync(process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin','java'):'java',
    ['-Xmx256m','-cp',cp,path.join(__dirname,'Forecast.java')],{encoding:'utf8',input:lines.join('\n')+'\n',timeout:120000});
  if(run.error)throw run.error;
  assert.equal(run.status,0,run.stderr);
  const data=run.stdout.trim().split(/\r?\n/);
  assert.equal(data.length,labels.length);
  const rows=data.map((line,i)=>{
    const [n,a,b,x,y,changed,over,protectedOver,starHit,starHitAfter,stars,starsAfter,
      emptied,protectedSamples,alt,altChanged,altEmptied]=line.split(' ').map(Number);
    assert(n===trials&&a>=b&&b>=0&&x>=y&&changed<=over&&over<=n&&stars>=starsAfter);
    assert(alt>=0&&alt<=a&&altChanged<=changed&&altEmptied<=emptied);
    const r={...labels[i],mean:round(a/n/36),planned:round(b/n/36),p95:round(x/36),planned95:round(y/36),
      changed,over,protectedOver,protectedSamples,emptied,plus25:{mean:round(alt/n/36),changed:altChanged,emptied:altEmptied}};
    if(starHit)r.astral={starHit,starHitAfter,stars,starsAfter};
    return r;
  });
  return {schema:1,trials,rows};
}
if(require.main===module) {
  const data=calculate();
  if(process.argv[2]==='--write')fs.writeFileSync(output,JSON.stringify(data,null,2)+'\n');
  else assert.deepEqual(data,require(output));
  console.log('rolls',trials*data.rows.length);
  console.table(data.rows.sort((a,b)=>b.changed-a.changed).slice(0,8).map(x=>[x.id,x.mean,x.planned,x.p95,x.planned95,x.changed]));
  for(const r of data.rows.filter(x=>x.astral))console.log(r.id,r.astral);
}
module.exports={output,calculate};
