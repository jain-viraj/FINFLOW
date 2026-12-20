import { cloneElement, useEffect, useMemo, useRef, useState } from 'react';
import { CalendarDays, Calculator, Info } from 'lucide-react';
import { ConfirmationModal } from './ConfirmationModal';
import { LoadingSpinner } from './LoadingSpinner';
import { errorMessage, privateRequest } from '../services/api';
import { CURRENCY_SYMBOL, formatDate, formatPaise, todayInIndia, paymentMethods } from '../utils/finance';
import { amountPaise, groupAmount, moneyInputValue, nextDueDates, tenureLabel, validatePayment } from '../utils/payments';

const frequencyOptions=[['DAILY','Daily'],['WEEKLY','Weekly'],['MONTHLY','Monthly'],['QUARTERLY','Every 3 months'],['YEARLY','Yearly']];
const loanTypes=[['','Choose loan type'],['HOME','Home loan'],['CAR','Car loan'],['PERSONAL','Personal loan'],['EDUCATION','Education loan'],['CREDIT_CARD_EMI','Credit card EMI'],['OTHER','Other loan']];
const modes=[['REMIND_ONLY','Just remind me before it is due','Confirm the payment yourself when it is paid.'],['AUTO_RECORD','Record it automatically on the due date','FINFLOW records a fixed bill as an expense. Variable bills still need confirmation.']];
const reminderOptions=[0,1,2,3,5,7];
const excludedCategories=['TRANSFER','REFUND','OTHER_INCOME','SALARY','FREELANCING','INTEREST','LOAN_EMI'];
const displayMoney = value => formatPaise(value);

function initialValues(kind,item,suggestion,today) {
  const day=String(Number((item?.startDate??today).slice(-2)));
  return {
    name:item?.name??suggestion?.name??'',amount:moneyInputValue(kind==='prepay'?null:(item?.amountPaise??suggestion?.amountPaise)),category:item?.category??suggestion?.category??'BILLS',
    frequency:item?.frequency??'MONTHLY',startDate:item?.startDate??today,endDate:item?.endDate??'',dayOfMonth:String(item?.dayOfMonth??day),
    accountLabel:item?.accountLabel??'',variable:item?.variableAmount??false,tolerance:moneyInputValue(item?.tolerancePaise??0),
    lender:'',loanType:'',principal:'',annualRate:'',tenure:'',emiDay:day,emi:'',fee:'',
    paymentMethod:item?.paymentMethod??'UPI',recordMode:item?.recordMode??'REMIND_ONLY',reminder:String(item?.reminderDaysBefore??3),
    confirmBackfill:false,actual:moneyInputValue(item?.expectedPaise),strategy:'REDUCE_TENURE',
  };
}

function loanPayload(v) {
  return {lender:v.lender.trim(),loanType:v.loanType,principalPaise:amountPaise(v.principal),annualRate:v.annualRate,
    tenureMonths:Number(v.tenure),startDate:v.startDate,emiDay:Number(v.emiDay),emiPaise:amountPaise(v.emi,{optional:true}),
    processingFeePaise:amountPaise(v.fee,{optional:true,allowZero:true})??0,paymentMethod:v.paymentMethod,recordMode:v.recordMode,
    reminderDaysBefore:Number(v.reminder),confirmBackfill:v.confirmBackfill};
}

function recurringPayload(v) {
  return {name:v.name.trim(),amountPaise:amountPaise(v.amount),category:v.category,paymentMethod:v.paymentMethod,accountLabel:v.accountLabel,
    frequency:v.frequency,startDate:v.startDate,endDate:v.endDate||null,dayOfMonth:['DAILY','WEEKLY'].includes(v.frequency)?Number(v.startDate.slice(-2)):Number(v.dayOfMonth),
    recordMode:v.recordMode,variableAmount:v.variable,tolerancePaise:v.variable?amountPaise(v.tolerance,{optional:true,allowZero:true})??0:0,
    reminderDaysBefore:Number(v.reminder),confirmBackfill:v.confirmBackfill};
}

