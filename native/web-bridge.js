/*
 * web-bridge.js  —  VoiceLoopNative
 * =================================
 * A tiny, self-contained shim that the VoiceLoop web app (index.html) can
 * optionally include with:
 *
 *     <script src="web-bridge.js"></script>
 *
 * It detects whether the page is running inside the Capacitor native Android
 * wrapper. If so, it exposes real SMS capabilities backed by the custom "Sms"
 * Capacitor plugin (see native/android-plugin/SmsPlugin.java). If NOT (plain
 * browser / installed PWA), it falls back to best-effort web behaviour:
 *   - sendSms  -> opens an `sms:` deep link (or the Web Share sheet)
 *   - listMessages -> not possible on the web; returns an empty list
 *   - onIncomingSms -> no-op (the web sandbox cannot read incoming SMS)
 *
 * Public API (always available, on window.VoiceLoopNative):
 *   isNative()                  -> boolean
 *   ensurePermissions()         -> Promise<{granted:boolean, state:string}>
 *   sendSms(to, body)           -> Promise<{sent:boolean, ...}>
 *   listMessages(limit=20)      -> Promise<Array<{address,body,date,read,type}>>
 *   onIncomingSms(callback)     -> unsubscribe function
 *   startListening()            -> Promise<void>
 *   stopListening()             -> Promise<void>
 *   startBackground()           -> Promise<void>   (foreground service: screen-off)
 *   stopBackground()            -> Promise<void>
 *
 * No build step / no imports required: it reads Capacitor off the global that
 * the native runtime injects (window.Capacitor).
 */
(function (global) {
  'use strict';

  // ---- Capacitor detection -------------------------------------------------
  // Capacitor injects `window.Capacitor` inside the native WebView.
  var Capacitor = global.Capacitor;
  var isNative =
    !!Capacitor &&
    typeof Capacitor.isNativePlatform === 'function' &&
    Capacitor.isNativePlatform();

  // Grab a handle to our custom plugin. registerPlugin returns a JS proxy that
  // marshals calls across the bridge; on the web it returns a stub whose calls
  // reject, which is why every method below guards on `isNative` first.
  var Sms = null;
  if (Capacitor && typeof Capacitor.registerPlugin === 'function') {
    // Name must match @CapacitorPlugin(name = "Sms").
    Sms = Capacitor.registerPlugin('Sms');
  }

  // Keep local subscribers so multiple callers can listen to incoming SMS.
  var incomingSubscribers = [];
  var nativeListenerHandle = null;

  function fanOutIncoming(msg) {
    incomingSubscribers.forEach(function (cb) {
      try { cb(msg); } catch (e) { /* one bad subscriber shouldn't break others */ }
    });
  }

  // =========================================================================
  // Native implementations
  // =========================================================================
  var nativeImpl = {
    ensurePermissions: function () {
      return Sms.checkPermissions()
        .then(function (status) {
          if (status && status.sms === 'granted') {
            return { granted: true, state: 'granted' };
          }
          return Sms.requestPermissions().then(function (res) {
            return { granted: res && res.sms === 'granted', state: res ? res.sms : 'denied' };
          });
        });
    },

    sendSms: function (to, body) {
      return Sms.sendSms({ to: String(to), body: String(body) });
    },

    listMessages: function (limit) {
      return Sms.listMessages({ limit: limit || 20 }).then(function (res) {
        return (res && res.messages) || [];
      });
    },

    startListening: function () {
      // Attach the bridge event listener exactly once.
      if (!nativeListenerHandle) {
        nativeListenerHandle = Sms.addListener('smsReceived', function (data) {
          fanOutIncoming({
            address: data.address,
            body: data.body,
            date: data.date
          });
        });
      }
      return Sms.startListening();
    },

    stopListening: function () {
      return Sms.stopListening();
    },

    startBackground: function () {
      return Sms.startForegroundService();
    },

    stopBackground: function () {
      return Sms.stopForegroundService();
    }
  };

  // =========================================================================
  // Web fallbacks (no real SMS access in a browser sandbox)
  // =========================================================================
  var webImpl = {
    ensurePermissions: function () {
      return Promise.resolve({ granted: false, state: 'unavailable' });
    },

    sendSms: function (to, body) {
      // Best effort on the web: open the native SMS composer via deep link.
      // This requires a user gesture and still needs the user to hit "send".
      var href = 'sms:' + encodeURIComponent(to) + '?body=' + encodeURIComponent(body);

      if (global.navigator && typeof global.navigator.share === 'function') {
        // Prefer the share sheet when available (lets the user pick Messages).
        return global.navigator.share({ text: body })
          .then(function () { return { sent: true, via: 'web-share' }; })
          .catch(function () {
            global.location.href = href;
            return { sent: false, via: 'sms-link', note: 'User must confirm send.' };
          });
      }

      try {
        global.location.href = href;
      } catch (e) { /* ignore */ }
      return Promise.resolve({ sent: false, via: 'sms-link', note: 'User must confirm send.' });
    },

    listMessages: function () {
      // Reading the inbox is impossible in a browser. Return empty.
      return Promise.resolve([]);
    },

    startListening: function () { return Promise.resolve(); },
    stopListening: function () { return Promise.resolve(); },
    startBackground: function () { return Promise.resolve(); },
    stopBackground: function () { return Promise.resolve(); }
  };

  var impl = isNative && Sms ? nativeImpl : webImpl;

  // =========================================================================
  // Public, stable API
  // =========================================================================
  var VoiceLoopNative = {
    isNative: function () { return isNative && !!Sms; },

    ensurePermissions: function () { return impl.ensurePermissions(); },

    sendSms: function (to, body) {
      if (!to) return Promise.reject(new Error('sendSms: recipient (to) is required'));
      return impl.sendSms(to, body == null ? '' : body);
    },

    listMessages: function (limit) { return impl.listMessages(limit); },

    /**
     * Subscribe to incoming SMS. Returns an unsubscribe function.
     * On the web this never fires (returns a harmless no-op unsubscribe).
     */
    onIncomingSms: function (callback) {
      if (typeof callback !== 'function') return function () {};
      incomingSubscribers.push(callback);
      return function unsubscribe() {
        var i = incomingSubscribers.indexOf(callback);
        if (i >= 0) incomingSubscribers.splice(i, 1);
      };
    },

    startListening: function () { return impl.startListening(); },
    stopListening: function () { return impl.stopListening(); },

    /** Start/stop the foreground service so messaging survives screen-off. */
    startBackground: function () { return impl.startBackground(); },
    stopBackground: function () { return impl.stopBackground(); }
  };

  // Expose globally. index.html can feature-detect: if (window.VoiceLoopNative.isNative()) {...}
  global.VoiceLoopNative = VoiceLoopNative;

})(typeof window !== 'undefined' ? window : this);
