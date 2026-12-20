import { PDFDocument, StandardFonts, rgb } from 'pdf-lib';

const W = 595, H = 842, M = 42, CONTENT = W - M * 2;
const C = {
  ink: rgb(.07, .19, .16), green: rgb(.10, .41, .29), muted: rgb(.31, .40, .37),
  mint: rgb(.91, .96, .93), light: rgb(.97, .98, .97), line: rgb(.86, .90, .87),
  white: rgb(1, 1, 1), amber: rgb(.61, .28, .08), amberBg: rgb(1, .96, .90),
  red: rgb(.65, .19, .17), redBg: rgb(.99, .93, .92),
};
const money = new Intl.NumberFormat('en-IN', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
const date = new Intl.DateTimeFormat('en-GB', { day: 'numeric', month: 'short', year: 'numeric', timeZone: 'UTC' });
const asMoney = value => value == null ? 'Unavailable' : 'INR ' + money.format(Number(value));
const asPct = value => value == null ? 'Unavailable' : Number(value).toFixed(2) + '%';
const asDate = value => value ? date.format(new Date(value)) : 'Unavailable';
const label = value => String(value || '').toLowerCase().replaceAll('_', ' ').replace(/\b\w/g, ch => ch.toUpperCase());
const numeric = value => Number(value ?? 0);

function clean(value) {
  return String(value ?? '').replaceAll('\u20b9', 'INR ').replace(/[\u2013\u2014]/g, '-')
    .replace(/[\u2018\u2019]/g, "'").replace(/[\u201c\u201d]/g, '"')
    .normalize('NFKD').replace(/[\u0300-\u036f]/g, '').replace(/[^\x20-\x7e\n\t]/g, '?');
}

function createLayout(pdf, fonts, range) {
  let page;
  const { regular, bold } = fonts;
  function rect(x, top, width, height, color) {
    if (width > 0 && height > 0) page.drawRectangle({ x, y: H - top - height, width, height, color });
  }
  function text(value, x, top, { size = 10, color = C.ink, font = regular, align = 'left' } = {}) {
    const safe = clean(value);
    const width = font.widthOfTextAtSize(safe, size);
    page.drawText(safe, { x: align === 'right' ? x - width : x, y: H - top, size, font, color });
  }
  function fit(value, width, size, font = regular) {
    const safe = clean(value);
    if (font.widthOfTextAtSize(safe, size) <= width) return safe;
    let clipped = safe;
    while (clipped.length && font.widthOfTextAtSize(clipped + '...', size) > width) clipped = clipped.slice(0, -1);
    return clipped + '...';
  }
  function wrap(value, width, size, font = regular) {
    const lines = [];
    for (const paragraph of clean(value).split('\n')) {
      let line = '';
      for (const word of paragraph.split(/\s+/)) {
        let remaining = word;
        if (!remaining) continue;
        if (line && font.widthOfTextAtSize(line + ' ' + remaining, size) > width) {
          lines.push(line); line = '';
        }
        while (remaining && font.widthOfTextAtSize(remaining, size) > width) {
          let length = remaining.length;
          while (length > 1 && font.widthOfTextAtSize(remaining.slice(0, length), size) > width) length--;
          lines.push(remaining.slice(0, length)); remaining = remaining.slice(length);
        }
        if (remaining) line = line ? line + ' ' + remaining : remaining;
      }
      if (line) lines.push(line);
    }
    return lines;
  }
  function para(value, x, top, width, { size = 10, color = C.ink, font = regular, leading = 14 } = {}) {
    const lines = wrap(value, width, size, font);
    lines.forEach((line, index) => text(line, x, top + index * leading, { size, color, font }));
    return top + lines.length * leading;
  }
  function startPage(section, title, subtitle) {
    page = pdf.addPage([W, H]);
    rect(0, 0, W, 120, C.ink);
    rect(M, 23, 25, 25, C.mint);
    page.drawSvgPath('M19 54C20 35 36 20 55 20H80V31H55C42 31 31 40 30 54Z',
      { x: M, y: H - 23, scale: 25 / 104, color: C.ink });
    page.drawSvgPath('M24 72H51C64 72 73 63 74 50H86C85 69 70 84 51 84H24Z',
      { x: M, y: H - 23, scale: 25 / 104, color: C.green });
    text('FINFLOW', M + 34, 40, { size: 12, font: bold, color: C.white });
    text(section.toUpperCase(), W - M, 39, { size: 9, color: C.mint, align: 'right' });
    text(title, M, 80, { size: 25, font: bold, color: C.white });
    text(fit(subtitle, CONTENT, 10), M, 102, { size: 10, color: C.mint });
  }
  function heading(title, top, note) {
    text(title, M, top, { size: 16, font: bold });
    if (note) text(fit(note, 280, 9), W - M, top, { size: 9, color: C.muted, align: 'right' });
    rect(M, top + 9, CONTENT, 1, C.line);
  }
  function cards(items, top, height = 76) {
    const gap = 8, width = (CONTENT - gap * (items.length - 1)) / items.length;
    items.forEach((item, index) => {
      const x = M + index * (width + gap);
      rect(x, top, width, height, item.background || C.mint);
      text(fit(item.label, width - 20, 9), x + 10, top + 19, { size: 9, color: C.muted });
      const safe = clean(item.value);
      const size = Math.min(17, (width - 20) / bold.widthOfTextAtSize(safe, 1));
      text(safe, x + 10, top + 42, { size, font: bold, color: item.color || C.green });
      if (item.note) para(item.note, x + 10, top + 58, width - 20, { size: 8, color: C.muted, leading: 10 });
    });
  }
  function barRow(title, value, share, top, color = C.green) {
    text(fit(title, 142, 10), M, top, { size: 10 });
    rect(M + 155, top - 8, 185, 8, C.light);
    rect(M + 155, top - 8, 185 * Math.max(0, Math.min(1, share)), 8, color);
    text(asPct(share * 100), M + 388, top, { size: 9, color: C.muted, align: 'right' });
    text(fit(value, 114, 10, bold), W - M, top, { size: 10, font: bold, align: 'right' });
  }
  function noteBox(title, body, top, background = C.light, accent = C.green) {
    const lines = wrap(body, CONTENT - 30, 10);
    const height = 40 + lines.length * 14;
    rect(M, top, CONTENT, height, background);
    rect(M, top, 3, height, accent);
    text(title, M + 14, top + 20, { size: 11, font: bold, color: accent });
    para(body, M + 14, top + 37, CONTENT - 30, { size: 10, leading: 14 });
    return top + height + 9;
  }
  function footer() {
    const pages = pdf.getPages();
    pages.forEach((p, index) => {
      page = p;
      rect(M, 792, CONTENT, 1, C.line);
      text('FINFLOW  |  Private financial report  |  ' + range, M, 809, { size: 8, color: C.muted });
      text((index + 1) + ' / ' + pages.length, W - M, 809, { size: 9, font: bold, align: 'right', color: C.green });
    });
  }
  return { startPage, rect, text, para, fit, heading, cards, barRow, noteBox, footer, regular, bold };
}

function buildInsights(data, investments, budgets, goals, rows) {
  const risks = [], actions = [], strengths = [];
  const income = numeric(data.income), expenses = numeric(data.expenses), savings = numeric(data.savings);
  const rate = income > 0 ? numeric(data.periodSavingsRate ?? 100 * savings / income) : null;
  const total = investments?.portfolio?.totals;
  const largest = rows[0];

  if (!income && !expenses) {
    risks.push('No transactions were recorded for this period. The report may be incomplete.');
    actions.push('Import missing bank statements or add transactions so future comparisons reflect real activity.');
  } else if (savings < 0) {
    risks.push('Spending exceeded recorded income by ' + asMoney(-savings) + '. Check whether this reflects one-off costs or delayed income.');
    actions.push('Cover essential bills first, review optional purchases, and set a manageable category limit for the next period.');
  } else if (income > 0 && rate >= 20) {
    strengths.push('Recorded net savings were ' + asPct(rate) + ' of income, meeting a common 20% savings guideline.');
    actions.push('Consider directing part of the actual surplus to an emergency reserve or priority goal after upcoming bills are covered.');
  } else if (income > 0) {
    risks.push('Recorded net savings were ' + asPct(rate) + ' of income. A common starting target is 20% of take-home pay, adjusted for essential costs.');
    actions.push('Choose a sustainable savings amount and increase it gradually as income and expenses allow.');
  } else {
    risks.push('No income was recorded in the selected period. A savings rate cannot be calculated.');
    actions.push('Check the reporting dates and verify that income entries are complete.');
  }
  if (numeric(data.availableBalance) < 0) risks.push('Available cash is negative. Review recorded balances and upcoming essential payments.');
  if (largest && expenses > 0 && largest.amount / expenses >= .5) {
    risks.push(largest.category + ' represents ' + asPct(largest.amount / expenses * 100) + ' of recorded spending.');
    actions.push('Review the largest charges in ' + largest.category + '. Look for avoidable or recurring costs while preserving necessities.');
  }
  if (budgets === null) risks.push('Current monthly budget details were unavailable.');
  else if (budgets.length) {
    const warnings = budgets.filter(b => numeric(b.utilization) >= 80).sort((a, b) => numeric(b.utilization) - numeric(a.utilization));
    if (warnings.length) {
      risks.push(warnings.length + ' current-month budget(s) are at least 80% used. The highest is ' + warnings[0].category.name + ' at ' + asPct(warnings[0].utilization) + '.');
      actions.push('Check remaining monthly budget before discretionary purchases.');
    } else strengths.push('All recorded current-month category budgets are below 80% utilization.');
  } else actions.push('Set monthly limits for regular spending categories to make future overspending visible.');

  if (total && investments.holdings.length) {
    if (total.unpricedHoldings > 0) risks.push(total.unpricedHoldings + ' investment(s) have no current price. Portfolio value and performance coverage are incomplete.');
    if (investments.comparableHoldings < investments.holdings.length)
      risks.push('Selected-period growth is available for ' + investments.comparableHoldings + ' of ' + investments.holdings.length + ' holdings.');
    const allocation = [...investments.portfolio.allocation].sort((a, b) => numeric(b.percentage) - numeric(a.percentage));
    if (allocation[0] && numeric(allocation[0].percentage) >= 60) {
      risks.push(asPct(allocation[0].percentage) + ' of priced assets are in ' + label(allocation[0].type) + ', increasing exposure to that asset class.');
      actions.push('Review concentration and align investments with your time horizon and ability to tolerate losses.');
    }
    if (total.profitLoss != null && numeric(total.profitLoss) >= 0)
      strengths.push('The tracked portfolio has a positive or neutral unrealized result relative to recorded purchase cost.');
    if (total.profitLoss != null && numeric(total.profitLoss) < 0)
      risks.push('The current portfolio value is below recorded purchase cost. Review the investment purpose and time horizon before making changes.');
  } else if (!total) risks.push('Investment data was unavailable when this report was generated.');
  else actions.push('Record any existing investments to track their value and growth over time.');

  if (goals === null) risks.push('Savings goal details were unavailable.');
  else if (goals.length) {
    const open = goals.filter(goal => numeric(goal.remaining) > 0);
    const overdue = open.filter(goal => goal.overdue);
    if (goals.some(goal => numeric(goal.remaining) <= 0)) strengths.push('At least one savings goal has reached its recorded target.');
    if (overdue.length) risks.push(overdue.length + ' savings goal(s) have passed their target date with an amount remaining.');
    if (open.length) {
      const next = [...open].filter(goal => !goal.overdue).sort((a, b) => a.targetDate.localeCompare(b.targetDate))[0];
      if (next) actions.push('For ' + next.name + ', set aside ' + asMoney(next.monthlyRequired) + ' per month if your cash flow allows.');
      else actions.push('Review overdue savings goals and set realistic new target dates.');
    }
  } else actions.push('Create a savings goal for an emergency reserve or another priority you want to fund.');
  if (!strengths.length) strengths.push('Regularly recording income, expenses and investments gives you a useful foundation for planning.');
  if (!risks.length) risks.push('No threshold-based warnings were found in the provided records. Continue checking bills and valuation dates.');
  if (!actions.length) actions.push('Review your spending and holdings regularly and update your financial goals as circumstances change.');
  return { risks, actions, strengths };
}

export async function createReport(data, periodLabel, investmentReport, budgets = null, goals = null) {
  const pdf = await PDFDocument.create();
  pdf.setTitle('FINFLOW | Personal financial report');
  pdf.setAuthor('FINFLOW');
  const regular = await pdf.embedFont(StandardFonts.Helvetica);
  const bold = await pdf.embedFont(StandardFonts.HelveticaBold);
  const range = data.start === data.end ? asDate(data.start) : asDate(data.start) + ' - ' + asDate(data.end);
  const l = createLayout(pdf, { regular, bold }, range);
  const rows = (data.expenseCategories || []).map(row => ({ ...row, amount: numeric(row.amount),
    category: row.category === 'Other' ? 'Miscellaneous' : row.category })).sort((a, b) => b.amount - a.amount);
  const totalExpenses = numeric(data.expenses);
  const savingsRate = numeric(data.income) > 0 ? data.periodSavingsRate ?? 100 * numeric(data.savings) / numeric(data.income) : null;
  const report = investmentReport;
  const portfolio = report?.portfolio;
  const totals = portfolio?.totals;
  const insights = buildInsights(data, report, budgets, goals, rows);

  // Page 1: executive overview
  l.startPage('01 / Financial overview', 'Personal financial report', periodLabel + '  |  ' + range + '  |  INR');
  l.cards([
    { label: 'Income', value: asMoney(data.income) },
    { label: 'Expenses', value: asMoney(data.expenses) },
    { label: 'Net savings', value: asMoney(data.savings), color: numeric(data.savings) < 0 ? C.red : C.green },
    { label: 'Savings rate', value: asPct(savingsRate), note: 'Selected period' },
  ], 139, 74);
  l.heading('Cash position', 241, 'As of ' + asDate(data.end));
  l.cards([
    { label: 'Available balance', value: asMoney(data.availableBalance), color: numeric(data.availableBalance) < 0 ? C.red : C.green, background: C.light },
    { label: 'Reserved for goals', value: asMoney(data.goalSavings), background: C.light },
    { label: 'Cash including goals', value: asMoney(data.balance), background: C.light },
  ], 255, 66);
  l.heading('Spending by category', 351, 'Selected reporting period');
  const displayed = rows.length > 8 ? [...rows.slice(0, 7), { category: 'Other categories', amount: rows.slice(7).reduce((sum, row) => sum + row.amount, 0) }] : rows;
  if (!displayed.length) l.para('No recorded expenses in this period.', M, 381, CONTENT, { color: C.muted });
  displayed.forEach((row, i) => l.barRow(row.category, asMoney(row.amount), totalExpenses > 0 ? row.amount / totalExpenses : 0, 382 + i * 24));
  const cashTop = 388 + Math.max(displayed.length, 1) * 24;
  l.noteBox('At a glance', insights.strengths[0] + ' ' + (rows[0] ? 'Largest expense category: ' + rows[0].category + ' (' + asMoney(rows[0].amount) + ').' : ''), cashTop);

  // Page 2: investment overview and coverage
  l.startPage('02 / Investments', 'Investment performance', periodLabel + '  |  ' + range);
  l.cards([
    { label: 'Invested capital', value: asMoney(totals?.investedAmount), note: 'Current holdings' },
    { label: 'Portfolio market value', value: asMoney(totals?.marketValue), note: totals?.unpricedHoldings ? 'Partial valuation' : 'Latest available' },
    { label: 'Unrealized gain / loss', value: asMoney(totals?.profitLoss), note: 'Compared with purchase cost', color: numeric(totals?.profitLoss) < 0 ? C.red : C.green },
  ], 138, 80);
  l.cards([
    { label: 'Unrealized return on cost', value: asPct(totals?.returnPercentage), background: C.light },
    { label: 'Selected-period growth', value: asPct(report?.periodReturn), note: report ? report.comparableHoldings + '/' + report.holdings.length + ' holdings covered' : 'No period data', background: C.light, color: numeric(report?.periodReturn) < 0 ? C.red : C.green },
    { label: 'Period value change', value: asMoney(report?.periodChange), note: 'Covered holdings only', background: C.light, color: numeric(report?.periodChange) < 0 ? C.red : C.green },
  ], 227, 78);
  l.heading('Growth calculation', 336, 'Comparable current holdings');
  l.para('Opening value: ' + asMoney(report?.comparableOpeningValue) + '    Closing value: ' + asMoney(report?.comparableClosingValue),
    M, 360, CONTENT, { font: bold });
  l.para('Capital in current holdings purchased this period: ' + asMoney(report?.investedDuringPeriod), M, 379, CONTENT, { color: C.muted });
  l.para('Period growth compares observed values or stock closing prices for covered holdings. It excludes dividends, fees, taxes, sold positions and the effect of changing units. Newly purchased holdings show since-purchase change separately.',
    M, 400, CONTENT, { size: 9, color: C.muted, leading: 13 });
  l.heading('Investment allocation', 461, 'Share of priced holdings');
  const allocation = [...(portfolio?.allocation || [])].sort((a, b) => numeric(b.percentage) - numeric(a.percentage));
  if (!allocation.length) l.para('No priced holdings to display.', M, 490, CONTENT, { color: C.muted });
  allocation.slice(0, 7).forEach((row, i) => l.barRow(label(row.type), asMoney(row.value), numeric(row.percentage) / 100, 492 + i * 24));
  const investmentTop = 503 + Math.max(1, Math.min(7, allocation.length)) * 24;
  const noObservationInPeriod = report?.holdings.length > 0 && report.holdings.every(item => item.closingDate && item.closingDate < report.start);
  l.noteBox('Valuation coverage', report && report.holdings.length ? (report.periodReturn == null
    ? (noObservationInPeriod
      ? 'No valuation was published during the selected period. Latest available prices are shown in the holdings table.'
      : 'Opening or closing prices were unavailable for the selected period. Historical prices and recorded valuations are refreshed automatically.')
    : 'Growth is calculated for ' + report.comparableHoldings + ' covered holdings. Market prices are dated closing prices; manual values are the last recorded observations.')
    : 'No investment performance can be calculated from the available holding records.', investmentTop, C.light);

  // Detailed holdings, with explicit valuation dates and continuation pages.
  const holdings = report?.holdings || [];
  for (let offset = 0; offset < holdings.length; offset += 10) {
    l.startPage('03 / Investment details', 'Holdings and returns', periodLabel + '  |  ' + range + '  |  All values in INR');
    const subset = holdings.slice(offset, offset + 10);
    l.rect(M, 139, CONTENT, 27, C.mint);
    l.text('HOLDING / TYPE', M + 8, 156, { size: 9, font: bold });
    ['COST', 'LATEST VALUE', 'PERIOD RATE', 'SINCE BUY'].forEach((head, i) =>
      l.text(head, [282, 385, 471, 546][i], 156, { size: 8, font: bold, align: 'right' }));
    subset.forEach((item, i) => {
      const h = item.holding, top = 174 + i * 58;
      if (i % 2 === 0) l.rect(M, top - 4, CONTENT, 55, C.light);
      l.text(l.fit(h.name, 154, 10, bold), M + 8, top + 8, { font: bold, size: 10 });
      l.text(l.fit(label(h.type), 154, 9), M + 8, top + 22, { size: 9, color: C.muted });
      const number = value => value == null ? '-' : money.format(Number(value));
      l.text(l.fit(number(h.investedAmount), 92, 9), 282, top + 8, { size: 9, align: 'right' });
      l.text(l.fit(number(h.marketValue), 94, 9), 385, top + 8, { size: 9, align: 'right' });
      const periodValue = item.basis === 'Since purchase' ? '-' : asPct(item.returnPercentage);
      l.text(l.fit(periodValue, 80, 9), 471, top + 8, { size: 9, align: 'right', color: numeric(item.returnPercentage) < 0 ? C.red : C.green });
      const sincePurchase = item.basis === 'Since purchase' ? item.returnPercentage : h.returnPercentage;
      l.text(l.fit(asPct(sincePurchase), 68, 9), 546, top + 8, { size: 9, align: 'right', color: numeric(sincePurchase) < 0 ? C.red : C.green });
      const measurement = item.openingDate && item.closingDate && item.returnPercentage != null
        ? asDate(item.openingDate) + ' to ' + asDate(item.closingDate) + ' | ' + item.basis + ' | Change ' + asMoney(item.change)
        : item.basis + (item.closingDate ? ' | Last observed ' + asDate(item.closingDate) : '');
      l.text(l.fit(measurement, CONTENT - 16, 8), M + 8, top + 39, { size: 8, color: C.muted });
    });
    l.text('Holdings ' + (offset + 1) + '-' + (offset + subset.length) + ' of ' + holdings.length, M, 775, { size: 9, color: C.muted });
  }

  if (Number(data.loanLiabilities) > 0 || Number(data.loanPrincipalPaid) > 0 || Number(data.loanInterestPaid) > 0 || Number(data.upcomingPayments) > 0) {
    l.startPage('04 / Bills and loans', 'Payment commitments and liabilities', periodLabel + '  |  ' + range);
    l.cards([
      { label: 'Tracked net worth', value: asMoney(data.totalWealth) },
      { label: 'Outstanding loan principal', value: asMoney(data.loanLiabilities) },
      { label: 'Upcoming payments', value: asMoney(data.upcomingPayments), note: 'Next 30 days' },
    ], 139, 74);
    l.heading('Loan repayments in selected period', 246, 'Based on linked paid transactions');
    l.cards([
      { label: 'Principal repaid', value: asMoney(data.loanPrincipalPaid) },
      { label: 'Interest paid', value: asMoney(data.loanInterestPaid) },
      { label: 'Monthly EMI', value: asMoney(data.monthlyEmi), note: 'Current month' },
    ], 261, 75);
    l.noteBox('Repayment commitment', 'EMI-to-income ratio: ' + asPct(data.emiToIncomeRatio) + '. A commonly used budgeting guideline is around 40-50% of income. Review actual payment commitments, emergency reserves and other essential spending.', 365, C.light);
    l.para('Tracked net worth includes cash, reserved goal savings within cash, and priced investments, less outstanding loan principal. Loan principal repayments reduce liabilities; interest is a financing cost. FINFLOW tracks payments; it does not make them.', M, 470, CONTENT, { color: C.muted });
  }
  // Final section: personalized priorities and practical next steps.
  l.startPage('04 / Financial action plan', 'Risks and opportunities', periodLabel + '  |  Based on your recorded financial information');
  let top = 147;
  const sections = [
    ['Positive indicators', insights.strengths, C.mint, C.green],
    ['Risks and items to review', insights.risks, C.amberBg, C.amber],
    ['Practical next steps', insights.actions, C.light, C.green],
  ];
  for (const [title, points, background, accent] of sections) {
    // Break longer sections into small groups to keep every paragraph readable.
    const groups = [];
    for (let i = 0; i < points.length; i += 3) groups.push(points.slice(i, i + 3));
    for (const [index, group] of groups.entries()) {
      const estimate = 44 + group.reduce((sum, point) => sum + Math.ceil(clean(point).length / 90) * 14, 0);
      if (top + estimate > 755) {
        l.startPage('04 / Financial action plan', 'Risks and opportunities', 'Continued  |  ' + range);
        top = 147;
      }
      top = l.noteBox(title + (index ? ' (continued)' : ''), group.map(point => '- ' + point).join('\n'), top, background, accent);
    }
  }
  if (top + 60 > 770) {
    l.startPage('04 / Financial action plan', 'Report information', range);
    top = 148;
  }
  l.para('Education and planning guidance only. Review your complete finances, obligations and investment risks before making decisions. Pricing and transaction coverage may be incomplete.',
    M, top + 10, CONTENT, { size: 9, color: C.muted, leading: 13 });
  l.footer();
  return pdf.save();
}
