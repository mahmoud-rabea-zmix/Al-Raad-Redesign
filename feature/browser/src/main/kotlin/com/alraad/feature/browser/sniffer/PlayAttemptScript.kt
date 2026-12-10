package com.alraad.feature.browser.sniffer

/**
 * Best-effort play attempts for lazy players: most channel pages only request
 * the stream after a tap, so the app tries the same tap itself.
 *
 * [PLAY_JS] calls play() on every video element, then clicks the first
 * play-labelled control once. A second click could pause what the first
 * started, so callers must run it at most once per page.
 *
 * [SERVER_JS] is for hidden WebViews only (Library refresh): when the page
 * shows no playable video at all, it clicks the first control whose text is
 * a bare domain — how streaming sites label their server buttons
 * (doodstream.com, mixdrop.ps). In a hidden WebView a wrong tap costs
 * nothing; in a visible tab it could navigate the user away, so the live tab
 * never runs it.
 */
internal object PlayAttemptScript {
    const val PLAY_JS =
        "(function(){try{" +
            "document.querySelectorAll('video').forEach(function(v){var p=v.play();if(p&&p.catch)p.catch(function(){});});" +
            "var els=document.querySelectorAll('button,[role=button],a,div');" +
            "for(var i=0;i<els.length;i++){" +
            "var l=((els[i].getAttribute('aria-label')||'')+' '+(els[i].className||'')+' '+(els[i].id||'')).toLowerCase();" +
            "if(l.indexOf('play')!==-1||l.indexOf('تشغيل')!==-1){els[i].click();break;}}" +
            "}catch(e){}})();"

    const val SERVER_JS =
        "(function(){try{" +
            "if(document.querySelector('video[src],video source[src]'))return;" +
            "var els=document.querySelectorAll('button,a');" +
            "for(var i=0;i<els.length;i++){" +
            "var t=(els[i].textContent||'').trim().toLowerCase();" +
            "if(/^[a-z0-9-]+\\.[a-z]{2,}(\\.[a-z]{2,})?$/.test(t)){els[i].click();break;}}" +
            "}catch(e){}})();"
}
