import Foundation

/// The two scripts the app adds to YouTube Music's web player.
enum PlayerScripts {
    /// Reports once a second what the page is playing: the recording, its names and cover, the
    /// position, and whether an advert is on.
    static let reporter = """
    (function () {
      if (window.__sevenxReporter) { return; }
      window.__sevenxReporter = true;
      setInterval(function () {
        try {
          var v = document.querySelector('video, audio');
          var m = window.__song || (navigator.mediaSession && navigator.mediaSession.metadata) || null;
          var vid = null;
          try { var mp = document.getElementById('movie_player'); vid = mp && mp.getVideoData ? mp.getVideoData().video_id : null; } catch (e) {}
          if (!vid) { try { vid = new URLSearchParams(location.search).get('v'); } catch (e) {} }
          var box = document.getElementById('movie_player');
          var advert = !!window.__ad || !!(box && (box.classList.contains('ad-showing') || box.classList.contains('ad-interrupting')));
          window.webkit.messageHandlers.sevenx.postMessage({
            vid: vid, ad: advert,
            title: m ? m.title : null, artist: m ? m.artist : null, art: m ? (m.art || null) : null,
            time: v ? v.currentTime : null, duration: v ? v.duration : null,
            paused: v ? v.paused : null, hidden: document.hidden
          });
        } catch (e) {}
      }, 1000);
    })();
    """

