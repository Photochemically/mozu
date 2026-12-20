'use strict';
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {spawnSync}=require('node:child_process');
const {createHash}=require('node:crypto');
function runPolicy(source,lines) {
  const bridge=path.resolve(__dirname,'../../bridge');
  const cache=process.env.GRADLE_USER_HOME||path.resolve(bridge,'../gradle-cache');
  const gson=process.env.MOZU_GSON_JAR||path.join(cache,'caches/modules-2/files-2.1/com.google.code.gson/gson/2.10.1',
    'b3add478d4382b78ea20b1671390a858002feb6c','gson-2.10.1.jar');
  assert.equal(createHash('sha256').update(fs.readFileSync(gson)).digest('hex'),
    '4241c14a7727c34feea6507ec801318a3d4a90f070e4525681079fb94ee4c593','gson-2.10.1');
  const classes=path.join(bridge,'build/classes/java/main');
  assert(fs.existsSync(path.join(classes,'dev/expedition/bridge/domain/ExteriorBudget.class')),'run :compileJava first');
  const cp=[classes,path.join(bridge,'src/main/resources'),gson].join(path.delimiter);
  const run=spawnSync(process.env.JAVA_HOME?path.join(process.env.JAVA_HOME,'bin','java'):'java',
    ['-Xmx256m','-cp',cp,source],{encoding:'utf8',input:lines.join('\n')+'\n',timeout:120000});
  if(run.error)throw run.error;
  assert.equal(run.status,0,run.stderr);
  return run.stdout.trim().split(/\r?\n/);
}
module.exports={runPolicy};
