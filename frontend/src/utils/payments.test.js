import test from 'node:test';
import assert from 'node:assert/strict';
import { formatDate, formatPaise, CURRENCY_SYMBOL } from './finance.js';
import { amountPaise, groupAmount, nextDueDates, relativeDueDate, tenureLabel, validatePayment } from './payments.js';

test('formats rupees, Indian digit grouping and human dates exactly',()=>{
  assert.equal(CURRENCY_SYMBOL,'\u20B9');assert.equal(formatPaise(10000000),'\u20B91,00,000.00');
  assert.equal(groupAmount('1234567.5'),'12,34,567.5');assert.equal(formatDate('2026-12-30'),'30 Dec 2026');
  assert.equal(relativeDueDate('2026-12-30','2026-12-20'),'in 10 days');assert.equal(tenureLabel('12'),'1 year');
});
test('validates paise without floating point arithmetic',()=>{
  assert.equal(amountPaise('1,00,000.01'),10000001);assert.throws(()=>amountPaise('1.001'),/2 decimal/);assert.throws(()=>amountPaise('0'),/greater than 0/);
  assert.throws(()=>amountPaise(''),/Enter an amount/);assert.equal(amountPaise('0',{allowZero:true}),0);assert.equal(amountPaise('',{optional:true}),null);
});
test('recurring date preview follows month-end and stop rules',()=>{
  assert.deepEqual(nextDueDates('2026-01-31','MONTHLY',31,'','2026-01-01'),['2026-01-31','2026-02-28','2026-03-31']);
  assert.deepEqual(nextDueDates('2024-01-31','MONTHLY',31,'2024-02-29','2024-01-01'),['2024-01-31','2024-02-29']);
  assert.deepEqual(nextDueDates('2026-12-30','WEEKLY',30,'','2026-12-30'),['2026-12-30','2027-01-06','2027-01-13']);
  assert.deepEqual(nextDueDates('2026-01-15','QUARTERLY',1,'','2026-01-15'),['2026-04-01','2026-07-01','2026-10-01']);
});
test('loan required fields, rate and tenure validation',()=>{
  const base={lender:'Test lender',loanType:'CAR',principal:'1,00,000',annualRate:'0',tenure:'12',startDate:'2026-12-20',emiDay:'20',paymentMethod:'UPI',recordMode:'REMIND_ONLY',emi:'',fee:''};
  assert.deepEqual(validatePayment('loan',base,'2026-12-20'),{});
  const invalid=validatePayment('loan',{...base,loanType:'',principal:'0',annualRate:'101',tenure:'481'},'2026-12-20');
  for(const key of ['loanType','principal','annualRate','tenure'])assert.ok(invalid[key]);
  assert.ok(validatePayment('loan',{...base,startDate:'2024-12-20'},'2026-12-20').confirmBackfill);
});
test('recurring form validates amount, end date and variable tolerance',()=>{
  const base={name:'Netflix',amount:'499',category:'SUBSCRIPTIONS',frequency:'MONTHLY',startDate:'2026-12-20',endDate:'',dayOfMonth:'31',paymentMethod:'UPI',recordMode:'REMIND_ONLY',variable:true,tolerance:'0',accountLabel:'HDFC Savings'};
  assert.deepEqual(validatePayment('recurring',base,'2026-12-20'),{});
  const errors=validatePayment('recurring',{...base,amount:'1.234',endDate:'2026-12-19',accountLabel:'123456',tolerance:'-1'},'2026-12-20');
  for(const key of ['amount','endDate','accountLabel','tolerance'])assert.ok(errors[key]);
});
