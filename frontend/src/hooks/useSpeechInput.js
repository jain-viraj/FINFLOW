import { useEffect, useRef, useState } from 'react';
import { privateRequest, errorMessage } from '../services/api';

export function useSpeechInput({ onText, maxLength = 600, configured }) {
  const active = useRef(null);
  const [listening, setListening] = useState(false);
  const [processing, setProcessing] = useState(false);
  const [error, setError] = useState('');
  const supported = Boolean(navigator.mediaDevices?.getUserMedia && window.MediaRecorder);

  function stop() {
    const session = active.current;
    if (session?.recorder?.state === 'recording') session.recorder.stop();
    else if (session && !session.recorder) {
      active.current = null;
      session.controller.abort();
      setListening(false);
    }
  }

  async function start(existing, language = 'en-IN') {
    if (!supported || active.current || existing.length >= maxLength) return;
    if (!configured) { setError('Set up Gemini to enable voice input.'); return; }
    setError('');
    const session = { controller: new AbortController(), stream: null, recorder: null, timer: null };
    active.current = session;
    setListening(true);

    function release() {
      clearTimeout(session.timer);
      session.stream?.getTracks().forEach(track => track.stop());
    }

    try {
      session.stream = await navigator.mediaDevices.getUserMedia({ audio: true });
      if (active.current !== session) { release(); return; }
      const mime = ['audio/webm;codecs=opus', 'audio/ogg;codecs=opus', 'audio/mp4']
        .find(type => MediaRecorder.isTypeSupported(type));
      session.recorder = mime ? new MediaRecorder(session.stream, { mimeType: mime }) : new MediaRecorder(session.stream);
      const chunks = [];
      session.recorder.ondataavailable = event => { if (event.data.size) chunks.push(event.data); };
      session.recorder.onerror = () => {
        release();
        if (active.current !== session) return;
        active.current = null;
        setListening(false);
        setError('Recording failed. Check your microphone and try again.');
      };
      session.recorder.onstop = async () => {
        release();
        if (active.current !== session) return;
        setListening(false);
        setProcessing(true);
        try {
          const type = session.recorder.mimeType || chunks[0]?.type || 'audio/webm';
          const blob = new Blob(chunks, { type });
          if (!blob.size) throw new Error('No audio captured. Try speaking again.');
          const form = new FormData();
          form.append('audio', blob, 'question');
          form.append('language', language);
          const reply = await privateRequest({ url: '/assistant/transcribe', method: 'POST', data: form,
            signal: session.controller.signal, timeout: 60000 });
          if (active.current === session) {
            const text = [existing.trim(), reply.text].filter(Boolean).join(' ');
            onText(text.slice(0, maxLength));
          }
        } catch (failure) {
          if (active.current === session) setError(failure.response ? errorMessage(failure) : failure.message || 'Voice transcription failed.');
        } finally {
          if (active.current === session) { active.current = null; setProcessing(false); }
        }
      };
      session.recorder.start();
      session.timer = setTimeout(stop, 45000);
    } catch (failure) {
      release();
      if (active.current !== session) return;
      active.current = null;
      setListening(false);
      setError(failure.name === 'NotAllowedError' ? 'Allow microphone access in your browser to use voice input.'
        : failure.name === 'NotFoundError' ? 'No microphone was found.' : 'Could not start recording. Check your microphone.');
    }
  }

  useEffect(() => () => {
    const session = active.current;
    active.current = null;
    if (session) {
      session.controller.abort();
      clearTimeout(session.timer);
      if (session.recorder?.state === 'recording') session.recorder.stop();
      session.stream?.getTracks().forEach(track => track.stop());
    }
  }, []);

  return { supported, listening, processing, error, start, stop };
}
