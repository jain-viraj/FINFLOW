import { useEffect, useState } from 'react';
import { CalendarClock, Landmark, Plus, Check, Pause, Play, Trash2, Pencil, ArrowDownRight, Clock, CircleCheck, AlertTriangle, Ban, Info } from 'lucide-react';
import { Cell, Pie, PieChart, ResponsiveContainer, Tooltip } from 'recharts';
import { PaymentDialog } from '../components/PaymentDialog';
import { useApiQuery } from '../hooks/useApiQuery';
import { errorMessage, privateRequest } from '../services/api';
import { currency, formatDate, formatPaise, todayInIndia, paymentMethods } from '../utils/finance';
import { relativeDueDate } from '../utils/payments';

const readable=value=>String(value??'').toLowerCase().replaceAll('_',' ').replace(/^./,c=>c.toUpperCase());
const sumPaise=(rows,field)=>rows.reduce((sum,row)=>sum+BigInt(row[field]??0),0n);
const statusLabels={UPCOMING:['Upcoming',Clock],DUE:['Due today',CalendarClock],MISSED:['Overdue',AlertTriangle],PAID:['Paid',CircleCheck],SKIPPED:['Skipped',Ban],ACTIVE:['Active',CircleCheck],PAUSED:['Paused',Pause],ENDED:['Ended',Ban],CLOSED:['Closed',CircleCheck]};
const tabs=[['upcoming','Upcoming'],['recurring','Recurring'],['loans','Loans']];

function Badge({ status,dueDate }) {
  const [label,Icon]=statusLabels[status]??[readable(status),Info];
  return <span className={`payment-badge payment-${status.toLowerCase()}`}><Icon size={14} aria-hidden="true"/>{status==='MISSED'&&dueDate>todayInIndia()?'Marked missed':label}</span>;
}

function DateCell({ row }) {
  const hint=relativeDueDate(row.dueDate);
  return <><time dateTime={row.dueDate}>{formatDate(row.dueDate)}</time><small className="row-note">{row.status==='MISSED'&&hint.endsWith('ago')?hint.replace('ago','overdue'):hint}</small></>;
}

function Skeleton({ label='Loading payments',cards=false }) {
  return <div className={cards?'bills-summary payment-skeleton':'data-panel payment-skeleton'} role="status" aria-busy="true"><span className="sr-only">{label}</span>{Array.from({length:3},(_,i)=><div key={i} className={cards?'overview-card':'payment-skeleton-row'} aria-hidden="true"><div className="skeleton-line skeleton-short"/><div className="skeleton-line"/></div>)}</div>;
}

function RetryPanel({ error,retry }) {return <section className="data-panel"><p className="error-banner" role="alert">{error}</p><button className="secondary-button" onClick={retry}>Retry</button></section>;}

function Empty({ title,description,actions }) {return <section className="data-panel payment-empty"><CalendarClock size={28}/><h2>{title}</h2><p>{description}</p><div className="page-actions">{actions}</div></section>;}

function SummaryCard({ icon:Icon,label,value,helper,alert=false }) {
  return <section className={`overview-card payment-summary-card${alert?' payment-summary-alert':''}`}><div className="payment-summary-label"><Icon size={20} aria-hidden="true"/><span>{label}</span></div><strong>{value}</strong><p>{helper}</p></section>;
}

function PaymentTabs({ tab,setTab }) {
  return <div className="payment-tabs" role="tablist" aria-label="Payment tracking sections">{tabs.map(([key,label],index)=><button id={`payment-tab-${key}`} key={key} type="button" role="tab" aria-selected={tab===key} aria-controls="payment-tab-panel" tabIndex={tab===key?0:-1} className={tab===key?'active':''} onClick={()=>setTab(key)} onKeyDown={event=>{
    const next=event.key==='ArrowRight'?(index+1)%tabs.length:event.key==='ArrowLeft'?(index+tabs.length-1)%tabs.length:event.key==='Home'?0:event.key==='End'?tabs.length-1:null;
    if(next!=null){event.preventDefault();setTab(tabs[next][0]);document.getElementById(`payment-tab-${tabs[next][0]}`)?.focus();}
  }}>{label}</button>)}</div>;
}

