// Ayudante: el video sigue sonando con la pantalla bloqueada y se ve completo en la ventanita flotante.
(function () {
  // 1) La página siempre cree que está visible (si no, YouTube pausa al bloquear la pantalla).
  try {
    const w = window.wrappedJSObject;
    const t = exportFunction(function () { return false; }, window);
    const v = exportFunction(function () { return "visible"; }, window);
    Object.defineProperty(w.Document.prototype, "hidden", { get: t, configurable: true });
    Object.defineProperty(w.Document.prototype, "visibilityState", { get: v, configurable: true });
  } catch (e) {}
  const stop = (e) => e.stopImmediatePropagation();
  window.addEventListener("visibilitychange", stop, true);
  document.addEventListener("visibilitychange", stop, true);
  window.addEventListener("webkitvisibilitychange", stop, true);

  // 2) Modo ventanita: solo el video, ocupando todo.
  let style = null;
  function keepPlaying() {
    let n = 0;
    const t = setInterval(() => {
      const v = document.querySelector("video");
      if (v && v.paused) v.play().catch(() => {});
      if (++n >= 8) clearInterval(t);
    }, 300);
  }
  function pip(on) {
    if (on) {
      keepPlaying();
      if (!style) {
        style = document.createElement("style");
        style.textContent =
          "video{position:fixed!important;inset:0!important;width:100vw!important;height:100vh!important;" +
          "z-index:2147483647!important;background:#000!important;object-fit:contain!important}" +
          "html,body{overflow:hidden!important}";
      }
      (document.head || document.documentElement).appendChild(style);
    } else if (style) {
      style.remove();
    }
  }
  let pipOn = false;
  function checkSize() {
    const small = window.innerHeight > 0 && window.innerHeight < 300 && window.innerWidth < 700;
    if (small !== pipOn) {
      pipOn = small;
      console.log("[Ayudante] ventanita por tamaño: " + small + " (" + window.innerWidth + "x" + window.innerHeight + ")");
      pip(small);
    }
  }
  window.addEventListener("resize", checkSize);
  try {
    const port = browser.runtime.connectNative("app");
    console.log("[Ayudante] conectado a la app");
    port.onMessage.addListener((m) => { console.log("[Ayudante] mensaje " + JSON.stringify(m)); if (m && m.pip !== undefined) { pipOn = m.pip; pip(m.pip); } });
  } catch (e) { console.log("[Ayudante] sin conexión a la app: " + e); }
})();
