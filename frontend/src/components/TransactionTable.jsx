import { Pencil, Trash2 } from 'lucide-react';
import { currency, paymentMethods, shortDate } from '../utils/finance';

export function TransactionTable({ items, onEdit, onDelete }) {
  if (!items.length) return <p className="table-empty">No transactions found.</p>;

  return <div className="table-scroll">
    <table className="transaction-table">
      <thead><tr><th scope="col">Description</th><th scope="col">Category</th><th scope="col">Date</th>
        {onEdit && <th scope="col">Payment</th>}<th scope="col" className="amount">Amount</th>
        {onEdit && <th scope="col" className="amount">Actions</th>}
      </tr></thead>
      <tbody>
        {items.map((row) => <tr key={row.id}>
          <th scope="row">{row.description}{row.notes && <span className="row-note">{row.notes}</span>}</th>
          <td>{row.category.code === 'OTHER' ? 'Miscellaneous' : row.category.name}
            {row.classification === 'REFUND' && <span className="row-note">Refund</span>}
            {onEdit && row.categorySource && <span className="row-note">
              {({ SYSTEM_RULE: 'Rule', USER_RULE: 'Learned', LLM: 'AI', DEFAULT: 'Default', MANUAL: 'Manual' })[row.categorySource]}
              {row.needsReview ? ' | Needs review' : ''}</span>}
          </td><td>{shortDate.format(new Date(row.transactionDate))}</td>
          {onEdit && <td>{paymentMethods[row.paymentMethod]}</td>}
          <td className={'amount ' + (row.type === 'INCOME' ? 'positive' : '')}>
            {row.type === 'INCOME' ? '+' : '−'}{currency.format(row.amount)}
          </td>
          {onEdit && <td><div className="row-actions">
            <button type="button" onClick={() => onEdit(row)} aria-label={'Edit ' + row.description}><Pencil size={16} /></button>
            <button type="button" onClick={() => onDelete(row)} aria-label={'Delete ' + row.description}><Trash2 size={16} /></button>
          </div></td>}
        </tr>)}
      </tbody>
    </table>
  </div>;
}
