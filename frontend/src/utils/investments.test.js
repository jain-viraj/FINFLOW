import test from 'node:test';
import assert from 'node:assert/strict';
import { summarizeHoldings, visibleHoldings, allocationSlices, viewPreference, saveViewPreference } from './investments.js';
import { currency } from './finance.js';

const rows=[
  {id:1,name:'Reliance',symbol:'RELIANCE',type:'STOCKS',sector:'Energy',quantity:2,investedAmount:100,marketValue:150,dayChange:10,previousCloseValue:140},
  {id:2,name:'Gold',symbol:'GOLD',type:'GOLD',quantity:1,investedAmount:200,marketValue:250,dayChange:null,previousCloseValue:null},
  {id:3,name:'Cash fund',type:'OTHER',sector:'Financial services',quantity:1,investedAmount:1,marketValue:1},
];
test('totals equal exact displayed holding amounts, including filtered rows and partial quotes',()=>{
  const all=summarizeHoldings(rows);assert.equal(all.investedAmount,'301.00');assert.equal(all.marketValue,'401.00');assert.equal(all.profitLoss,'100.00');assert.equal(all.returnPercentage,'33.22');assert.equal(all.dayChange,'10.00');assert.equal(all.dayChangePercentage,'7.14');
  const filtered=visibleHoldings(rows,'','GOLD',{key:'name',direction:'asc'});assert.equal(summarizeHoldings(filtered).marketValue,'250.00');assert.equal(summarizeHoldings(filtered).profitLoss,'50.00');
  const partial=summarizeHoldings([...rows,{investedAmount:10,marketValue:null}]);assert.equal(partial.marketValue,'401.00');assert.equal(partial.profitLoss,null);assert.equal(partial.returnPercentage,null);
  assert.equal(summarizeHoldings([{investedAmount:0,marketValue:0}]).returnPercentage,null);
  const exact=summarizeHoldings([{investedExact:'99999999999999999.99',valueExact:'100000000000000000.00'}]);assert.equal(exact.profitLoss,'0.01');
});
test('sort and search all views consistently, put missing numeric values last',()=>{
  assert.deepEqual(visibleHoldings(rows,'reliance','',{key:'name',direction:'asc'}).map(r=>r.id),[1]);
  assert.deepEqual(visibleHoldings(rows,'','',{key:'marketValue',direction:'desc'}).map(r=>r.id),[2,1,3]);
  assert.deepEqual(visibleHoldings(rows,'','',{key:'dayChange',direction:'desc'}).map(r=>r.id),[1,3,2]);
  assert.deepEqual(visibleHoldings(rows,'missing','',{}),[]);
});
test('allocation groups tiny slices and identifies unclassified sectors',()=>{
  const allocation=allocationSlices(rows,'sector');assert.equal(allocation[0].label,'Unclassified');assert.equal(allocation[0].value,'250.00');
  assert.equal(allocation.find(r=>r.label==='Other').members[0].label,'Financial services');
});
test('preferences are per user and handle unavailable storage',()=>{
  const map=new Map();const storage={getItem:k=>map.get(k),setItem:(k,v)=>map.set(k,v)};
  saveViewPreference(1,'table',storage);saveViewPreference(2,'cards',storage);assert.equal(viewPreference(1,storage),'table');assert.equal(viewPreference(2,storage),'cards');
  const denied={getItem(){throw Error('denied');},setItem(){throw Error('denied');}};assert.equal(viewPreference(1,denied),null);assert.doesNotThrow(()=>saveViewPreference(1,'table',denied));
  assert.equal(currency.format(100000),'\u20B91,00,000.00');
});
