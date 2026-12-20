import { useEffect, useRef, useState } from 'react';
import { ArrowUp, ArrowUpRight, History, Mic, Plus, Square, Sparkles } from 'lucide-react';
import { privateRequest, errorMessage } from '../services/api';
import { useAuth } from '../hooks/useAuth';
import { useSpeechInput } from '../hooks/useSpeechInput';
import './assistant.css';

const prompts = [
  'Where did I spend the most last month?',
  'How much cash is available today?',
  'Review my budgets',
  'How can I save Rs. 5,000 this month?',
  'Show my goal progress',
  'What is a hedge fund?',
  'Should I prefer a SIP or buying gold?',
  'Show my investment portfolio',
];

function currentSession(accountId) {
  const key = 'finflow.chat.' + accountId;
  try {
    const saved = sessionStorage.getItem(key);
    if (saved && /^[0-9a-f-]{36}$/i.test(saved)) return saved;
    const id = crypto.randomUUID();
    sessionStorage.setItem(key, id);
    return id;
  } catch {
    return crypto.randomUUID();
  }
}

export function Assistant() {
  const { account } = useAuth();
  return <AccountAssistant key={account.id} accountId={account.id} />;
}

function AnswerText({ text }) {
  return <p>{text.split('\n').map((line, index) => {
    const match = /^https?:\/\/[^\s]+$/.test(line);
    return <span key={index}>{index > 0 && '\n'}{match
      ? <a className="assistant-source-link" href={line} target="_blank" rel="noopener noreferrer">Open source</a>
      : line}</span>;
  })}</p>;
}

function ReplyList({ messages }) {
  return messages.map((row, index) => <article key={index}>
    <p className="question-bubble">{row.question}</p>
    <h3><Sparkles size={16} /> FINFLOW AI</h3>
    <AnswerText text={row.answer} /><small>{row.source}</small>
  </article>);
}

