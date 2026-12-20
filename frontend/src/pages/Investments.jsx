import { lazy, Suspense, useEffect, useMemo, useRef, useState } from 'react';
import { Banknote, BriefcaseBusiness, ChartNoAxesCombined, Percent, Plus, LayoutGrid, List, Clock, Search, RefreshCw } from 'lucide-react';
import { ConfirmationModal } from '../components/ConfirmationModal';
import { DashboardCard } from '../components/DashboardCard';
import { InvestmentCard } from '../components/InvestmentCard';
import { InvestmentTable } from '../components/InvestmentTable';
import { GainValue } from '../components/InvestmentGain';
import { LoadingSpinner } from '../components/LoadingSpinner';
import { useApiQuery } from '../hooks/useApiQuery';
import { useAuth } from '../hooks/useAuth';
import { errorMessage, privateRequest } from '../services/api';
import { CURRENCY_SYMBOL, currency, todayInIndia } from '../utils/finance';
import { assetTypes, summarizeHoldings, visibleHoldings, viewPreference, saveViewPreference } from '../utils/investments';

const PortfolioAllocation = lazy(() => import('../components/PortfolioAllocation'));
const priceTime = new Intl.DateTimeFormat('en-IN',{dateStyle:'medium',timeStyle:'short',timeZone:'Asia/Kolkata'});

function PortfolioSummary({ totals, count, filtered }) {
  const missing=totals.dayChangeHoldings===0?'Not available from this price source':undefined;
  return <section className="investment-summary" aria-label={filtered?'Filtered holding totals':'Portfolio totals'}>
    {filtered&&<p className="investment-total-label">Filtered totals · {count} {count===1?'holding':'holdings'}</p>}
    <div className="metrics-grid">
      <DashboardCard title={filtered?'Filtered value':'Portfolio value'} icon={BriefcaseBusiness} value={totals.marketValue==null?'Price unavailable':currency.format(totals.marketValue)} featured
        helper={totals.unpricedHoldings?`${totals.unpricedHoldings} awaiting quotes · partial value`:'Latest available valuations'}/>
      <DashboardCard title="Total invested" icon={Banknote} value={currency.format(totals.investedAmount)}/>
      <DashboardCard title="Profit / loss" icon={ChartNoAxesCombined} value={<GainValue value={totals.profitLoss} label="Portfolio profit or loss"/>}/>
      <DashboardCard title="Total return" icon={Percent} value={<GainValue value={totals.returnPercentage} percent label="Portfolio return"/>}/>
      <DashboardCard title="Day change" icon={Clock} value={<GainValue value={totals.dayChange} label="Portfolio day change" missing="—" title={missing}/>}
        helper={<><GainValue value={totals.dayChangePercentage} percent label="Portfolio day change percentage" missing="—" title={missing}/> · {totals.dayChangeHoldings}/{count} covered</>}/>
    </div>
  </section>;
}

function PortfolioSkeleton() {
  return <section className="investment-skeleton" role="status" aria-busy="true"><span className="sr-only">Loading portfolio and prices</span>
    <div className="metrics-grid" aria-hidden="true">{Array.from({length:5},(_,i)=><div className="metric-card" key={i}><div className="skeleton-line skeleton-short"/><div className="skeleton-line skeleton-value"/></div>)}</div>
    <div className="data-panel skeleton-chart" aria-hidden="true"><div className="skeleton-line skeleton-short"/><div className="skeleton-donut"/><div className="skeleton-line"/></div></section>;
}

