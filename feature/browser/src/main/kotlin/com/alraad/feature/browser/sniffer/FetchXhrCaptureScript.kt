package com.alraad.feature.browser.sniffer

/**
 * In-page capture, installed once per page load (main frame) and from there
 * into every same-origin iframe, at every nesting level.
 *
 * Three mechanisms in one script, all reporting through [SnifferJsBridge]:
 * - fetch/XHR patch: reports request URLs, and reports them AGAIN once the
 *   response headers arrive, with the response Content-Type — that is how an
 *   extension-less manifest is recognized (its URL has no .m3u8, its type
 *   does say application/vnd.apple.mpegurl).
 * - DOM observer: watches for <video>/<source>/<audio> elements added late or
 *   with a changed src (players build their element after load), scans the
 *   ones already present, and re-scans 3s and 8s after install for links
 *   that appear late. <track> elements feed the subtitle sniffer, and
 *   <a href> links whose path ends in a known media extension are reported
 *   as streams. A blob: source has no network URL; it is reported so the
 *   log can say WHY nothing was captured instead of staying silent.
 * - Frame recursion: the same install runs inside each same-origin iframe
 *   (cross-origin frames cannot be reached from the parent, so they keep
 *   relying on the network layer). New iframes are installed when the DOM
 *   observer sees them.
 *
 * The script is a named function so a frame can re-install it from source:
 * `frame.eval(__alraadInstall.toString() + call)`.
 */