function AccountAssistant({ accountId }) {
  const preference = 'finflow.gemini.' + accountId;
  const [sessionId, setSessionId] = useState(() => currentSession(accountId));
  const [messages, setMessages] = useState([]);
  const [previous, setPrevious] = useState([]);
  const [showHistory, setShowHistory] = useState(false);
  const [historyLoading, setHistoryLoading] = useState(false);
  const [historyError, setHistoryError] = useState('');
  const [draft, setDraft] = useState('');
  const [voiceLanguage, setVoiceLanguage] = useState('en-IN');
  const composer = useRef(null);
  const log = useRef(null);
  const historyRequest = useRef(null);
  const [pending, setPending] = useState('');
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState('');
  const [attempt, setAttempt] = useState(0);
  const [configured, setConfigured] = useState(false);
  const speech = useSpeechInput({ onText: setDraft, configured });
  const voiceBusy = speech.listening || speech.processing;
  const busy = loading || !!pending || voiceBusy;
  const [useGemini, setUseGemini] = useState(() => {
    try { return localStorage.getItem(preference) !== 'false'; }
    catch { return true; }
  });

  function changeGemini(enabled) {
    setUseGemini(enabled);
    try { localStorage.setItem(preference, String(enabled)); } catch { /* Browser storage unavailable. */ }
  }

  useEffect(() => {
    const controller = new AbortController();
    const checkGemini = () => privateRequest({ url: '/assistant/gemini', signal: controller.signal })
      .then(ready => { if (!controller.signal.aborted) setConfigured(ready === true); })
      .catch(() => { if (!controller.signal.aborted) setConfigured(false); });
    checkGemini();
    window.addEventListener('focus', checkGemini);
    return () => {
      window.removeEventListener('focus', checkGemini);
      controller.abort();
    };
  }, []);

  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setError('');
    privateRequest({ url: '/assistant', params: { sessionId }, signal: controller.signal })
      .then(rows => { if (!controller.signal.aborted) setMessages(rows); })
      .catch(failure => { if (!controller.signal.aborted) setError(errorMessage(failure)); })
      .finally(() => { if (!controller.signal.aborted) setLoading(false); });
    return () => controller.abort();
  }, [sessionId, attempt]);

  useEffect(() => () => historyRequest.current?.abort(), []);

  useEffect(() => {
    if (log.current) log.current.scrollTop = log.current.scrollHeight;
  }, [messages, pending]);

  useEffect(() => {
    const field = composer.current;
    if (!field) return;
    field.style.height = 'auto';
    field.style.height = Math.min(field.scrollHeight, 168) + 'px';
  }, [draft, voiceBusy]);

  async function loadHistory() {
    if (showHistory) { setShowHistory(false); return; }
    setHistoryLoading(true);
    setHistoryError('');
    const controller = new AbortController();
    historyRequest.current = controller;
    try {
      const rows = await privateRequest({ url: '/assistant/history', params: { sessionId }, signal: controller.signal });
      if (controller.signal.aborted) return;
      setPrevious(rows);
      setShowHistory(true);
      requestAnimationFrame(() => { if (log.current) log.current.scrollTop = 0; });
    } catch (failure) {
      if (!controller.signal.aborted) setHistoryError(errorMessage(failure));
    } finally {
      if (!controller.signal.aborted) setHistoryLoading(false);
    }
  }

  function newChat() {
    historyRequest.current?.abort();
    const id = crypto.randomUUID();
    try { sessionStorage.setItem('finflow.chat.' + accountId, id); } catch { /* Browser storage unavailable. */ }
    setSessionId(id);
    setMessages([]);
    setPrevious([]);
    setShowHistory(false);
    setHistoryLoading(false);
    setHistoryError('');
    setDraft('');
    setError('');
  }

  async function ask(question) {
    if (!question.trim() || busy) return;
    setPending(question);
    setDraft('');
    setError('');
    try {
      const reply = await privateRequest({ url: '/assistant', method: 'POST', data: {
        question, useGemini: configured && useGemini, sessionId,
      }, timeout: 120000 });
      setMessages(rows => [...rows, reply]);
    } catch (failure) {
      setError(errorMessage(failure));
      setDraft(question);
    } finally {
      setPending('');
    }
  }

  return <main className="workspace assistant-page">
    <div className="page-heading"><h1>FINFLOW AI</h1><span>{configured && useGemini ? 'Gemini enabled' : 'Local mode'}</span></div>
    <section className="assistant-window">
      <div className="chat-toolbar">
        <span>Current chat</span>
        <div>
          <button type="button" className="secondary-button" disabled={busy || historyLoading} onClick={loadHistory}>
            <History size={16} /> {historyLoading ? 'Loading...' : showHistory ? 'Hide previous history' : 'Load previous history'}
          </button>
          <button type="button" className="secondary-button" disabled={busy} onClick={newChat}><Plus size={16} /> New chat</button>
        </div>
      </div>
      {historyError && <p className="voice-status" role="alert">{historyError}</p>}
      <div ref={log} role="log" aria-label="Finance conversation" className="assistant-log">
        {showHistory && <section className="previous-chat">
          <h2>Previous chats</h2>
          {previous.length ? <ReplyList messages={previous} /> : <p>No previous chats yet.</p>}
          <h2>Current chat</h2>
        </section>}
        {loading ? <p role="status">Loading conversation...</p> : !messages.length && !pending && !error &&
          <div className="assistant-intro">
            <span className="overview-icon"><Sparkles /></span>
            <h2>What would you like to understand?</h2>
            <p>Explore your spending, plan a goal or learn a financial concept.</p>
            <div>{prompts.map(prompt => <button key={prompt} disabled={voiceBusy} onClick={() => ask(prompt)}>
              {prompt}<ArrowUpRight size={16} /></button>)}</div>
          </div>}
        <ReplyList messages={messages} />
        {pending && <><p className="question-bubble">{pending}</p><p role="status">Preparing your answer...</p></>}
      </div>
      {error && <div role="alert" className="error-banner">{error} <button onClick={() => setAttempt(attempt + 1)}>Retry</button></div>}
      {configured ? <label className="gemini-choice">
        <input type="checkbox" checked={useGemini} disabled={busy}
          onChange={event => changeGemini(event.target.checked)} />
        <span>Use Gemini for general finance questions<br />
          <small>Saved on this browser until switched off. Google may review questions. Leave out private details.</small></span>
      </label> : !loading && <div className="gemini-choice">
        <small>Gemini unavailable. Save GEMINI_API_KEY in the project's .env file and refresh.</small>
      </div>}
      {speech.error && <p className="voice-status" role="alert">{speech.error}</p>}
      <form className="assistant-composer" onSubmit={event => { event.preventDefault(); ask(draft.trim()); }}>
        <div className="composer-field">
          {voiceBusy ? <div className="voice-indicator" role="status">
            <span className="voice-dots" aria-hidden="true"><i /><i /><i /></span>
            {speech.listening ? 'Listening...' : 'Transcribing...'}
          </div> : <textarea ref={composer} rows={1} aria-label="Finance question" placeholder="Ask about your finances..." maxLength={600}
            disabled={loading || !!pending} value={draft} onChange={event => setDraft(event.target.value)}
            onKeyDown={event => {
              if (event.key === 'Enter' && !event.shiftKey && !event.nativeEvent.isComposing) {
                event.preventDefault();
                ask(draft.trim());
              }
            }} />}
        </div>
        <button type="button" className={`voice-button ${speech.listening ? 'recording' : ''}`}
          title={speech.supported ? (speech.listening ? 'Stop voice input' : 'Speak your question') : 'Voice input is unavailable in this browser'}
          aria-label={speech.listening ? 'Stop voice input' : 'Speak your question'} aria-pressed={speech.listening}
          disabled={!speech.supported || !configured || speech.processing || loading || !!pending || (!speech.listening && draft.length >= 600)}
          onClick={() => speech.listening ? speech.stop() : speech.start(draft, voiceLanguage)}>
          {speech.listening ? <Square size={18} /> : <Mic size={21} />}
        </button>
        <button className="primary-button" aria-label="Send question" disabled={!draft.trim() || busy}><ArrowUp /></button>
      </form>
      <div className="composer-options">
        {speech.supported ? <label>Voice language <select value={voiceLanguage} disabled={voiceBusy}
          onChange={event => setVoiceLanguage(event.target.value)}><option value="en-IN">English</option><option value="hi-IN">Hindi</option></select></label>
          : <small>Voice input requires a supported browser.</small>}
        <small>Shift + Enter for a new line | {draft.length}/600</small>
      </div>
      {speech.supported && <small>Voice recordings are sent to Google Gemini for transcription. Avoid speaking sensitive information.</small>}
      <small>Check AI guidance before acting.</small>
    </section>
  </main>;
}