export function Investments() {
  const { account } = useAuth();
  const [modal, setModal] = useState(null);
  const [revision, setRevision] = useState(0);
  const [status, setStatus] = useState('');
  const [failure,setFailure]=useState('');
  const [view,setView]=useState(()=>viewPreference(account?.id));
  const [search,setSearch]=useState('');
  const [searchTerm,setSearchTerm]=useState('');
  const [asset,setAsset]=useState('');
  const [sort,setSort]=useState({key:null,direction:'asc'});
  const [showDeleted,setShowDeleted]=useState(false);
  const [undo,setUndo]=useState(null);
  const [restoring,setRestoring]=useState(null);
  const undoButton=useRef(null);
  const heading=useRef(null);
  const result = useApiQuery('/investments', revision, true);
  const deleted=useApiQuery('/investments/recently-deleted',revision);
  const reload = () => setRevision((value) => value + 1);
  const close = () => setModal(null);
  const portfolio = result.data;
  const holdings=portfolio?.holdings ?? [];
  const activeView=view ?? (holdings.length>6?'table':'cards');
  const filtered=Boolean(asset||searchTerm.trim());
  const visible=useMemo(()=>visibleHoldings(holdings,searchTerm,asset,sort),[holdings,searchTerm,asset,sort]);
  const totals=useMemo(()=>summarizeHoldings(visible),[visible]);

  useEffect(()=>{setView(viewPreference(account?.id));},[account?.id]);
  useEffect(()=>{const timer=setTimeout(()=>setSearchTerm(search),200);return()=>clearTimeout(timer);},[search]);
  useEffect(()=>{
    if(!undo)return;
    const button=undoButton.current;
    button?.focus();
    const timer=setTimeout(()=>{if(document.activeElement===button)heading.current?.focus();setUndo(null);},8000);
    return()=>clearTimeout(timer);
  },[undo]);

  function changeView(next){setView(next);saveViewPreference(account?.id,next);}
  function clearFilters(){setSearch('');setSearchTerm('');setAsset('');}
  function changeSort(key){setSort(previous=>({key,direction:previous.key===key&&previous.direction==='asc'?'desc':'asc'}));}
  function edit(holding){setModal({mode:'edit',holding});}
  function remove(holding){setModal({mode:'delete',holding});}

  function finish(message,removed) {
    close();
    setFailure('');
    setStatus(removed?'':message);
    if(removed)setUndo({id:removed.id,name:removed.name});
    reload();
  }

  async function restore(id){
    if(restoring!=null)return;
    setRestoring(id);setFailure('');
    try{await privateRequest({url:`/investments/${id}/restore`,method:'POST'});setUndo(current=>current?.id===id?null:current);setStatus('Investment restored.');reload();heading.current?.focus();}
    catch(error){setFailure(errorMessage(error));}
    finally{setRestoring(null);}
  }

  return <main className="workspace investment-page">
    <div className="page-heading">
      <div><h1 ref={heading} tabIndex={-1}>Investment portfolio</h1><p className="section-intro">Track holdings and link NSE or BSE listings for automatic prices.</p>
        {portfolio&&<p className="investment-price-time"><Clock size={15}/> Prices as of {portfolio.totals.pricesAsOf?`${priceTime.format(new Date(portfolio.totals.pricesAsOf))} IST`:'unavailable'}</p>}</div>
      <div className="page-actions"><button className="secondary-button" aria-expanded={showDeleted} onClick={()=>setShowDeleted(value=>!value)}>Recently deleted{deleted.data?.length?` (${deleted.data.length})`:''}</button>
        <button className="primary-button" disabled={!portfolio} onClick={() => setModal({ mode: 'create' })}><Plus size={18} />Add investment</button></div>
    </div>
    {status && <p className="success-banner" role="status">{status}</p>}
    {failure&&<p className="error-banner" role="alert">{failure}</p>}
    {undo&&<div className="investment-undo" role="status" onKeyDown={event=>{if(event.key==='Escape'){heading.current?.focus();setUndo(null);}}}><span>{undo.name} removed from your portfolio and totals.</span><button ref={undoButton} className="secondary-button" type="button" disabled={restoring!=null} onClick={()=>restore(undo.id)}>{restoring===undo.id?'Restoring...':'Undo'}</button></div>}
    {showDeleted&&<section className="data-panel investment-deleted"><div className="panel-heading"><h2>Recently deleted</h2><button className="secondary-button" onClick={()=>setShowDeleted(false)}>Close</button></div>
      {deleted.loading?<LoadingSpinner label="Loading deleted investments..."/>:deleted.error?<p className="error-banner">{deleted.error} <button onClick={reload}>Retry</button></p>:!deleted.data?.length?<p className="section-intro">No recently deleted holdings.</p>:deleted.data.map(row=><div className="investment-deleted-row" key={row.id}><div><strong>{row.name}</strong><p className="section-intro">Restore by {priceTime.format(new Date(row.restoreUntil))} IST</p></div><button className="secondary-button" disabled={restoring!=null} onClick={()=>restore(row.id)}>Restore {row.name}</button></div>)}</section>}
    {result.loading ? <PortfolioSkeleton /> :
      result.error ? <section className="data-panel"><p className="error-banner" role="alert">{result.error}</p>
        <button className="secondary-button" onClick={reload}>Retry</button></section> :
        !portfolio.holdings.length ? <section className="overview-card">
          <span className="overview-icon"><BriefcaseBusiness size={25} /></span>
          <h2>No investments yet</h2><p>Add a holding to see your portfolio totals and allocation.</p><div className="page-actions mt-4"><button className="primary-button" onClick={()=>setModal({mode:'create'})}>Add investment</button><button className="secondary-button" onClick={clearFilters}>Clear filters</button></div></section> :
          <>
            {(portfolio.totals.unpricedHoldings>0||portfolio.totals.staleHoldings>0)&&<section className="investment-price-warning" role="status"><div><strong>Some prices need attention</strong><p>{portfolio.totals.unpricedHoldings>0?`${portfolio.totals.unpricedHoldings} ${portfolio.totals.unpricedHoldings===1?'holding has':'holdings have'} no current price. `:''}{portfolio.totals.staleHoldings>0?`${portfolio.totals.staleHoldings} stale ${portfolio.totals.staleHoldings===1?'valuation':'valuations'}. `:''}Unavailable and stale day changes are excluded from day-change totals.</p></div><button className="secondary-button" onClick={reload}><RefreshCw size={16}/>Retry prices</button></section>}
            <PortfolioSummary totals={totals} count={visible.length} filtered={filtered}/>
            <Suspense fallback={<PortfolioSkeleton />}>
              <PortfolioAllocation holdings={holdings} threshold={portfolio.concentrationThreshold} />
            </Suspense>
            <section className="investment-holdings" aria-labelledby="holdings-heading"><div className="panel-heading"><div><h2 id="holdings-heading">Holdings</h2><p className="section-intro">{visible.length} of {holdings.length} holdings</p></div><div className="investment-segmented" role="group" aria-label="Holdings view"><button type="button" aria-pressed={activeView==='cards'} onClick={()=>changeView('cards')}><LayoutGrid size={17}/>Cards</button><button type="button" aria-pressed={activeView==='table'} onClick={()=>changeView('table')}><List size={17}/>Table</button></div></div>
              <div className="investment-filters"><label className="field"><span>Search holdings</span><div className="investment-search"><Search size={18} aria-hidden="true"/><input aria-label="Search holdings" value={search} onChange={event=>setSearch(event.target.value)} placeholder="Name or symbol"/></div></label>
                <label className="field"><span>Asset type</span><select aria-label="Asset type" value={asset} onChange={event=>setAsset(event.target.value)}><option value="">All asset types</option>{Object.entries(assetTypes).map(([key,label])=><option key={key} value={key}>{label}</option>)}</select></label>
                <button className="secondary-button" onClick={clearFilters}>Clear filters</button></div>
              {!visible.length?<div className="data-panel table-empty"><div><h2>No matching holdings</h2><p className="section-intro">Try a different name, symbol or asset type.</p><button className="secondary-button mt-4" onClick={clearFilters}>Clear filters</button></div></div>:activeView==='table'?<InvestmentTable holdings={visible} sort={sort} onSort={changeSort} onEdit={edit} onDelete={remove}/>:<div className="investment-card-grid">{visible.map(holding=><InvestmentCard key={holding.id} holding={holding} onEdit={edit} onDelete={remove}/>)}</div>}
            </section>
          </>}
    {modal && <InvestmentDialog {...modal} marketEnabled={portfolio?.marketEnabled} close={close} finish={finish} />}
  </main>;
}

