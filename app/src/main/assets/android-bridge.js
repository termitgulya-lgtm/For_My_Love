(() => {
  'use strict';
  const native = window.ForMyLoveNative;
  if (!native) return;
  let seq = 0;
  let current = null;
  const listeners = new Set();
  window.__fmlUtterance = class {
    constructor(text) { this.text = String(text); this.lang = 'ru-RU'; this.rate = 1; this.pitch = 1; }
  };
  window.__fmlSpeech = {
    getVoices() {
      try { return JSON.parse(native.voices()); } catch (_) { return []; }
    },
    addEventListener(name, cb) { if (name === 'voiceschanged' && typeof cb === 'function') listeners.add(cb); },
    cancel() { current = null; native.cancel(); },
    speak(u) {
      const id = String(++seq);
      current = { id, u };
      native.speak(id, u.text, Number(u.rate) || 1, Number(u.pitch) || 1);
    }
  };
  window.__fmlSpeechEvent = (id, type, index) => {
    if (!current || id !== current.id) return;
    const u = current.u;
    if (type === 'end' || type === 'error') current = null;
    if (typeof u['on' + type] === 'function') {
      u['on' + type]({ charIndex: index || 0, type });
    }
  };
  window.__fmlSpeechRefresh = () => { for (const cb of listeners) cb(); };
})();
