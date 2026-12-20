import { todayInIndia } from './finance.js';

const MAX_PAISE = 9000000000000n;
export const moneyInputValue = value => {
  if (value == null) return '';
  const amount = BigInt(value);
  return groupAmount(`${amount / 100n}.${String(amount % 100n).padStart(2, '0')}`);
};

export function groupAmount(input) {
  const raw = String(input).replaceAll(',', '');
  if (!/^\d*(?:\.\d*)?$/.test(raw)) return input;
  const [whole, fraction] = raw.split('.');
  if (!whole) return raw;
  const grouped = whole.length > 3 ? whole.slice(0,-3).replace(/\B(?=(\d{2})+(?!\d))/g, ',') + ',' + whole.slice(-3) : whole;
  return fraction === undefined ? grouped : `${grouped}.${fraction}`;
}

export function amountPaise(value, { optional = false, allowZero = false } = {}) {
  const raw = String(value ?? '').trim().replaceAll(',', '');
  if (!raw && optional) return null;
  if (!raw) throw new Error('Enter an amount.');
  const parts = raw.match(/^(\d+)(?:\.(\d{1,2}))?$/);
  if (!parts) throw new Error('Enter a valid amount with up to 2 decimal places.');
  const amount = BigInt(parts[1]) * 100n + BigInt((parts[2] ?? '').padEnd(2,'0'));
  if (!allowZero && amount === 0n) throw new Error('Enter an amount greater than 0.');
  if (amount > MAX_PAISE) throw new Error('The amount exceeds the supported limit.');
  return Number(amount);
}

const dateValue = iso => new Date(`${iso}T00:00:00Z`);
const isoDate = date => date.toISOString().slice(0,10);
const monthDay = (year,month,day) => {
  const last = new Date(Date.UTC(year,month+1,0)).getUTCDate();
  return new Date(Date.UTC(year,month,Math.min(day,last)));
};
const advance = (date,frequency,day) => {
  if (frequency==='DAILY'||frequency==='WEEKLY') return new Date(date.getTime()+(frequency==='DAILY'?1:7)*86400000);
  const months={MONTHLY:1,QUARTERLY:3,YEARLY:12}[frequency];
  return monthDay(date.getUTCFullYear(),date.getUTCMonth()+months,day);
};

// Mirrors the backend RecurringDates anchor and month-end rule, for display only.
export function nextDueDates(start,frequency,day,end='',floor=todayInIndia(),count=3) {
  if (!start||!floor||!['DAILY','WEEKLY','MONTHLY','QUARTERLY','YEARLY'].includes(frequency)||!Number.isInteger(day)||day<1||day>31) return [];
  const initial=dateValue(start), minimum=dateValue(floor);
  if (Number.isNaN(initial.getTime())||Number.isNaN(minimum.getTime())) return [];
  if(Math.abs(initial.getUTCFullYear()-minimum.getUTCFullYear())>40)return [];
  let date=initial;
  if (!['DAILY','WEEKLY'].includes(frequency)) {
    date=monthDay(initial.getUTCFullYear(),initial.getUTCMonth(),day);
    if (date<initial) date=advance(date,frequency,day);
  }
  while(date<minimum) date=advance(date,frequency,day);
  const results=[];
  while(results.length<count && (!end||isoDate(date)<=end)) {results.push(isoDate(date));date=advance(date,frequency,day);}
  return results;
}

export function relativeDueDate(date,today=todayInIndia()) {
  const days=Math.round((dateValue(date)-dateValue(today))/86400000);
  if (!Number.isFinite(days)) return '';
  if (days===0) return 'Today';
  const count=Math.abs(days);
  return days>0?`in ${count} ${count===1?'day':'days'}`:`${count} ${count===1?'day':'days'} ago`;
}

export function tenureLabel(months) {
  if (!Number.isInteger(Number(months))||Number(months)<1) return '';
  const years=Math.floor(Number(months)/12), rest=Number(months)%12;
  return [years?`${years} ${years===1?'year':'years'}`:'',rest?`${rest} ${rest===1?'month':'months'}`:''].filter(Boolean).join(' and ');
}

export function validatePayment(kind,values,today=todayInIndia()) {
  const errors={};
  const required=(name,label)=>{if(!String(values[name]??'').trim()) errors[name]=`Enter or choose ${label}.`;};
  const amount=(name,options)=>{try { amountPaise(values[name],options); } catch(error){errors[name]=error.message;}};
  const integer=(name,min,max,label)=>{const v=String(values[name]??'');if(!/^\d+$/.test(v)||Number(v)<min||Number(v)>max)errors[name]=`Enter ${label} between ${min} and ${max}.`;};
  if(kind==='loan'||kind==='recurring') {
    required('startDate','a start date');required('paymentMethod','a payment method');required('recordMode','a tracking option');
    if(values.startDate){
      const oldest=dateValue(today),earliest=dateValue(today),latest=dateValue(today);
      oldest.setUTCFullYear(oldest.getUTCFullYear()-1);earliest.setUTCFullYear(earliest.getUTCFullYear()-40);latest.setUTCFullYear(latest.getUTCFullYear()+40);
      if(values.startDate<isoDate(earliest)||values.startDate>isoDate(latest))errors.startDate='Choose a date within 40 years of today.';
      else if(values.startDate<isoDate(oldest)&&!values.confirmBackfill)errors.confirmBackfill='Confirm tracking from a date more than 12 months ago.';
    }
  }
  if(kind==='loan') {
    required('lender','the lender name');required('loanType','a loan type');amount('principal');
    if(!String(values.annualRate??'').trim()||!/^\d+(?:\.\d{1,4})?$/.test(values.annualRate)||Number(values.annualRate)>100)errors.annualRate='Enter an annual interest rate from 0 to 100%, with up to 4 decimals.';
    integer('tenure',1,480,'a tenure in months');integer('emiDay',1,31,'a day');
    amount('emi',{optional:true});amount('fee',{optional:true,allowZero:true});
  }
  if(kind==='recurring') {
    required('name','a payment name');amount('amount');required('category','a category');required('frequency','a frequency');
    if(!['DAILY','WEEKLY'].includes(values.frequency))integer('dayOfMonth',1,31,'a day');
    if(values.endDate&&values.startDate&&values.endDate<values.startDate)errors.endDate='Choose an end date on or after the start date.';
    if(values.variable)amount('tolerance',{optional:true,allowZero:true});
    if(/(?:\d[ -]?){5,}/.test(values.accountLabel??''))errors.accountLabel='Use an account name or only its last 4 digits.';
  }
  if(kind==='paid'&&values.variable)amount('actual');
  if(kind==='prepay')amount('amount');
  return errors;
}
