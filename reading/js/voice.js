// Voice capture. Three strategies, picked at runtime:
//  1. Web Speech API (SpeechRecognition), when the WebView provides it.
//  2. Record with MediaRecorder and send to a Whisper-compatible speech-to-text endpoint
//     configured in Settings (e.g. OpenAI or Groq /v1/audio/transcriptions).
//  3. Typed input (always available on screen).

export class Voice {
  constructor(getConfig) {
    this.getConfig = getConfig;
    this.SR = window.SpeechRecognition || window.webkitSpeechRecognition || null;
    this.rec = null; this.media = null; this.chunks = []; this.stream = null;
  }

  mode() {
    const c = this.getConfig();
    if (c.sttEndpoint && c.sttKey && window.MediaRecorder) return 'whisper';
    if (this.SR) return 'webspeech';
    return 'typed';
  }

  // Resolves with the transcript when stop() is called (or recognition ends on its own).
  async start() {
    const mode = this.mode();
    if (mode === 'webspeech') return this.#startWebSpeech();
    if (mode === 'whisper') return this.#startRecording();
    throw new Error('No speech input available. Type instead, or add a speech-to-text key in Settings.');
  }

  stop() {
    if (this.rec) try { this.rec.stop(); } catch { /* already stopped */ }
    if (this.media && this.media.state !== 'inactive') this.media.stop();
  }

  #startWebSpeech() {
    return new Promise((resolve, reject) => {
      const rec = new this.SR();
      rec.lang = this.getConfig().lang || 'en-US';
      rec.interimResults = false; rec.continuous = true; rec.maxAlternatives = 1;
      let text = '';
      rec.onresult = (e) => { for (let i = e.resultIndex; i < e.results.length; i++) if (e.results[i].isFinal) text += e.results[i][0].transcript + ' '; };
      rec.onerror = (e) => {
        this.rec = null;
        if (e.error === 'no-speech') return resolve('');
        // Remember that built-in recognition doesn't work here, so the next press uses the fallback.
        if (['not-allowed', 'service-not-allowed', 'network', 'audio-capture'].includes(e.error)) this.SR = null;
        reject(new Error(`Built-in speech isn't available (${e.error}). Type below, or add a speech key in Settings.`));
      };
      rec.onend = () => { this.rec = null; resolve(text.trim()); };
      this.rec = rec;
      rec.start();
    });
  }

  async #startRecording() {
    this.stream = await navigator.mediaDevices.getUserMedia({ audio: true });
    const type = ['audio/webm', 'audio/ogg', 'audio/mp4'].find((t) => MediaRecorder.isTypeSupported?.(t)) || '';
    this.media = new MediaRecorder(this.stream, type ? { mimeType: type } : undefined);
    this.chunks = [];
    this.media.ondataavailable = (e) => e.data.size && this.chunks.push(e.data);
    return new Promise((resolve, reject) => {
      this.media.onstop = async () => {
        this.stream.getTracks().forEach((t) => t.stop());
        const blob = new Blob(this.chunks, { type: this.media.mimeType || 'audio/webm' });
        this.media = null;
        try { resolve(await this.#transcribe(blob)); } catch (e) { reject(e); }
      };
      this.media.start();
    });
  }

  async #transcribe(blob) {
    const c = this.getConfig();
    const ext = blob.type.includes('ogg') ? 'ogg' : blob.type.includes('mp4') ? 'm4a' : 'webm';
    const fd = new FormData();
    fd.append('file', blob, 'speech.' + ext);
    fd.append('model', c.sttModel || 'whisper-1');
    fd.append('language', (c.lang || 'en-US').slice(0, 2));
    // Bias recognition towards the user's titles.
    if (c.prompt) fd.append('prompt', c.prompt);
    const r = await fetch(c.sttEndpoint, { method: 'POST', headers: { Authorization: 'Bearer ' + c.sttKey }, body: fd });
    if (!r.ok) throw new Error('Transcription failed: HTTP ' + r.status);
    const j = await r.json();
    return (j.text || '').trim();
  }
}