function Toast({ message }) {return message?<div className="payment-toast" role="status"><CircleCheck size={19} aria-hidden="true"/>{message}</div>:null;}

export function BillsEmis() {
  const [tab,setTab]=useState('upcoming');
  const [revision,setRevision]=useState(0);
  const [modal,setModal]=useState(null);
  const [detail,setDetail]=useState(null);
  const [notice,setNotice]=useState('');
  const [highlight,setHighlight]=useState(null);
  const [failure,setFailure]=useState('');
  const [busy,setBusy]=useState(false);
  const upcoming=useApiQuery('/recurring/upcoming?days=30',revision,false,true);
  const recurring=useApiQuery('/recurring',revision);
  const loans=useApiQuery('/loans',revision);
  const suggestions=useApiQuery('/recurring/suggestions',revision);
  const categories=useApiQuery('/transactions/categories',revision);
  const result=tab==='upcoming'?upcoming:tab==='recurring'?recurring:loans;
  const reload=()=>setRevision(value=>value+1);
  const finish=(message,target)=>{setNotice(message);setModal(null);setFailure('');if(target){setTab(target.tab);setHighlight(target);}reload();};
  const addRecurring=()=>setModal({kind:'recurring'}),addLoan=()=>setModal({kind:'loan'});

  useEffect(()=>{if(!notice)return;const timer=setTimeout(()=>setNotice(''),5000);return()=>clearTimeout(timer);},[notice]);
  useEffect(()=>{if(!highlight)return;const timer=setTimeout(()=>setHighlight(null),8000);return()=>clearTimeout(timer);},[highlight]);

  async function action(url,method='POST'){
    if(busy)return;setBusy(true);setFailure('');
    try{await privateRequest({url,method,timeout:45000});finish('Payment tracking updated.');}
    catch(error){setFailure(errorMessage(error));}finally{setBusy(false);}
  }
  const currentLoan=(loans.data??[]).find(row=>row.id===detail);
  const ordinary=(recurring.data??[]).filter(row=>!row.loanId);
  const pending=(upcoming.data??[]).filter(row=>!['PAID','SKIPPED'].includes(row.status));
  const due=pending.filter(row=>row.dueDate>=todayInIndia());
  const overdue=pending.filter(row=>row.status==='MISSED');
  const summaryLoading=upcoming.loading||loans.loading;
  const summaryError=upcoming.error||loans.error;
  const openTracker=row=>{if(row.loanId)setDetail(row.loanId);else{setTab('recurring');setHighlight({tab:'recurring',id:row.recurringId});}};
  if(detail&&currentLoan)return <LoanDetail loan={currentLoan} revision={revision} back={()=>{setDetail(null);setTab('loans');}} onPrepay={()=>setModal({kind:'prepay',item:currentLoan})} modal={modal} close={()=>setModal(null)} finish={finish} notice={notice}/>;

  return <main className="workspace bills-page">
    <header className="page-heading bills-heading"><div><h1>Bills &amp; EMIs</h1><p className="section-intro">Keep track of your regular payments and loan repayments.</p><p className="payment-tracking-note"><Info size={15}/> FINFLOW tracks payments; it doesn't make them.</p></div>
      <div className="page-actions"><button className="secondary-button" onClick={addLoan}><Landmark size={18}/> Add loan</button><button className="primary-button" onClick={addRecurring} disabled={!categories.data}><Plus size={18}/> Add recurring payment</button></div></header>
    {summaryLoading?<Skeleton cards label="Loading payment summary"/>:summaryError?<RetryPanel error={summaryError} retry={reload}/>:<div className="bills-summary">
      <SummaryCard icon={CalendarClock} label="Due in next 30 days" value={formatPaise(sumPaise(due,'expectedPaise'))} helper={`${due.length} tracked ${due.length===1?'payment':'payments'} yet to be recorded`}/>
      <SummaryCard icon={AlertTriangle} label="Overdue" value={formatPaise(sumPaise(overdue,'expectedPaise'))} helper={`${overdue.length} ${overdue.length===1?'payment':'payments'} awaiting confirmation`} alert={overdue.length>0}/>
      <SummaryCard icon={Landmark} label="Loan principal outstanding" value={formatPaise(sumPaise(loans.data??[],'outstandingPaise'))} helper={`${(loans.data??[]).filter(row=>row.status!=='CLOSED').length} active loans`}/>
    </div>}
    <PaymentTabs tab={tab} setTab={setTab}/><Toast message={notice}/>
    {failure&&<p className="error-banner" role="alert">{failure}</p>}
    <section role="tabpanel" id="payment-tab-panel" aria-labelledby={`payment-tab-${tab}`}>
      {result.loading?<Skeleton/>:result.error?<RetryPanel error={result.error} retry={reload}/>:tab==='upcoming'?(
        !result.data?.length?<Empty title="No upcoming payments" description="Add a recurring payment or a loan to start tracking your dues." actions={<><button className="primary-button" disabled={!categories.data} onClick={addRecurring}>Add recurring payment</button><button className="secondary-button" onClick={addLoan}>Add loan</button></>}/>:<section className="data-panel payment-activity"><div className="panel-heading"><div><h2>Payment activity</h2><p className="section-intro">Overdue, recent payments and the next 30 days</p></div><span className="payment-result-count">{result.data.length} records</span></div><p className="payment-scroll-hint">Scroll the table to see amounts, statuses and actions.</p><div className="table-scroll payment-table-scroll" tabIndex={0} role="region" aria-label="Payment activity table"><table className="transaction-table payment-table"><thead><tr><th scope="col">Payment</th><th scope="col">Due date</th><th scope="col" className="payment-number">Amount</th><th scope="col">Status</th><th scope="col">Actions</th></tr></thead><tbody>{result.data.map(row=>{
          const viewable=row.loanId?(loans.data??[]).some(loan=>loan.id===row.loanId):ordinary.some(payment=>payment.id===row.recurringId);
          return <tr key={row.id}><th scope="row"><span>{row.name}</span><small className="row-note">{row.paymentSource==='AUTO'&&row.status==='PAID'?'Auto-recorded · verify with bank':row.loanId?'Loan EMI':'Recurring payment'}</small></th><td><DateCell row={row}/></td><td className="payment-number">{formatPaise(row.actualPaise??row.expectedPaise)}{row.variableAmount&&row.status!=='PAID'&&<small className="row-note">Estimate</small>}</td><td><Badge status={row.status} dueDate={row.dueDate}/>{row.status==='SKIPPED'&&<small className="row-note">No payment recorded</small>}</td><td><div className="payment-row-actions">
            {!['PAID','SKIPPED'].includes(row.status)&&<><button className="secondary-button" disabled={busy} onClick={()=>setModal({kind:'paid',item:row})}><Check size={15}/> Mark paid</button><button className="secondary-button" disabled={busy} onClick={()=>setModal({kind:'skip',item:row})}>{row.loanId?'Mark missed':'Skip'}</button></>}
            {row.status==='PAID'&&['AUTO','MANUAL'].includes(row.paymentSource)&&<button className="secondary-button" onClick={()=>setModal({kind:'skip',item:row})}>Undo recorded payment</button>}
            {viewable?<button className="payment-text-button" onClick={()=>openTracker(row)}>{row.loanId?'View loan':'View recurring payment'}</button>:['PAID','SKIPPED'].includes(row.status)&&<span className="row-note">{row.status==='PAID'?'Recorded':'Tracking ended'}</span>}
          </div></td></tr>;
        })}</tbody></table></div></section>):tab==='recurring'?<>
          {!ordinary.length?<Empty title="No recurring payments" description="Track a subscription, utility bill or another regular expense." actions={<button className="primary-button" disabled={!categories.data} onClick={addRecurring}>Add recurring payment</button>}/>:<div className="payment-card-grid">{ordinary.map(row=><article id={`recurring-${row.id}`} key={row.id} className={`data-panel payment-card${highlight?.tab==='recurring'&&highlight.id===row.id?' payment-highlight':''}`}><div className="panel-heading"><div><h2>{row.name}</h2><p className="section-intro">{categories.data?.find(c=>c.code===row.category)?.name??row.category}</p></div><Badge status={row.status}/></div><strong className="payment-amount">{formatPaise(row.amountPaise)}</strong><p className="section-intro">{readable(row.frequency)} · {row.variableAmount?'Variable amount':row.recordMode==='AUTO_RECORD'?'Auto-recorded':'Reminder only'}</p><p className="section-intro">Paid from {row.accountLabel||paymentMethods[row.paymentMethod]||readable(row.paymentMethod)}</p><p className="section-intro">Next due: {formatDate(pending.filter(payment=>payment.recurringId===row.id&&payment.dueDate>=todayInIndia()).map(payment=>payment.dueDate).sort()[0]??row.nextDueDate)}</p><div className="payment-row-actions">{row.status!=='ENDED'&&<><button className="secondary-button" onClick={()=>setModal({kind:'recurring',item:row})}><Pencil size={16}/> Edit</button><button className="secondary-button" disabled={busy} onClick={()=>action(`/recurring/${row.id}/${row.status==='PAUSED'?'resume':'pause'}`)}>{row.status==='PAUSED'?<><Play size={16}/> Resume</>:<><Pause size={16}/> Pause</>}</button><button className="secondary-button" onClick={()=>setModal({kind:'end',item:row})}>End</button></>}<button className="payment-text-button payment-destructive" onClick={()=>setModal({kind:'delete',item:row})}><Trash2 size={16}/> Remove</button></div></article>)}</div>}
          {!!suggestions.data?.length&&<section className="data-panel"><h2>Suggested recurring payments</h2><p className="section-intro">Based on your imported transactions. Review the merchant and amount before tracking.</p>{suggestions.data.map(row=><div className="suggested-payment" key={row.transactionId}><div><strong>{row.name}</strong><small className="row-note">{formatPaise(row.amountPaise)} · {row.occurrences} matching transactions</small></div><button className="secondary-button" onClick={()=>setModal({kind:'recurring',suggestion:row})}>Track payment</button></div>)}</section>}
        </>:!result.data?.length?<Empty title="No loans tracked" description="Add a loan to view your EMI and repayment schedule." actions={<button className="primary-button" onClick={addLoan}>Add loan</button>}/>:<div className="payment-card-grid">{result.data.map(row=><article key={row.id} id={`loan-${row.id}`} className={`data-panel payment-card${highlight?.tab==='loans'&&highlight.id===row.id?' payment-highlight':''}`}><div className="panel-heading"><h2>{row.lender}</h2><Badge status={row.status}/></div><p className="section-intro">{readable(row.loanType)} · {row.annualRate}% annual interest</p><small>Outstanding principal</small><strong className="payment-amount">{formatPaise(row.outstandingPaise)}</strong><p>Monthly EMI {formatPaise(row.emiPaise)}</p><progress aria-label="Principal repaid" max={row.principalPaise} value={row.principalPaise-row.outstandingPaise}/><small>{row.paidInstallments} paid · {row.remainingInstallments} remaining</small><p className="section-intro">Next due {row.nextDueDate?formatDate(row.nextDueDate):'Complete'}</p><button className="secondary-button" onClick={()=>setDetail(row.id)}>View loan details</button></article>)}</div>}
    </section>
    {modal&&<PaymentDialog key={`${modal.kind}-${modal.item?.id??'new'}`} {...modal} categories={categories.data??[]} close={()=>setModal(null)} finish={finish}/>}
  </main>;
}