function InvestmentDialog({ mode, holding, marketEnabled, close, finish }) {
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [type, setType] = useState(holding?.type ?? '');
  const [automatic, setAutomatic] = useState(Boolean(holding?.instrumentKey));
  const [instrument, setInstrument] = useState(holding?.instrumentKey ? { key: holding.instrumentKey } : null);
  const [symbol,setSymbol]=useState(holding?.symbol ?? '');
  const removing = mode === 'delete';
  const title = removing ? 'Delete investment?' : holding ? 'Edit investment' : 'Add investment';
  const today = todayInIndia();

  async function submit(event) {
    event.preventDefault();
    if (busy) return;
    const data = Object.fromEntries(new FormData(event.currentTarget));
    if (!removing && automatic) {
      if (!instrument) return;
      data.instrumentKey = instrument.key;
    }
    setBusy(true);
    setError('');
    try {
      await privateRequest({
        method: removing ? 'DELETE' : holding ? 'PUT' : 'POST',
        url: holding ? '/investments/' + holding.id : '/investments',
        data: removing ? undefined : data,
      });
      finish(removing ? 'Investment deleted.' : holding ? 'Investment updated.' : 'Investment added.',removing?holding:null);
    } catch (failure) {
      setError(errorMessage(failure));
      setBusy(false);
    }
  }

  return <ConfirmationModal title={title} onClose={close} busy={busy}>
    <form className="auth-form" onSubmit={submit}>
      {removing ? <p>Removes <strong>{holding.name}</strong> from your portfolio and totals. You can restore the holding from Recently deleted.</p> : <>
        <label className="field"><span>Investment name</span><input name="name" required maxLength={120} defaultValue={holding?.name} /></label>
        <label className="field"><span>Asset type</span><select name="type" required value={type} onChange={(event) => {
          const selected = event.target.value;
          setType(selected);
          if (selected === 'STOCKS') setAutomatic(true);
          if (selected === 'FIXED_DEPOSIT' || selected === 'REAL_ESTATE') setAutomatic(false);
        }}>
          <option value="">Choose an asset type</option>
          {Object.entries(assetTypes).map(([key, value]) => <option key={key} value={key}>{value}</option>)}
        </select></label>
        {type && type !== 'FIXED_DEPOSIT' && type !== 'REAL_ESTATE' && <label className="field">
          <span>Pricing</span><select value={automatic ? 'automatic' : 'manual'}
            onChange={(event) => setAutomatic(event.target.value === 'automatic')}>
            <option value="automatic">Automatic · NSE or BSE</option><option value="manual">Manual valuation</option>
          </select></label>}
        {automatic && <>
          {marketEnabled ? <InstrumentPicker value={instrument} onSelect={item=>{setInstrument(item);if(item.symbol)setSymbol(item.symbol);}} /> :
            <p className="error-banner" role="status">Connect a market-data provider on the server to enable automatic pricing.</p>}
        </>}
        <div className="form-grid"><label className="field"><span>Trading symbol (optional)</span><input name="symbol" maxLength={50} value={symbol} onChange={event=>setSymbol(event.target.value)} /></label><label className="field"><span>Sector (optional)</span><input name="sector" maxLength={80} defaultValue={holding?.sector ?? ''} placeholder="e.g. Financial services"/></label></div>
        <div className="form-grid">
          <DecimalField name="investedAmount" label={`Invested amount (${CURRENCY_SYMBOL})`} value={holding?.investedAmount} />
          {!automatic && <DecimalField name="marketValue" label={`Current total value (${CURRENCY_SYMBOL})`}
            value={holding?.instrumentKey ? undefined : holding?.marketValue} />}
          <DecimalField name="quantity" label="Quantity or units" value={holding?.quantity ?? 1} quantity />
          <label className="field"><span>Purchase date</span><input name="purchaseDate" type="date" required max={today}
            defaultValue={holding?.purchaseDate ?? today} /></label>
        </div>
        <label className="field"><span>Notes</span><textarea name="notes" rows={2} maxLength={1000} defaultValue={holding?.notes} /></label>
      </>}
      {error && <p className="error-banner" role="alert">{error}</p>}
      <div className="dialog-actions">
        <button type="button" className="secondary-button" disabled={busy} onClick={close}>Cancel</button>
        <button type="submit" className={'primary-button ' + (removing ? 'danger-button' : '')}
          disabled={busy || (!removing && automatic && !instrument)}>
          {busy ? <LoadingSpinner label="Working…" /> : removing ? 'Delete investment' : 'Save investment'}
        </button>
      </div>
    </form>
  </ConfirmationModal>;
}

