// Ayudante: que el video siga sonando con la pantalla bloqueada o la app en segundo plano.
(function () {
  // Miniatura de la galería: la página de YouTube pausa el video sola cuando la ventana es chiquita.
  // Mientras está en miniatura, solo se pausa cuando lo pide la app (botón de pausa o detener).
  let allowPause = false;
  const pauseLog = [];
  try {
    const w0 = window.wrappedJSObject;
    const proto = w0.HTMLMediaElement.prototype;
    const origPause = proto.pause;
    exportFunction(function () {
      if (document.documentElement.classList.contains("jsp-mini") && !allowPause) {
        try { pauseLog.push((new Error().stack || "").split("\n").slice(1, 4).join(" | ")); } catch (e) {}
        return;
      }
      return origPause.call(this);
    }, proto, { defineAs: "pause" });
    window.__jspPause = (v) => { allowPause = true; try { origPause.call(v.wrappedJSObject || v); } finally { allowPause = false; } };
  } catch (e) { console.log("[Ayudante] no se pudo proteger la pausa: " + e); }

  // Tele: el video ocupa toda la pantalla, sin el resto de la página.
  try {
    if (location.search.indexOf("tvfull=1") >= 0) sessionStorage.setItem("tvfull", "1");
    if (sessionStorage.getItem("tvfull") === "1" && location.hostname === "m.youtube.com") {
      const st = document.createElement("style");
      st.textContent =
        "html,body{overflow:hidden!important;background:#000!important}" +
        "ytm-mobile-topbar-renderer,header,ytm-pivot-bar-renderer{display:none!important}" +
        "#player-container-id,#player-control-container,.player-container,#player,#movie_player{position:fixed!important;top:0!important;left:0!important;" +
        "width:100vw!important;height:100vh!important;max-height:none!important;padding:0!important;margin:0!important;z-index:2147483646!important}" +
        ".html5-video-container,video{width:100vw!important;height:100vh!important;left:0!important;top:0!important}" +
        "video{object-fit:contain!important;background:#000!important}";
      (document.head || document.documentElement).appendChild(st);
    }
  } catch (e) {}
  try {
    const w = window.wrappedJSObject;
    const t = exportFunction(function () { return false; }, window);
    const v = exportFunction(function () { return "visible"; }, window);
    Object.defineProperty(w.Document.prototype, "hidden", { get: t, configurable: true });
    Object.defineProperty(w.Document.prototype, "visibilityState", { get: v, configurable: true });
  } catch (e) { console.log("[Ayudante] no se pudo fijar visibilidad: " + e); }
  const stop = (e) => e.stopImmediatePropagation();
  window.addEventListener("visibilitychange", stop, true);
  document.addEventListener("visibilitychange", stop, true);
  window.addEventListener("webkitvisibilitychange", stop, true);
  // Avisa a la app qué tema/video está sonando (aunque la dirección de la página no cambie).
  try {
    const port = browser.runtime.connectNative("app");
    // Modo miniatura (el video chiquito en la galería): solo el reproductor, ocupando todo.
    try {
      const st = document.createElement("style");
      st.textContent =
        "html.jsp-mini,html.jsp-mini body{overflow:hidden!important;background:#000!important}" +
        "html.jsp-mini ytm-mobile-topbar-renderer,html.jsp-mini header,html.jsp-mini ytm-pivot-bar-renderer{display:none!important}" +
        // sin botones ni subtítulos de YouTube encima: solo la imagen
        "html.jsp-mini #player-control-container,html.jsp-mini #player-control-overlay,html.jsp-mini .player-controls-background," +
        "html.jsp-mini .ytp-chrome-bottom,html.jsp-mini .ytp-chrome-top,html.jsp-mini .ytp-gradient-top,html.jsp-mini .ytp-gradient-bottom," +
        "html.jsp-mini .ytp-caption-window-container,html.jsp-mini .caption-window,html.jsp-mini .ytp-paid-content-overlay," +
        "html.jsp-mini .ytp-ce-element,html.jsp-mini .ytp-cards-teaser,html.jsp-mini .ytp-spinner,html.jsp-mini .ytm-autonav-bar{display:none!important}" +
        "html.jsp-mini #player-container-id,html.jsp-mini .player-container,html.jsp-mini #player,html.jsp-mini #movie_player{" +
        "position:fixed!important;top:0!important;left:0!important;width:100vw!important;height:100vh!important;max-height:none!important;" +
        "padding:0!important;margin:0!important;z-index:2147483646!important}" +
        "html.jsp-mini .html5-video-container,html.jsp-mini video{width:100vw!important;height:100vh!important;left:0!important;top:0!important}" +
        "html.jsp-mini video{object-fit:contain!important;background:#000!important}";
      (document.head || document.documentElement).appendChild(st);
    } catch (e) {}
    port.onMessage.addListener((m) => {
      try { if (m && typeof m.mini === "boolean") document.documentElement.classList.toggle("jsp-mini", m.mini); } catch (e) {}
      // Play / pausa pedidos por la app (sirven también en miniatura).
      try {
        if (m && (m.cmd === "play" || m.cmd === "pause")) {
          const v = document.querySelector("#movie_player video, video");
          if (v) {
            if (m.cmd === "play") v.play().catch(() => {});
            else if (window.__jspPause) window.__jspPause(v); else v.pause();
          }
          if (pauseLog.length) { port.postMessage({ log: "Página quiso pausar en miniatura (bloqueado): " + pauseLog.slice(-2).join(" || ") }); pauseLog.length = 0; }
        }
      } catch (e) {}
      // Video siguiente: el primer video sugerido distinto del actual.
      try {
        if (m && m.cmd === "next") {
          const cur = new URL(location.href).searchParams.get("v");
          const links = document.querySelectorAll("a[href*='/watch?v=']");
          for (const l of links) {
            let id = null;
            try { id = new URL(l.href, location.href).searchParams.get("v"); } catch (e) {}
            if (id && id !== cur) {
              // como si se tocara el video: YouTube cambia sin recargar y sigue reproduciendo
              l.click();
              setTimeout(() => {
                try { if (new URL(location.href).searchParams.get("v") === cur) location.href = "/watch?v=" + id; } catch (e) {}
              }, 2500);
              return;
            }
          }
        }
      } catch (e) {}
    });
    let last = "";
    const report = () => {
      try {
        let id = null;
        // 1) el reproductor de la página (sirve en YouTube y en YouTube Music)
        try {
          const p = document.getElementById("movie_player");
          const w = p && p.wrappedJSObject;
          const d = w && w.getVideoData && w.getVideoData();
          if (d && d.video_id) id = String(d.video_id);
        } catch (e) {}
        // 2) respaldo: la dirección de la página o el título del reproductor
        if (!id) id = new URL(location.href).searchParams.get("v");
        if (!id) {
          const a = document.querySelector("a.ytp-title-link[href*='v=']");
          if (a) id = new URL(a.href, location.href).searchParams.get("v");
        }
        if (isAd()) return;
        if (id && id !== last) { last = id; console.log("[Ayudante] sonando " + id); port.postMessage({ id: id }); }
      } catch (e) {}
    };
    setInterval(report, 1500);

    // Respaldo del bloqueador: si igual se cuela un anuncio en el video, se saltea al instante y sin sonido.
    let mutedByUs = false;
    // Solo cuenta como anuncio si el reproductor lo marca Y se ven los carteles del anuncio (así nunca toca un video normal).
    const isAd = () => {
      const p = document.getElementById("movie_player");
      if (!p || !p.classList.contains("ad-showing")) return false;
      return !!p.querySelector(".ytp-ad-player-overlay, .ytp-ad-player-overlay-layout, .ytp-ad-text, .ytp-ad-preview-container, .ytp-ad-duration-remaining, .ytp-ad-badge, .ytp-ad-simple-ad-badge");
    };
    const skipAds = () => {
      try {
        const p = document.getElementById("movie_player");
        const v = p && p.querySelector("video");
        if (isAd()) {
          if (v) {
            if (!v.muted) { v.muted = true; mutedByUs = true; }
            // los anuncios duran poco: nunca adelanta algo largo
            if (isFinite(v.duration) && v.duration > 0 && v.duration <= 120 && v.currentTime < v.duration - 0.2) v.currentTime = v.duration - 0.1;
            if (v.paused) v.play().catch(() => {});
          }
          document.querySelectorAll(".ytp-ad-skip-button, .ytp-ad-skip-button-modern, .ytp-skip-ad-button, .ytp-ad-skip-button-container button, button.ytp-ad-skip-button-slot")
            .forEach((b) => { try { b.click(); } catch (e) {} });
        } else if (mutedByUs && v) { v.muted = false; mutedByUs = false; }
        // carteles de anuncio encima del video
        document.querySelectorAll(".ytp-ad-overlay-close-button").forEach((b) => { try { b.click(); } catch (e) {} });
      } catch (e) {}
    };
    setInterval(skipAds, 250);
    setInterval(() => {
      if (pauseLog.length) { try { port.postMessage({ log: "Página quiso pausar en miniatura (bloqueado): " + pauseLog.slice(-2).join(" || ") }); } catch (e) {} pauseLog.length = 0; }
    }, 3000);

    // Página de búsqueda (la usa el auto): junta los resultados y se los manda a la app una sola vez.
    // búsqueda, o portada de YouTube Music pedida por la app para el auto (?jsphome=1)
    if (/^\/(search|results)/.test(location.pathname) || location.search.indexOf("jsphome=1") >= 0) {
      let tries = 0;
      const grab = () => {
        const out = [], seen = new Set();
        document.querySelectorAll("ytmusic-responsive-list-item-renderer, ytmusic-card-shelf-renderer, ytm-video-with-context-renderer, ytm-compact-video-renderer").forEach((el) => {
          const a = el.querySelector("a[href*='watch?v=']");
          if (!a) return;
          let id = null;
          try { id = new URL(a.href, location.href).searchParams.get("v"); } catch (e) {}
          if (!id || seen.has(id)) return;
          seen.add(id);
          const t = ((el.querySelector(".title, h3, .media-item-headline") || a).textContent || "").trim();
          const sub = ((el.querySelector(".secondary-flex-columns, .subtitle, .media-item-byline, ytm-badge-and-byline-renderer") || {}).textContent || "");
          const parts = sub.split(/[•·]/).map((x) => x.trim()).filter(Boolean);
          out.push({ id: id, t: t, a: parts.length > 1 ? parts[1] : (parts[0] || "") });
        });
        return out.slice(0, 25);
      };
      const tick = () => {
        const r = grab();
        if (r.length > 0 || ++tries > 100) { port.postMessage({ search: r }); return; }
        setTimeout(tick, 400);
      };
      setTimeout(tick, 800);
    }
    document.addEventListener("play", report, true);
    // Diagnóstico: cuándo y en qué estado se pausa el video (va al reporte de errores).
    document.addEventListener("pause", (e) => {
      try {
        const v = e.target;
        port.postMessage({ log: "Página: pausa en " + Math.round(v.currentTime || 0) + "s de " + Math.round(v.duration || 0) +
          "s · ventana " + innerWidth + "x" + innerHeight + " · mini=" + document.documentElement.classList.contains("jsp-mini") +
          " · anuncio=" + isAd() + " · oculto=" + document.hidden });
      } catch (x) {}
    }, true);
  } catch (e) {}
})();
