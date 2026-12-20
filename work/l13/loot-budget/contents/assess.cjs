'use strict';
const assert=require('node:assert/strict'), fs=require('node:fs'), path=require('node:path');
const {scan}=require('./sources.cjs');
const {pricing}=require('../large/pricing.cjs');
const {verifyRecipes,verifyEffects}=require('./evidence.cjs');
const {evaluate}=require('./model.cjs');
const dest=path.join(__dirname,'results.json');
function build() {
  const prices=pricing(),proof={recipes:verifyRecipes(prices),effects:verifyEffects()};
  const sources=scan();
  return {prices,proof,sources,result:evaluate(sources,prices,proof)};
}
function format(data) {
  const {catalog,pieces,...summary}=data;
  const lines=(list)=>list.map(r=>'    '+JSON.stringify(r)).join(',\n');
  return JSON.stringify(summary,null,2).slice(0,-2)+',\n  "catalog": [\n'+lines(catalog)
    +'\n  ],\n  "pieces": [\n'+lines(pieces)+'\n  ]\n}\n';
}
module.exports={build,format};
if(require.main===module) {
  const args=process.argv.slice(2);
  assert(args.length===0 || args.length===1 && args[0]==='--write','Usage: node assess.cjs [--write]');
  const {result}=build(), output=format(result);
  if(args.length)fs.writeFileSync(dest,output);
  else assert.equal(fs.readFileSync(dest,'utf8').replaceAll('\r\n','\n'),output,'content assessment drift');
  console.log(result.totalBySource,result.totalByAction,'templates',result.pieces.length);
}
