import axios from 'axios';

const api = axios.create({ baseURL: '/api', timeout: 12000, withXSRFToken: false });
let csrfRequest;
let refreshRequest;
let accessToken;
let accountId;
let sessionListener = () => {};

export function onSessionChange(listener) {
  sessionListener = listener;
}

export function applySession(session) {
  accessToken = session?.accessToken;
  accountId = session?.account?.id;
  sessionListener(session?.account ?? null);
}

async function csrfHeaders() {
  csrfRequest ??= api.get('/auth/csrf').then(({ data }) => ({ [data.headerName]: data.token }))
    .catch((error) => {
      csrfRequest = undefined;
      throw error;
    });
  return csrfRequest;
}

function withCookieLock(action) {
  return navigator.locks ? navigator.locks.request('finflow-refresh-cookie', action) : action();
}

export async function authPost(path, body) {
  return withCookieLock(async () => {
    let headers = await csrfHeaders();
    try {
      return (await api.post('/auth/' + path, body, { headers })).data;
    } catch (error) {
      if (error.response?.status !== 403) throw error;
      csrfRequest = undefined;
      headers = await csrfHeaders();
      return (await api.post('/auth/' + path, body, { headers })).data;
    }
  });
}

export function restoreSession() {
  refreshRequest ??= authPost('refresh')
    .then(applySession)
    .catch((error) => {
      if (error.response?.status !== 401) throw error;
      applySession(null);
    })
    .finally(() => { refreshRequest = undefined; });
  return refreshRequest;
}

export async function privateRequest(config) {
  const send = () => api.request({
    ...config,
    headers: { ...config.headers, ...(accessToken && { Authorization: 'Bearer ' + accessToken }) },
  }).then(({ data }) => data);

  const original = accessToken;
  const originalAccount = accountId;
  try {
    return await send();
  } catch (error) {
    if (error.response?.status !== 401) throw error;
    if (accessToken === original) await restoreSession();
    if (!accessToken || accountId !== originalAccount) throw error;
    return send();
  }
}

export async function readQuoteEvents(signal, onQuote) {
  const original = accountId;
  const token = accessToken;
  const send = () => fetch('/api/investments/quotes/events', {
    signal, headers: { Accept: 'text/event-stream', Authorization: 'Bearer ' + accessToken },
  });
  if (!token) return;
  let response = await send();
  if (response.status === 401) {
    if (accessToken === token) await restoreSession();
    if (!accessToken || accountId !== original || signal.aborted) return;
    response = await send();
  }
  if (!response.ok || !response.body) throw new Error('Quote stream unavailable');
  const reader = response.body.pipeThrough(new TextDecoderStream()).getReader();
  let pending = '';
  try {
    while (!signal.aborted) {
      const { done, value } = await reader.read();
      if (done) break;
      pending += value;
      const events = pending.split(/\r?\n\r?\n/);
      pending = events.pop();
      if (events.some((event) => /^event:quotes\r?$/m.test(event))) onQuote();
    }
  } finally {
    reader.releaseLock();
  }
}

export function errorMessage(error) {
  const problem = error?.response?.data;
  const fields = problem?.fields;
  if (fields && typeof fields === 'object') {
    const [field, message] = Object.entries(fields)[0] ?? [];
    if (field) {
      const label = field.replace(/([A-Z])/g, ' $1').toLowerCase();
      return label[0].toUpperCase() + label.slice(1) + ' ' + message;
    }
  }
  if (error?.response?.status === 429) return 'Too many requests. Try again in a minute.';
  if (error?.code === 'ECONNABORTED' && ['post', 'put', 'patch', 'delete'].includes(error.config?.method)) {
    return 'FINFLOW took too long to respond. Check for the change before submitting again.';
  }
  if ([502, 503, 504].includes(error?.response?.status)) return problem?.detail || 'FINFLOW is temporarily unavailable. Try again shortly.';
  return problem?.detail || (error?.response ? 'Something went wrong. Try again.' : 'Could not reach FINFLOW. Try again.');
}