function Section({ title, children }) {return <section className="payment-form-section"><h3>{title}</h3>{children}</section>;}

function FormField({ name,label,help,error,required,children,money=false }) {
  const id=`payment-field-${name}`,described=[help?`${id}-help`:null,`${id}-error`].filter(Boolean).join(' ');
  const control=cloneElement(children,{id,name,required,'aria-invalid':Boolean(error),'aria-describedby':described});
  return <div className="field payment-field"><label htmlFor={id}>{label}{required&&<span className="required-marker" aria-hidden="true"> *</span>}</label>
    {money?<div className="payment-money-input"><span aria-hidden="true">{CURRENCY_SYMBOL}</span>{control}</div>:control}
    {help&&<small className="payment-field-help" id={`${id}-help`}>{help}</small>}
    <small className="payment-field-error" id={`${id}-error`} aria-live="polite">{error??''}</small>
  </div>;
}

export function PaymentDialog({ kind,item,suggestion,categories=[],close,finish }) {
  const today=todayInIndia();
  const [initial]=useState(()=>initialValues(kind,item,suggestion,today));
  const [values,setValues]=useState(initial);
  const [touched,setTouched]=useState({});
  const [submitted,setSubmitted]=useState(false);
  const [busy,setBusy]=useState(false);
  const [error,setError]=useState('');
  const [advanced,setAdvanced]=useState(false);
  const [discard,setDiscard]=useState(false);
  const [preview,setPreview]=useState(null);
  const [previewError,setPreviewError]=useState('');
  const [previewLoading,setPreviewLoading]=useState(false);
  const form=useRef(null),discardButton=useRef(null),previousFocus=useRef(null),submitLock=useRef(false),dayEdited=useRef(Boolean(item));
  const recurring=kind==='recurring',loan=kind==='loan',confirm=['skip','end','delete'].includes(kind);
  const errors=useMemo(()=>validatePayment(kind,values,today),[kind,values,today]);
  const dirty=JSON.stringify(values)!==JSON.stringify(initial);
  const title={recurring:item?'Edit recurring payment':'Add recurring payment',loan:'Add loan',paid:'Confirm payment',skip:item?.status==='PAID'?'Undo recorded payment':item?.loanId?'Mark installment missed':'Skip this payment?',end:'End recurring payment?',delete:'Remove recurring payment?',prepay:'Record principal prepayment'}[kind];
  const primary=loan?'Save loan':recurring?'Save payment':confirm?'Confirm':kind==='paid'?'Mark paid':'Save prepayment';

  useEffect(()=>{
    if(!loan||Object.keys(errors).length) {setPreview(null);setPreviewError('');setPreviewLoading(false);return;}
    const controller=new AbortController();setPreview(null);setPreviewLoading(true);setPreviewError('');
    const timer=setTimeout(async()=>{
      try{const payload=loanPayload(values);const result=await privateRequest({url:'/loans/preview',method:'POST',data:payload,signal:controller.signal});if(!controller.signal.aborted)setPreview({...result,principalPaise:payload.principalPaise});}
      catch(failure){if(!controller.signal.aborted)setPreviewError(errorMessage(failure));}
      finally{if(!controller.signal.aborted)setPreviewLoading(false);}
    },350);
    return()=>{clearTimeout(timer);controller.abort();};
  },[loan,values,errors]);

  useEffect(()=>{if(discard)discardButton.current?.focus();},[discard]);

  function change(name,value) {
    if(name==='dayOfMonth'||name==='emiDay')dayEdited.current=true;
    setValues(current=>{const next={...current,[name]:value};if(name==='startDate'&&value&&!dayEdited.current){next.dayOfMonth=String(Number(value.slice(-2)));next.emiDay=next.dayOfMonth;}return next;});
    setError('');
  }
  function blur(name){setTouched(current=>({...current,[name]:true}));}
  function requestClose(){if(busy)return;if(discard){setDiscard(false);previousFocus.current?.focus();return;}if(dirty){previousFocus.current=document.activeElement;setDiscard(true);}else close();}
  function field(name,label,options={}) {
    const { help, required=false, money=false, list, ...input }=options;
    const props={value:values[name],onChange:event=>change(name,money?groupAmount(event.target.value):event.target.value),onBlur:()=>blur(name)};
    return <FormField name={name} label={label} required={required} help={help} money={money} error={(submitted||touched[name])?errors[name]:null}>
      {list?<select {...props}>{list.map(([key,text])=><option key={key} value={key}>{text}</option>)}</select>:<input {...props} {...input} inputMode={money?'decimal':input.inputMode} />}
    </FormField>;
  }
  async function save(event) {
    event.preventDefault();if(submitLock.current)return;setSubmitted(true);setError('');
    const invalid=Object.keys(errors);
    if(invalid.length){if(invalid.some(name=>['emi','fee','endDate','tolerance','confirmBackfill'].includes(name)))setAdvanced(true);requestAnimationFrame(()=>form.current?.querySelector('[aria-invalid="true"]')?.focus());return;}
    submitLock.current=true;setBusy(true);
    try {
      let result,message='Payment tracking updated.',highlight=null;
      if(recurring){result=await privateRequest({url:item?`/recurring/${item.id}`:'/recurring',method:item?'PUT':'POST',data:recurringPayload(values),timeout:60000});message='Payment saved.';highlight={tab:'recurring',id:result.id};}
      else if(loan){result=await privateRequest({url:'/loans',method:'POST',data:loanPayload(values),timeout:60000});message='Loan saved.';highlight={tab:'loans',id:result.id};}
      else if(kind==='paid')await privateRequest({url:`/occurrences/${item.id}/mark-paid`,method:'POST',data:{actualPaise:item.variableAmount?amountPaise(values.actual):null}});
      else if(kind==='skip')await privateRequest({url:`/occurrences/${item.id}/skip`,method:'POST'});
      else if(kind==='end')await privateRequest({url:`/recurring/${item.id}/end`,method:'POST'});
      else if(kind==='delete')await privateRequest({url:`/recurring/${item.id}`,method:'DELETE'});
      else await privateRequest({url:`/loans/${item.id}/prepayment`,method:'POST',data:{amountPaise:amountPaise(values.amount),strategy:values.strategy}});
      finish(message,highlight);
    }catch(failure){setError(errorMessage(failure));}
    finally{submitLock.current=false;setBusy(false);}
  }

  const dates=recurring?nextDueDates(values.startDate,values.frequency,Number(values.dayOfMonth),values.endDate,today):[];
  const emiDifference=preview?BigInt(preview.chosenEmiPaise)-BigInt(preview.calculatedEmiPaise):0n;
  const differenceNote=emiDifference===0n?'The amounts match.':`${displayMoney(emiDifference<0n?-emiDifference:emiDifference)} ${emiDifference>0n?'higher':'lower'} than the calculated estimate. Your lender may use different rounding.`;
  const reminderDays=[...new Set([...reminderOptions,Number(values.reminder)])].sort((a,b)=>a-b);
  const categoryOptions=categories.filter(c=>!excludedCategories.includes(c.code)).map(c=>[c.code,c.name]);
  const checked=(name,label,help)=><div className="payment-check"><label><input id={`payment-field-${name}`} type="checkbox" checked={values[name]} onChange={event=>change(name,event.target.checked)} onBlur={()=>blur(name)} aria-invalid={Boolean((submitted||touched[name])&&errors[name])} aria-describedby={`payment-field-${name}-help payment-field-${name}-error`}/><span>{label}</span></label><small id={`payment-field-${name}-help`}>{help}</small><small id={`payment-field-${name}-error`} className="payment-field-error" aria-live="polite">{(submitted||touched[name])?errors[name]:''}</small></div>;
  return <ConfirmationModal title={title} onClose={requestClose} busy={busy} wide className="payment-dialog">
    <form ref={form} className="payment-form" noValidate onSubmit={save}>
      <div className="payment-form-body">
        {(recurring||loan)&&<p className="payment-tracking-note"><Info size={16}/> FINFLOW tracks payments; it doesn't make them.</p>}
        {recurring&&<>
          <Section title="Basics">{field('name','Payment name',{required:true,maxLength:120,placeholder:'e.g. Electricity bill','data-initial-focus':true})}
            <div className="form-grid">{field('amount','Estimated amount',{required:true,money:true,placeholder:'0.00'})}{field('category','Category',{required:true,list:categoryOptions})}</div>
            {checked('variable','Amount varies (confirm the actual amount when due)','Use this for bills like electricity that change every month.')}</Section>
          <Section title="Schedule"><div className="form-grid">{field('frequency','Frequency',{required:true,list:frequencyOptions})}{field('startDate','Start date',{required:true,type:'date'})}</div>
            {!['DAILY','WEEKLY'].includes(values.frequency)&&field('dayOfMonth','Day of month',{required:true,type:'number',min:1,max:31,help:'If the month is shorter, the payment is due on its last day.'})}
            <div className="payment-schedule-preview"><CalendarDays size={18}/><div><strong>Next 3 due dates</strong>{dates.length?<ol>{dates.map(date=><li key={date}>{formatDate(date)}</li>)}</ol>:<p>Choose a valid schedule to see upcoming dates.</p>}{item&&<small>Schedule preview only. Previously skipped payments retain their status.</small>}</div></div></Section>
        </>}
        {loan&&<>
          <Section title="Loan details">{field('lender','Lender',{required:true,maxLength:116,placeholder:'e.g. HDFC Home Loan','data-initial-focus':true})}{field('loanType','Loan type',{required:true,list:loanTypes})}{field('principal','Principal amount',{required:true,money:true,placeholder:'0.00',help:'Original loan amount before interest.'})}
            <div className="form-grid">{field('annualRate','Annual interest rate (%)',{required:true,inputMode:'decimal',placeholder:'Enter rate',help:'Enter 0 for a no-cost EMI.'})}{field('tenure','Tenure (months)',{required:true,type:'number',min:1,max:480,placeholder:'Enter months',help:tenureLabel(values.tenure)?`${values.tenure} months = ${tenureLabel(values.tenure)}`:'Choose 1 to 480 months.'})}</div></Section>
          <Section title="Repayment schedule"><div className="form-grid">{field('startDate','Loan start date',{required:true,type:'date'})}{field('emiDay','Monthly EMI day',{required:true,type:'number',min:1,max:31,help:'Due day in each month.'})}</div>
            <div className="payment-preview" aria-live="polite"><div className="payment-preview-heading"><Calculator size={18}/><strong>EMI estimate</strong></div>
              {previewLoading?<LoadingSpinner label="Calculating estimate..."/>:preview?<><div className="payment-preview-metrics"><div><small>Monthly EMI</small><strong>{displayMoney(preview.chosenEmiPaise)}</strong></div><div><small>Total interest</small><strong>{displayMoney(preview.totalInterestPaise)}</strong></div><div><small>Total payable</small><strong>{displayMoney(BigInt(preview.principalPaise)+BigInt(preview.totalInterestPaise))}</strong></div><div><small>Last installment</small><strong>{formatDate(preview.closingDate)}</strong></div></div><p>First due {formatDate(preview.firstDueDate)}. Based on the current loan details.</p>{values.emi&&<p className="payment-preview-note">Calculated EMI {displayMoney(preview.calculatedEmiPaise)}; entered EMI {displayMoney(preview.chosenEmiPaise)}. {differenceNote}</p>}</>:<p>{previewError||'Enter your loan amount, rate and tenure to see an estimate.'}</p>}</div></Section>
        </>}
        {(recurring||loan)&&<>
          <Section title="Paid from">{field('paymentMethod','Payment method',{required:true,list:Object.entries(paymentMethods),help:'Choose how you usually make this payment.'})}{recurring&&field('accountLabel','Account name (optional)',{maxLength:100,placeholder:'e.g. HDFC Savings',help:'Use a name you recognize. Do not enter account numbers.'})}</Section>
          <Section title="Tracking and reminders"><fieldset className="payment-mode"><legend>What should FINFLOW do?</legend>{modes.map(([key,label,description])=><label key={key} className={values.recordMode===key?'selected':''}><input type="radio" name="recordMode" value={key} checked={values.recordMode===key} onChange={()=>change('recordMode',key)}/><span><strong>{label}</strong><small>{description}</small></span></label>)}</fieldset>
            {field('reminder','Remind me before the due date',{required:true,list:reminderDays.map(day=>[String(day),day===0?'On due date':`${day} ${day===1?'day':'days'} before`]),help:'FINFLOW will show one reminder for each scheduled payment.'})}</Section>
          <details className="payment-advanced" open={advanced} onToggle={event=>setAdvanced(event.currentTarget.open)}><summary>Advanced options</summary><div className="payment-advanced-body">
            {recurring&&field('endDate','End date (optional)',{type:'date',help:'Leave empty to keep tracking the payment.'})}{recurring&&values.variable&&field('tolerance','Import matching tolerance (optional)',{money:true,placeholder:'0.00',help:'Allow this amount of difference when matching bank transactions.'})}
            {loan&&field('emi','Actual EMI from lender (optional)',{money:true,placeholder:'0.00',help:'Enter the amount on your loan statement if it differs from the estimate.'})}{loan&&field('fee','Processing fee (optional)',{money:true,placeholder:'0.00',help:'Informational, not added to the EMI.'})}
            {checked('confirmBackfill','Confirm earlier payments','Required only when the start date is more than 12 months ago.')}</div></details>
        </>}
        {kind==='paid'&&<><p>Confirm {item.name} was paid. Scheduled amount {displayMoney(item.expectedPaise)}.</p>{item.variableAmount&&field('actual','Actual paid amount',{required:true,money:true})}</>}
        {confirm&&<p>{kind==='skip'?(item.status==='PAID'?'Undo this tracked transaction and mark the occurrence as missed or skipped?':'Mark this occurrence as missed or skipped?'):`Stop future tracking for ${item.name}. Previously recorded payments are retained.`}</p>}
        {kind==='prepay'&&<><p>Outstanding principal {displayMoney(item.outstandingPaise)}. Record money already paid toward principal.</p>{field('amount','Prepayment amount',{required:true,money:true,placeholder:'0.00'})}{field('strategy','Repayment adjustment',{required:true,list:[['REDUCE_TENURE','Reduce remaining tenure'],['REDUCE_EMI','Reduce monthly EMI']]})}</>}
        {error&&<p className="error-banner" role="alert">{error}</p>}
      </div>
      <div className="payment-dialog-footer">{discard?<><p role="alert">Discard your unsaved changes?</p><div className="dialog-actions"><button type="button" className="secondary-button" ref={discardButton} onClick={()=>{setDiscard(false);previousFocus.current?.focus();}}>Keep editing</button><button type="button" className="primary-button danger-button" onClick={close}>Discard changes</button></div></>:<div className="dialog-actions"><button type="button" className="secondary-button" disabled={busy} onClick={requestClose}>Cancel</button><button type="submit" className={`primary-button${confirm?' danger-button':''}`} disabled={busy}>{busy?<LoadingSpinner label="Saving..."/>:primary}</button></div>}</div>
    </form>
  </ConfirmationModal>;
}