    /// Keeps playback dependable when the app is not on screen:
    /// - undoes the pause the system applies at the moment the app is hidden, but never a pause the listener asked for;
    /// - mutes adverts and presses Skip when it is offered;
    /// - gives the system previous and next buttons, and makes a press act on what the song is really doing;
    /// - plays a silent track while the song is paused, so a later Play from the car still arrives and works;
    /// - lets the app replace what the system shows as "now playing" with a lyric line and a lyrics picture.
    static let keeper = """
    (function () {
      if (window.__keeper) { return; }
      window.__keeper = true;
      var state = { userPaused: false, hiddenAt: 0, resumes: 0, respected: 0 };
      window.__k = state;
      function video() { return document.querySelector('video'); }
      function mark(name) { try { var v = video(); window.webkit.messageHandlers.sevenx.postMessage({ event: name, at: v ? v.currentTime : -1, hidden: document.hidden }); } catch (e) {} }
      ['play', 'playing', 'pause', 'waiting', 'stalled'].forEach(function (n) {
        document.addEventListener(n, function (e) { if (e.target && e.target.tagName === 'VIDEO') { mark('player ' + n); } }, true);
      });
      // A silent, looping track. While the song is paused it keeps playing, so the system does not
      // freeze the page and a later Play from the car or the lock screen still arrives and works.
      // The quiet track is as long as the song and starts at the song's position, moving as slowly as
      // the system allows, so the car's progress bar keeps showing where the song stopped.
      var hush = null, hushLength = 0, hushUrl = null;
      function hushOn() {
        try {
          var v = video();
          var length = (v && isFinite(v.duration) && v.duration > 1) ? Math.ceil(v.duration) : 2;
          var at = (v && isFinite(v.currentTime)) ? Math.min(v.currentTime, length - 0.5) : 0;
          if (!hush) { hush = new Audio(); }
          if (length !== hushLength) {
            var rate = 8000, n = rate * length, buf = new ArrayBuffer(44 + n), d = new DataView(buf);
            var w = function (o, t) { for (var i = 0; i < t.length; i++) { d.setUint8(o + i, t.charCodeAt(i)); } };
            w(0, 'RIFF'); d.setUint32(4, 36 + n, true); w(8, 'WAVEfmt '); d.setUint32(16, 16, true); d.setUint16(20, 1, true); d.setUint16(22, 1, true);
            d.setUint32(24, rate, true); d.setUint32(28, rate, true); d.setUint16(32, 1, true); d.setUint16(34, 8, true); w(36, 'data'); d.setUint32(40, n, true);
            new Uint8Array(buf, 44).fill(128);
            if (hushUrl) { URL.revokeObjectURL(hushUrl); }
            hushUrl = URL.createObjectURL(new Blob([buf], { type: 'audio/wav' }));
            hushLength = length;
            hush.src = hushUrl;
            hush.loop = true;
          }
          var place = function () { try { hush.currentTime = at; hush.playbackRate = 0.0625; } catch (e) {} };
          if (hush.readyState >= 1) { place(); } else { hush.addEventListener('loadedmetadata', place, { once: true }); }
          if (hush.paused) {
            var p = hush.play();
            if (p && p.then) { p.then(function () { place(); mark('quiet track on'); }, function (e) { mark('quiet track refused: ' + e.name); }); }
          }
        } catch (e) { mark('quiet track error: ' + e); }
      }
      function hushOff() { if (hush && !hush.paused) { hush.pause(); mark('quiet track off'); } }
      function shown(stateName) { try { navigator.mediaSession.playbackState = stateName; } catch (e) {} }
      // While paused, tell the system the song's own position and length, standing still, so the
      // car's progress bar shows the song and not the quiet track.
      function freeze() {
        try { var v = video(); if (v && isFinite(v.duration) && v.duration > 0) { navigator.mediaSession.setPositionState({ duration: v.duration, position: Math.min(v.currentTime, v.duration), playbackRate: 0.0001 }); } } catch (e) { mark('position not accepted: ' + e.name); }
      }
      function thaw() {
        try { var v = video(); if (v && isFinite(v.duration) && v.duration > 0) { navigator.mediaSession.setPositionState({ duration: v.duration, position: Math.min(v.currentTime, v.duration), playbackRate: 1 }); } } catch (e) {}
      }
      var pauseTimer = 0;
      document.addEventListener('pause', function (e) {
        if (!e.target || e.target.tagName !== 'VIDEO') { return; }
        clearTimeout(pauseTimer);
        // A pause that lasts (not the split second between two songs) gets the quiet track.
        pauseTimer = setTimeout(function () { var v = video(); if (v && v.paused && !v.ended) { hushOn(); freeze(); } }, 600);
      }, true);
      document.addEventListener('playing', function (e) {
        if (!e.target || e.target.tagName !== 'VIDEO') { return; }
        clearTimeout(pauseTimer); hushOff(); thaw();
      }, true);
      document.addEventListener('visibilitychange', function () {
        if (!document.hidden) { return; }
        state.hiddenAt = Date.now();
        var v = video();
        if (v && v.paused && !state.userPaused && v.currentTime > 0) { state.resumes++; v.play().catch(function () {}); }
      }, true);
      document.addEventListener('pause', function (e) {
        if (!e.target || e.target.tagName !== 'VIDEO') { return; }
        if (document.hidden && !state.userPaused && Date.now() - state.hiddenAt < 3000) {
          state.resumes++; e.target.play().catch(function () {});
        } else if (document.hidden) { state.respected++; }
      }, true);
      // Adverts: mute them, press Skip as soon as it is offered, and tell the app so lyrics wait.
      setInterval(function () {
        var p = document.getElementById('movie_player');
        var v = video();
        var ad = !!(p && (p.classList.contains('ad-showing') || p.classList.contains('ad-interrupting')));
        window.__ad = ad;
        if (ad) {
          if (v && !v.muted) { v.muted = true; state.mutedForAd = true; }
          var offered = false;
          var skips = document.querySelectorAll('.ytp-ad-skip-button, .ytp-skip-ad-button, .ytp-ad-skip-button-modern, .ytp-ad-skip-button-container button');
          for (var i = 0; i < skips.length; i++) { if (skips[i].offsetParent !== null) { offered = true; skips[i].click(); } }
          // The page ignores a scripted press. Once Skip is on offer, moving the advert to its end does the same.
          if (offered && v && isFinite(v.duration) && v.duration > 0 && v.currentTime < v.duration - 0.5) {
            if (!state.adJumped) { state.adJumped = true; mark('advert skipped'); }
            v.currentTime = v.duration;
          }
        } else {
          state.adJumped = false;
          if (state.mutedForAd && v) { v.muted = false; state.mutedForAd = false; }
        }
      }, 500);
      var session = navigator.mediaSession;
      if (!session) { return; }
      // The page's own song details are kept in window.__song; the app can show a lyric line instead.
      try {
        var real = Object.getOwnPropertyDescriptor(MediaSession.prototype, 'metadata');
        var pageMeta = null, lineOn = false;
        Object.defineProperty(session, 'metadata', {
          configurable: true,
          get: function () { return pageMeta; },
          set: function (m) {
            pageMeta = m;
            var art = null; try { var list = (m && m.artwork) || []; art = list.length ? list[list.length - 1].src : null; } catch (e) {}
            window.__song = m ? { title: m.title, artist: m.artist, album: m.album, art: art } : null;
            if (!lineOn) { real.set.call(session, m); }
          }
        });
        window.__setLine = function (title, artist, album, picture) {
          lineOn = true;
          real.set.call(session, new MediaMetadata({
            title: title, artist: artist, album: album,
            artwork: picture ? [{ src: picture, sizes: '600x600', type: 'image/png' }] : (pageMeta ? pageMeta.artwork : [])
          }));
        };
        window.__clearLine = function () { lineOn = false; real.set.call(session, pageMeta); };
      } catch (e) { window.__keeperError = String(e); }
      var set = session.setActionHandler.bind(session);
      function press(selector) { var b = document.querySelector(selector); if (b) { b.click(); return true; } return false; }
      function install() {
        try { set('seekbackward', null); set('seekforward', null); } catch (e) {}
        // The system's idea of playing or paused can be one step behind (see the quiet track), so a
        // press of either kind acts on what the song is really doing.
        var lastPress = 0;
        function pressed(kind) {
          var nowMs = Date.now(); if (nowMs - lastPress < 350) { return; } lastPress = nowMs;
          var v = video(); if (!v) { return; }
          if (v.paused) {
            mark('command ' + kind + ' -> resume'); state.userPaused = false;
            var p = v.play(); if (p && p.catch) { p.catch(function (e) { mark('play refused: ' + e.name); }); }
          } else {
            mark('command ' + kind + ' -> pause'); state.userPaused = true; hushOn(); v.pause(); freeze();
          }
        }
        try { set('pause', function () { pressed('pause'); }); } catch (e) {}
        try { set('play', function () { pressed('play'); }); } catch (e) {}
        try { set('nexttrack', function () { press('.next-button') || press('[aria-label="Next"]'); }); } catch (e) {}
        try { set('previoustrack', function () { press('.previous-button') || press('[aria-label="Previous"]'); }); } catch (e) {}
      }
      // The page registers its own handlers now and then; keep ours in place.
      session.setActionHandler = function (type, handler) {
        if (type === 'seekbackward' || type === 'seekforward' || type === 'play' || type === 'pause' || type === 'nexttrack' || type === 'previoustrack') { return; }
        return set(type, handler);
      };
      install();
      document.addEventListener('play', function () { state.userPaused = false; }, true);
    })();
    """
}
