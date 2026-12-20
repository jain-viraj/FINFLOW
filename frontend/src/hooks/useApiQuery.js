import { useEffect, useState } from 'react';
import { errorMessage, privateRequest, readQuoteEvents } from '../services/api';

export function useApiQuery(url, refreshKey = 0, watchMarket = false, refreshOnFocus = false) {
  const [result, setResult] = useState({});
  useEffect(() => {
    const controller = new AbortController();
    const { signal } = controller;
    let reconnect;
    let queued;
    let requesting = false;
    let pending = false;

    async function load(initial = false) {
      requesting = true;
      try {
        const data = await privateRequest({ url, signal });
        if (signal.aborted) return;
        setResult({ url, refreshKey, data });
        if (initial && watchMarket && data.marketEnabled) connect();
      } catch (error) {
        if (!signal.aborted && initial) setResult({ url, refreshKey, error: errorMessage(error) });
      } finally {
        requesting = false;
        if (pending) scheduleRefresh();
      }
    }

    function scheduleRefresh() {
      if (signal.aborted) return;
      pending = true;
      if (requesting || queued) return;
      queued = setTimeout(() => {
        queued = undefined;
        pending = false;
        load();
      }, 250);
    }

    async function connect() {
      try {
        await readQuoteEvents(signal, scheduleRefresh);
      } catch {
        scheduleRefresh();
      }
      if (!signal.aborted) reconnect = setTimeout(connect, 1500);
    }

    load(true);
    if (refreshOnFocus) window.addEventListener('focus', scheduleRefresh);
    return () => {
      controller.abort();
      if (refreshOnFocus) window.removeEventListener('focus', scheduleRefresh);
      clearTimeout(queued);
      clearTimeout(reconnect);
    };
  }, [url, refreshKey, watchMarket, refreshOnFocus]);

  return result.url === url && result.refreshKey === refreshKey ? result : { loading: true };
}
