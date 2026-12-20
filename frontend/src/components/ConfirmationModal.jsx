import { useEffect, useRef } from 'react';
import { X } from 'lucide-react';

export function ConfirmationModal({ title, onClose, busy, children, wide = false, className = '' }) {
  const dialog = useRef(null);
  useEffect(() => {
    const element = dialog.current;
    const previous = document.activeElement;
    element.showModal();
    element.querySelector('[data-initial-focus]')?.focus();
    return () => { element.close(); if (previous?.isConnected) previous.focus(); };
  }, []);

  function keepTabInDialog(event) {
    if (event.key !== 'Tab') return;
    const focusable = [...dialog.current.querySelectorAll('button, a[href], input, select, textarea, summary, [tabindex]')]
      .filter(element => !element.disabled && element.tabIndex >= 0 && element.getClientRects().length && getComputedStyle(element).visibility !== 'hidden');
    if (!focusable.length) return;
    const first = focusable[0], last = focusable[focusable.length - 1];
    if (event.shiftKey && document.activeElement === first) { event.preventDefault(); last.focus(); }
    else if (!event.shiftKey && document.activeElement === last) { event.preventDefault(); first.focus(); }
  }

  return <dialog ref={dialog} className={`${wide ? 'app-dialog app-dialog-wide' : 'app-dialog'} ${className}`} aria-labelledby="modal-title"
    onKeyDown={keepTabInDialog} onCancel={(event) => { event.preventDefault(); if (!busy) onClose(); }}>
    <div className="dialog-header"><h2 id="modal-title">{title}</h2>
      <button type="button" disabled={busy} onClick={onClose} aria-label="Close"><X size={20} /></button>
    </div>
    {children}
  </dialog>;
}