function InstrumentPicker({ value, onSelect }) {
  const [query, setQuery] = useState('');
  const [matches, setMatches] = useState(null);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);

  async function search() {
    const term = query.trim();
    if (busy || term.length < 2) return;
    setBusy(true);
    setError('');
    setMatches(null);
    try {
      setMatches(await privateRequest({ url: '/investments/instruments', params: { query: term }, timeout: 45000 }));
    } catch (failure) {
      setError(errorMessage(failure));
    } finally {
      setBusy(false);
    }
  }

  return <div className="field">
    {value && <p role="status">{value.symbol ? value.symbol + ' · ' + value.exchange : 'Current listing selected'}</p>}
    <label className="field"><span>Search NSE or BSE listings</span>
      <input value={query} maxLength={50} placeholder="Company name or symbol" disabled={busy}
        onChange={(event) => { setQuery(event.target.value); setMatches(null); setError(''); }}
        onKeyDown={(event) => { if (event.key === 'Enter') { event.preventDefault(); search(); } }} />
    </label>
    <button type="button" className="secondary-button" disabled={busy || query.trim().length < 2} onClick={search}>
      {busy ? 'Searching…' : 'Find listing'}
    </button>
    {error && <p className="error-banner" role="alert">{error}</p>}
    {matches?.length === 0 && <p role="status">No matching listings.</p>}
    {!!matches?.length && <ul className="max-h-48 overflow-y-auto">
      {matches.map((match) => <li key={match.key}>
        <button type="button" className="secondary-button mt-1 w-full" aria-pressed={value?.key === match.key}
          onClick={() => { onSelect(match); setMatches(null); }}>
          {match.symbol} · {match.exchange} · {match.name}
        </button>
      </li>)}
    </ul>}
  </div>;
}

function DecimalField({ name, label, value, quantity }) {
  const pattern = quantity ? '[0-9]{1,13}([.][0-9]{1,6})?' : '[0-9]{1,17}([.][0-9]{1,2})?';
  return <label className="field"><span>{label}</span><input name={name} inputMode="decimal" pattern={pattern}
    required defaultValue={value} /></label>;
}
