package com.alraad.feature.browser.sniffer

internal object FetchXhrCaptureScript {
    /** Token-free variant for `addDocumentStartJavaScript`: it runs before page scripts, so no per-page secret is injected. */
    fun buildStatic(): String = script("")

    fun build(token: String): String {
        require(token.matches(Regex("[0-9a-f-]{36}")))
        return script(token)
    }

    private fun script(token: String): String {
        return """
            (function(token) {
              if (window.__alraadCaptureInstalled === token) return;
              window.__alraadCaptureInstalled = token;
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
                    token:token, pageUrl:location.href, subFrame:window !== window.top, topOrigin:(location.ancestorOrigins && location.ancestorOrigins.length ? location.ancestorOrigins[location.ancestorOrigins.length - 1] : ""), url:url.href,
                    headers:safe
                  });
                  if (payload.length <= 16384 && window.AlRaadSniffer)
                    window.AlRaadSniffer.onRequestObserved(payload);
                } catch (_) {}
              }
              if (typeof window.fetch === "function" && typeof Headers === "function") {
                var originalFetch = window.fetch; window.fetch = function(input, init) {
                  try {
                    var request = input instanceof Request ? input : null;
                    var headers = new Headers(request ? request.headers : undefined);
                    if (init && init.headers) new Headers(init.headers).forEach(function(v, k) {
                      headers.set(k, v);
                    });
                    report(request ? request.url : String(input), headers);
                  } catch (_) {}
                  return originalFetch.apply(this, arguments);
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
                  return send.apply(this, arguments);
                };
              }
            })("$token");
            """.trimIndent()
    }
}