function LoanDetail({ loan,revision,back,onPrepay,modal,finish,close,notice }) {
  const [attempt,setAttempt]=useState(0);
  const schedule=useApiQuery(`/loans/${loan.id}/schedule`,revision+attempt);
  const prepayments=useApiQuery(`/loans/${loan.id}/prepayments`,revision+attempt);
  const paid=BigInt(loan.principalPaise)-BigInt(loan.outstandingPaise);
  const chart=[{name:'Remaining principal',value:loan.outstandingPaise/100},{name:'Remaining interest',value:loan.interestRemainingPaise/100}];
  const retry=()=>setAttempt(value=>value+1);
  return <main className="workspace bills-page"><header className="page-heading bills-heading"><div><button className="secondary-button" onClick={back}>Back to loans</button><h1 className="mt-4">{loan.lender}</h1><p className="section-intro">{readable(loan.loanType)} · {loan.annualRate}% annual interest</p></div><button className="primary-button" disabled={loan.status==='CLOSED'} onClick={onPrepay}><ArrowDownRight size={17}/> Record prepayment</button></header><Toast message={notice}/>
    <div className="bills-summary"><SummaryCard icon={Landmark} label="Outstanding principal" value={formatPaise(loan.outstandingPaise)} helper="Principal yet to be repaid"/><SummaryCard icon={CalendarClock} label="Monthly EMI" value={formatPaise(loan.emiPaise)} helper="Scheduled monthly installment"/><SummaryCard icon={Clock} label="Remaining interest" value={formatPaise(loan.interestRemainingPaise)} helper="Interest on the remaining schedule"/></div>
    <div className="payment-card-grid"><section className="data-panel payment-card"><h2>Repayment progress</h2><strong>{formatPaise(paid)} principal repaid</strong><progress aria-label="Loan repaid" max={loan.principalPaise} value={Number(paid)}/><p>{loan.paidInstallments} installments paid · {loan.remainingInstallments} remaining</p><p>Next due: {loan.nextDueDate?formatDate(loan.nextDueDate):'Complete'}</p><p>Projected closing: {loan.projectedClosingDate?formatDate(loan.projectedClosingDate):'Complete'}</p><p>Processing fee: {formatPaise(loan.processingFeePaise)}</p></section><section className="data-panel payment-card"><h2>Remaining payment breakdown</h2><div className="loan-chart" aria-hidden="true"><ResponsiveContainer width="100%" height={180}><PieChart accessibilityLayer={false}><Pie data={chart} dataKey="value" nameKey="name" innerRadius={46} outerRadius={76}>{chart.map((row,i)=><Cell key={row.name} fill={['var(--green)','var(--payment-chart-light)'][i]}/>)}</Pie><Tooltip formatter={value=>currency.format(value)}/></PieChart></ResponsiveContainer></div><p>Principal {formatPaise(loan.outstandingPaise)} · Interest {formatPaise(loan.interestRemainingPaise)}</p></section></div>
    <section className="data-panel payment-activity"><h2>Amortization schedule</h2>{schedule.loading?<Skeleton label="Loading schedule"/>:schedule.error?<RetryPanel error={schedule.error} retry={retry}/>:<div className="table-scroll payment-table-scroll" tabIndex={0} role="region" aria-label="Loan amortization schedule"><table className="transaction-table payment-table payment-loan-table"><thead><tr>{['#','Due date','EMI','Principal','Interest','Balance','Status'].map((label,i)=><th key={label} scope="col" className={i>=2&&i<=5?'payment-number':''}>{label}</th>)}</tr></thead><tbody>{schedule.data?.map(row=><tr key={row.occurrenceId}><td>{row.number}</td><td><DateCell row={row}/></td>{['emiPaise','principalPaise','interestPaise','balancePaise'].map(key=><td className="payment-number" key={key}>{formatPaise(row[key])}</td>)}<td><Badge status={row.status} dueDate={row.dueDate}/></td></tr>)}</tbody></table></div>}</section>
    <section className="data-panel payment-activity"><h2>Principal prepayments</h2>{prepayments.loading?<Skeleton label="Loading prepayments"/>:prepayments.error?<RetryPanel error={prepayments.error} retry={retry}/>:!prepayments.data?.length?<p className="section-intro">No extra principal payments recorded.</p>:<div className="table-scroll payment-table-scroll" tabIndex={0} role="region" aria-label="Principal prepayments"><table className="transaction-table payment-table"><thead><tr><th scope="col">Date</th><th scope="col" className="payment-number">Amount</th><th scope="col">Adjustment</th></tr></thead><tbody>{prepayments.data.map(row=><tr key={row.id}><td>{formatDate(row.paidDate)}</td><td className="payment-number">{formatPaise(row.amountPaise)}</td><td>{readable(row.strategy)}</td></tr>)}</tbody></table></div>}</section>
    {modal&&<PaymentDialog {...modal} close={close} finish={finish}/>}</main>;
}
