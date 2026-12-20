import { useMemo, useState } from 'react';
import { Cell, Pie, PieChart, ResponsiveContainer, Tooltip } from 'recharts';
import { currency } from '../utils/finance';
import { allocationSlices } from '../utils/investments';

const colors = ['#146344','#4f9275','#8eba7c','#576d83','#a8915b','#9c728a','#6f8074'];
const modes=[['asset','By asset class'],['holding','By holding'],['sector','By sector']];

export default function PortfolioAllocation({ holdings, threshold = 40 }) {
  const [mode,setMode]=useState('asset');
  const [active,setActive]=useState(null);
  const slices=useMemo(()=>allocationSlices(holdings,mode).map((slice,index)=>({...slice,color:colors[index%colors.length]})),[holdings,mode]);
  const largest=holdings.filter(row=>row.portfolioShare!=null&&Number(row.portfolioShare)>Number(threshold))
    .sort((a,b)=>Number(b.portfolioShare)-Number(a.portfolioShare))[0];
  return <section className="data-panel portfolio-allocation">
    <div className="panel-heading"><div><h2>Portfolio allocation</h2><p className="section-intro">Share of the complete priced portfolio</p></div>
      <div className="investment-segmented" role="group" aria-label="Allocation grouping">{modes.map(([key,label])=><button key={key} type="button" aria-pressed={mode===key} onClick={()=>{setMode(key);setActive(null);}}>{label}</button>)}</div></div>
    {!slices.length?<p className="table-empty">Allocation is available once a holding has a positive current value.</p>:
      <div className="investment-allocation-grid">
        <div className="investment-donut" aria-hidden="true"><ResponsiveContainer width="100%" height="100%"><PieChart accessibilityLayer={false}><Pie data={slices} dataKey="chartValue" nameKey="label" innerRadius="55%" outerRadius="85%" onMouseEnter={(_,index)=>setActive(slices[index].key)} onMouseLeave={()=>setActive(null)}>
          {slices.map(slice=><Cell key={slice.key} fill={slice.color} stroke={active===slice.key?'#132f27':'#ffffff'} strokeWidth={active===slice.key?3:1} opacity={active&&active!==slice.key?0.4:1}/>)}</Pie><Tooltip formatter={(_,__,item)=>[currency.format(item.payload.value),item.payload.label]}/></PieChart></ResponsiveContainer></div>
        <div className="allocation-legend" role="table" aria-label={'Portfolio allocation '+modes.find(([key])=>key===mode)[1]}><div className="allocation-legend-row allocation-legend-header" role="row"><span role="columnheader">Name</span><span role="columnheader">Value</span><span role="columnheader">Share</span></div>
          {slices.map(slice=><div role="row" key={slice.key} tabIndex={0} className={'allocation-legend-row'+(active===slice.key?' allocation-active':'')} onMouseEnter={()=>setActive(slice.key)} onMouseLeave={()=>setActive(null)} onFocus={()=>setActive(slice.key)} onBlur={()=>setActive(null)} title={slice.members?.map(item=>`${item.label}: ${currency.format(item.value)} (${item.percentage}%)`).join('\n')}>
            <span role="cell"><i style={{background:slice.color}} aria-hidden="true"/>{slice.label}{slice.members&&<small> ({slice.members.length})</small>}{slice.members&&<span className="allocation-members"><strong>Included holdings</strong>{slice.members.map((item,index)=><span key={index}>{item.label} · {currency.format(item.value)} · {item.percentage}%</span>)}</span>}</span><span role="cell">{currency.format(slice.value)}</span><strong role="cell">{slice.percentage}%</strong>
          </div>)}</div>
      </div>}
    {largest&&<p className="investment-concentration" role="status">One holding makes up {Number(largest.portfolioShare).toFixed(2)}% of your portfolio ({largest.name}).</p>}
  </section>;
}