internal object FetchXhrCaptureScript {
    fun build(token: String): String {
        require(token.matches(Regex("[0-9a-f-]{36}")))
        return """
            function __alraadInstall(token) {
              if (window.__alraadCaptureInstalled === token) return;
              window.__alraadCaptureInstalled = token;
              try { if (window.AlRaadSniffer) window.AlRaadSniffer.registerFrame(token, window.location.href); } catch (_) {}
              var allowed = {accept:true, authorization:true, "content-type":true, range:true};
              function report(rawUrl, headers) {
                try {
                  var url = new URL(rawUrl, location.href);
                  if (url.protocol !== "http:" && url.protocol !== "https:") return;
                  var safe = {};
                  if (headers) headers.forEach(function(value, name) {
                    name = name.toLowerCase();
                    if (allowed[name] && value.length <= 1024) safe[name] = value;
                  });
                  var payload = JSON.stringify({
                    token:token, pageUrl:location.href, url:url.href,
                    headers:safe
                  });
                  if (payload.length <= 16384 && window.AlRaadSniffer)
                    window.AlRaadSniffer.onRequestObserved(payload);
                } catch (_) {}
              }
              var reportedDom = {};
              function reportDom(rawUrl) {
                try {
                  var url = new URL(rawUrl, location.href);
                  if (reportedDom[url.href]) return;
                  reportedDom[url.href] = true;
                  var payload = JSON.stringify({
                    token:token, pageUrl:location.href, url:url.href,
                    headers:{}
                  });
                  if (payload.length <= 16384 && window.AlRaadSniffer)
                    window.AlRaadSniffer.onDomObserved(payload);
                } catch (_) {}
              }
              var reportedSubtitles = {};
              function reportSubtitle(rawUrl) {
                try {
                  var url = new URL(rawUrl, location.href);
                  if (reportedSubtitles[url.href]) return;
                  reportedSubtitles[url.href] = true;
                  var payload = JSON.stringify({
                    token:token, pageUrl:location.href, url:url.href,
                    headers:{}
                  });
                  if (payload.length <= 16384 && window.AlRaadSniffer)
                    window.AlRaadSniffer.onSubtitleObserved(payload);
                } catch (_) {}
              }
              function isMediaLink(href) {
                try {
                  var path = String(href).split("?")[0].split("#")[0];
                  var ext = path.substring(path.lastIndexOf(".") + 1).toLowerCase();
                  return ext === "m3u8" || ext === "mpd" || ext === "mp4" || ext === "webm" || ext === "mkv";
                } catch (_) { return false; }
              }
              if (typeof window.fetch === "function" && typeof Headers === "function") {
                var originalFetch = window.fetch; window.fetch = function(input, init) {
                  var requestUrl = null;
                  try {
                    var request = input instanceof Request ? input : null;
                    var headers = new Headers(request ? request.headers : undefined);
                    if (init && init.headers) new Headers(init.headers).forEach(function(v, k) {
                      headers.set(k, v);
                    });
                    requestUrl = request ? request.url : String(input);
                    report(requestUrl, headers);
                  } catch (_) {}
                  var result = originalFetch.apply(this, arguments);
                  try {
                    if (result && typeof result.then === "function") {
                      result.then(function(resp) {
                        try {
                          var ct = resp && resp.headers && resp.headers.get("content-type");
                          if (ct && requestUrl) {
                            var h = new Headers(); h.set("content-type", ct);
                            report(requestUrl, h);
                          }
                        } catch (_) {}
                      }, function() {});
                    }
                  } catch (_) {}
                  return result;
                };
              }
              if (window.XMLHttpRequest) {
                var open = XMLHttpRequest.prototype.open;
                var setHeader = XMLHttpRequest.prototype.setRequestHeader;
                var send = XMLHttpRequest.prototype.send;
                XMLHttpRequest.prototype.open = function(method, url) {
                  this.__alraadUrl = url; this.__alraadHeaders = {};
                  return open.apply(this, arguments);
                };
                XMLHttpRequest.prototype.setRequestHeader = function(name, value) {
                  var key = String(name).toLowerCase();
                  if (allowed[key] && String(value).length <= 1024) this.__alraadHeaders[key] = String(value);
                  return setHeader.apply(this, arguments);
                };
                XMLHttpRequest.prototype.send = function() {
                  try { report(this.__alraadUrl, new Headers(this.__alraadHeaders || {})); }
                  catch (_) {}
                  var self = this;
                  try {
                    this.addEventListener("readystatechange", function() {
                      try {
                        if (self.readyState >= 2 && !self.__alraadTypeReported) {
                          var ct = self.getResponseHeader("Content-Type");
                          if (ct) {
                            self.__alraadTypeReported = true;
                            var h = new Headers(); h.set("content-type", ct);
                            report(self.__alraadUrl, h);
                          }
                        }
                      } catch (_) {}
                    });
                  } catch (_) {}
                  return send.apply(this, arguments);
                };
              }
              function videoSrc(el) {
                try { return el.currentSrc || el.src || el.getAttribute("src") || null; }
                catch (_) { return null; }
              }
              function scanMedia(root) {
                try {
                  var els = (root || document).querySelectorAll("video, source, audio");
                  for (var i = 0; i < els.length; i++) {
                    var src = videoSrc(els[i]);
                    if (src) reportDom(src);
                  }
                } catch (_) {}
                try {
                  var tracks = (root || document).querySelectorAll("track");
                  for (var j = 0; j < tracks.length; j++) {
                    var tsrc = tracks[j].getAttribute("src") || tracks[j].src;
                    if (tsrc) reportSubtitle(tsrc);
                  }
                } catch (_) {}
                try {
                  var links = (root || document).querySelectorAll("a[href]");
                  for (var k = 0; k < links.length; k++) {
                    var href = links[k].getAttribute("href");
                    if (href && isMediaLink(href)) reportDom(href);
                  }
                } catch (_) {}
              }
              function installInto(win) {
                try {
                  if (!win || win === window) return;
                  if (win.__alraadCaptureInstalled === token) return;
                  win.eval(__alraadInstall.toString() + "\n__alraadInstall(\"" + token + "\");");
                } catch (_) {}
              }
              scanMedia(document);
              setTimeout(function() { try { scanMedia(document); } catch (_) {} }, 3000);
              setTimeout(function() { try { scanMedia(document); } catch (_) {} }, 8000);
              try {
                for (var i = 0; i < window.frames.length; i++) installInto(window.frames[i]);
              } catch (_) {}
              if (window.MutationObserver) {
                var observer = new MutationObserver(function(mutations) {
                  for (var i = 0; i < mutations.length; i++) {
                    var m = mutations[i];
                    if (m.type === "attributes" && (m.target.tagName === "VIDEO" || m.target.tagName === "SOURCE" || m.target.tagName === "AUDIO")) {
                      var s = videoSrc(m.target);
                      if (s) reportDom(s);
                    }
                    if (m.type === "attributes" && m.target.tagName === "TRACK") {
                      var ts = m.target.getAttribute("src") || m.target.src;
                      if (ts) reportSubtitle(ts);
                    }
                    if (m.type === "attributes" && m.target.tagName === "A") {
                      var ahref = m.target.getAttribute("href");
                      if (ahref && isMediaLink(ahref)) reportDom(ahref);
                    }
                    for (var j = 0; j < m.addedNodes.length; j++) {
                      var n = m.addedNodes[j];
                      if (!n || n.nodeType !== 1) continue;
                      if (n.tagName === "VIDEO" || n.tagName === "SOURCE" || n.tagName === "AUDIO") {
                        var s2 = videoSrc(n);
                        if (s2) reportDom(s2);
                      } else if (n.tagName === "TRACK") {
                        var ts2 = n.getAttribute("src") || n.src;
                        if (ts2) reportSubtitle(ts2);
                      } else if (n.tagName === "A") {
                        var href = n.getAttribute("href");
                        if (href && isMediaLink(href)) reportDom(href);
                      } else if (n.tagName === "IFRAME") {
                        try { installInto(n.contentWindow); } catch (_) {}
                      }
                      if (n.querySelectorAll) {
                        scanMedia(n);
                        try {
                          var frames = n.querySelectorAll("iframe");
                          for (var k = 0; k < frames.length; k++) installInto(frames[k].contentWindow);
                        } catch (_) {}
                      }
                    }
                  }
                });
                observer.observe(document.documentElement || document, {childList:true, subtree:true, attributes:true, attributeFilter:["src", "href"]});
              }
            }
            __alraadInstall("$token");
            """.trimIndent()
    }
}
