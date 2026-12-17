package id.web.bened.urainada.fx

import android.net.Uri
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.util.Locale

/**
 * 3-Layer local AdBlock engine for UraiNada Browser (Lite & Pro):
 * 1) Network-layer request blocking (ad domains & YouTube ad stats/midroll endpoints)
 * 2) In-page JSON payload stripping (fetch/XHR/ytInitialPlayerResponse adPlacements/playerAds/adSlots)
 * 3) Auto-skip safety net (<50 ms) + Cosmetic CSS hiding + auto-dismiss "Still watching?" prompts
 */
object AdBlockEngine {

    private val blockedHostSuffixes = arrayOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "adservice.google.com",
        "pagead2.googlesyndication.com",
        "fundingchoicesmessages.google.com",
        "google-analytics.com",
        "googletagmanager.com",
        "adnxs.com",
        "adsrvr.org",
        "taboola.com",
        "outbrain.com",
        "popads.net",
        "popcash.net",
        "exoclick.com",
        "propellerads.com",
        "adsterra.com",
        "mgid.com",
        "criteo.com",
        "pubmatic.com",
        "rubiconproject.com",
        "openx.net",
        "amazon-adsystem.com",
        "moatads.com",
        "clickadu.com",
        "hilltopads.net",
        "monetag.com",
        "adcash.com",
        "juicyads.com",
        "trafficjunky.net",
        "trafficstars.com",
        "tsyndicate.com",
        "realsrv.com",
        "highperformanceformat.com",
        "topcreativeformat.com",
        "profitablegatecpm.com",
        "effectivegatecpm.com",
        "plugrush.com",
        "richads.com",
        "evadav.com",
        "galaksion.com",
        "zeropark.com",
        "admaven.com",
        "onclickalgo.com",
        "onclicksuper.com",
        "alwingulla.com",
        "dolohen.com",
        "acscdn.com",
        "wpadmngr.com",
        "bet365.com"
    )

    private val trustedCoreHostSuffixes = arrayOf(
        "youtube.com",
        "youtu.be",
        "google.com",
        "google.co.id",
        "accounts.google.com",
        "soundcloud.com",
        "tiktok.com",
        "instagram.com",
        "spotify.com",
        "github.com",
        "bened.web.id",
        "wikipedia.org",
        "facebook.com",
        "x.com",
        "twitter.com",
        "reddit.com"
    )

    private val popupAdPathMarkers = arrayOf(
        "/afu.php",
        "/popunder",
        "popunder=",
        "/adclick",
        "/clicktrack",
        "/jump/next.php",
        "zoneid=",
        "adzone=",
        "pub_id="
    )

    private fun hostMatches(host: String, list: Array<String>): Boolean {
        for (suffix in list) {
            if (host == suffix || host.endsWith(".$suffix")) return true
        }
        return false
    }

    /**
     * Checks main-frame or popup navigation URLs (window.open / target="_blank" / cross-domain ad redirects)
     * so ad popunders are stopped BEFORE leaving page A/1 or opening junk tabs.
     */
    fun shouldBlockNavigation(uri: Uri?, currentPageUrl: String?): Boolean {
        if (uri == null) return false
        val scheme = uri.scheme?.lowercase(Locale.US).orEmpty()
        if (scheme == "about" || scheme == "javascript" || scheme == "data") return false
        if (scheme != "http" && scheme != "https") return true

        val host = uri.host?.lowercase(Locale.US) ?: return false
        if (hostMatches(host, blockedHostSuffixes)) return true
        if (hostMatches(host, trustedCoreHostSuffixes)) return false

        val full = uri.toString().lowercase(Locale.US)
        val curHost = runCatching { Uri.parse(currentPageUrl.orEmpty()).host?.lowercase(Locale.US) }.getOrNull().orEmpty()
        val isCrossHost = curHost.isNotEmpty() && host != curHost && !host.endsWith(".$curHost") && !curHost.endsWith(".$host")
        if (isCrossHost) {
            for (marker in popupAdPathMarkers) {
                if (full.contains(marker)) return true
            }
            if ((host.startsWith("ad.") || host.startsWith("ads.") || host.startsWith("pop.") || host.startsWith("trk.")) &&
                (full.contains("click") || full.contains("redirect") || full.contains("zone") || full.contains("banner"))
            ) {
                return true
            }
        }
        return false
    }

    private val youtubeAdPathMarkers = arrayOf(
        "/pagead/",
        "/ptracking",
        "/api/stats/ads",
        "/api/stats/atr",
        "/get_midroll_info",
        "/youtubei/v1/log_event",
        "adformat=",
        "adunit=",
        "ad_type="
    )

    fun shouldBlockRequest(uri: Uri?, isMainFrame: Boolean): Boolean {
        if (uri == null || isMainFrame) return false
        val host = uri.host?.lowercase(Locale.US) ?: return false
        val full = uri.toString().lowercase(Locale.US)

        // Never interfere with primary media streams or artwork CDNs
        if (host.endsWith("ytimg.com") || host.endsWith("googleusercontent.com") || host.endsWith("ggpht.com")) {
            return false
        }
        if (host.endsWith("googlevideo.com")) {
            // Only block explicit ad-only videoplayback pings, never real media chunks
            return full.contains("&oad=") || full.contains("?oad=") || full.contains("&ctier=l")
        }

        for (suffix in blockedHostSuffixes) {
            if (host == suffix || host.endsWith(".$suffix")) {
                return true
            }
        }

        if (host.endsWith("youtube.com") || host.endsWith("youtube-nocookie.com")) {
            for (marker in youtubeAdPathMarkers) {
                if (full.contains(marker)) return true
            }
        }
        return false
    }

    fun emptyBlockedResponse(): WebResourceResponse {
        return WebResourceResponse(
            "text/plain",
            "utf-8",
            204,
            "No Content",
            mapOf("Cache-Control" to "no-store"),
            ByteArrayInputStream(ByteArray(0))
        )
    }

    val ADBLOCK_INJECT_JS: String = """
        (function() {
          if (window.__URAINADA_ADBLOCK_ON__) return;
          window.__URAINADA_ADBLOCK_ON__ = true;

          var host = (location.hostname || '').toLowerCase();
          var isYt = host.indexOf('youtube.com') !== -1 || host === 'youtu.be';

          function stripYtAdFields(obj) {
            if (!obj || typeof obj !== 'object') return obj;
            try {
              if ('adPlacements' in obj) obj.adPlacements = [];
              if ('playerAds' in obj) obj.playerAds = [];
              if ('adSlots' in obj) obj.adSlots = [];
              if ('adBreakHeartbeatParams' in obj) delete obj.adBreakHeartbeatParams;
              if ('adBreakParams' in obj) delete obj.adBreakParams;
              if (obj.playerResponse && typeof obj.playerResponse === 'object') {
                stripYtAdFields(obj.playerResponse);
              }
            } catch (e) {}
            return obj;
          }

          function stripYtAdJsonText(txt) {
            if (!txt || typeof txt !== 'string') return txt;
            if (txt.indexOf('adPlacements') === -1 && txt.indexOf('playerAds') === -1 && txt.indexOf('adSlots') === -1) {
              return txt;
            }
            try {
              var data = JSON.parse(txt);
              stripYtAdFields(data);
              return JSON.stringify(data);
            } catch (e) {
              return txt;
            }
          }

          if (isYt) {
            // Layer 2A: Clean initial SSR player response & trap future SPA assignments
            try {
              if (window.ytInitialPlayerResponse) {
                stripYtAdFields(window.ytInitialPlayerResponse);
              }
              if (!window.__URAINADA_YTIPR_TRAPPED__) {
                window.__URAINADA_YTIPR_TRAPPED__ = true;
                var _ytipr = window.ytInitialPlayerResponse;
                Object.defineProperty(window, 'ytInitialPlayerResponse', {
                  configurable: true,
                  get: function() { return _ytipr; },
                  set: function(v) { _ytipr = stripYtAdFields(v); }
                });
              }
            } catch (e) {}

            // Layer 2B: Hook fetch() for /youtubei/v1/player and /youtubei/v1/next
            if (window.fetch && !window.__URAINADA_FETCH_HOOKED__) {
              window.__URAINADA_FETCH_HOOKED__ = true;
              var origFetch = window.fetch.bind(window);
              window.fetch = function(input, init) {
                var url = (typeof input === 'string') ? input : (input && input.url ? String(input.url) : '');
                if (url.indexOf('/youtubei/v1/player') === -1 && url.indexOf('/youtubei/v1/next') === -1) {
                  return origFetch(input, init);
                }
                return origFetch(input, init).then(function(res) {
                  try {
                    var ct = (res.headers && res.headers.get('content-type')) || '';
                    if (ct.indexOf('json') === -1) return res;
                    return res.clone().text().then(function(txt) {
                      var cleaned = stripYtAdJsonText(txt);
                      if (cleaned === txt) return res;
                      return new Response(cleaned, {
                        status: res.status,
                        statusText: res.statusText,
                        headers: res.headers
                      });
                    }).catch(function() { return res; });
                  } catch (e) {
                    return res;
                  }
                });
              };
            }

            // Layer 2C: Hook XMLHttpRequest so mobile YouTube SPA auto-next requests cannot inject 6s bumper ads
            if (window.XMLHttpRequest && !window.__URAINADA_XHR_HOOKED__) {
              window.__URAINADA_XHR_HOOKED__ = true;
              var origOpen = XMLHttpRequest.prototype.open;
              var origSend = XMLHttpRequest.prototype.send;
              XMLHttpRequest.prototype.open = function(method, url) {
                try {
                  var u = String(url || '');
                  this.__urainadaStripYt = (u.indexOf('/youtubei/v1/player') !== -1 || u.indexOf('/youtubei/v1/next') !== -1);
                } catch (e) {
                  this.__urainadaStripYt = false;
                }
                return origOpen.apply(this, arguments);
              };
              XMLHttpRequest.prototype.send = function() {
                if (this.__urainadaStripYt) {
                  var xhr = this;
                  xhr.addEventListener('readystatechange', function() {
                    if (xhr.readyState !== 4 || xhr.__urainadaPatched) return;
                    xhr.__urainadaPatched = true;
                    try {
                      if (xhr.responseType === '' || xhr.responseType === 'text') {
                        var origText = xhr.responseText;
                        var cleanText = stripYtAdJsonText(origText);
                        if (cleanText !== origText) {
                          Object.defineProperty(xhr, 'responseText', { configurable: true, get: function() { return cleanText; } });
                          Object.defineProperty(xhr, 'response', { configurable: true, get: function() { return cleanText; } });
                        }
                      } else if (xhr.responseType === 'json' && xhr.response && typeof xhr.response === 'object') {
                        stripYtAdFields(xhr.response);
                      }
                    } catch (e) {}
                  });
                }
                return origSend.apply(this, arguments);
              };
            }

            // Layer 3A: Cosmetic CSS to hide promoted cards, feed banners, and Premium popups
            if (!document.getElementById('urainada-adblock-css')) {
              var st = document.createElement('style');
              st.id = 'urainada-adblock-css';
              st.textContent = [
                'ytm-promoted-sparkles-web-renderer,',
                'ytm-promoted-sparkles-text-search-renderer,',
                'ytm-promoted-video-renderer,',
                'ytm-companion-slot,',
                'ytm-statement-banner-renderer,',
                'ytd-ad-slot-renderer,',
                'ytd-in-feed-ad-layout-renderer,',
                'ytd-promoted-sparkles-web-renderer,',
                'ytd-banner-promo-renderer,',
                'ytd-player-legacy-desktop-watch-ads-renderer,',
                'ytmusic-mealbar-promo-renderer,',
                'yt-mealbar-promo-renderer,',
                '.ytp-ad-module,',
                '.ytp-ad-overlay-container,',
                '.ytp-ad-image-overlay,',
                '.ytp-ad-text-overlay,',
                '.ytp-featured-product,',
                '.ad-container,',
                '#player-ads,',
                '#masthead-ad { display: none !important; height: 0 !important; min-height: 0 !important; }'
              ].join('\n');
              (document.head || document.documentElement).appendChild(st);
            }

            // Layer 3B: Ultra-fast safety-net ad skipper (anti-00:06 freeze) + "Still watching?" auto-confirm
            function sweepAds() {
              try {
                var player = document.getElementById('movie_player') || document.querySelector('.html5-video-player');
                var adActive = !!(player && (player.classList.contains('ad-showing') || player.classList.contains('ad-interrupting')));
                var video = player ? player.querySelector('video') : document.querySelector('video');
                if (adActive && video) {
                  if (!video.__urainadaAdMuted) {
                    video.__urainadaAdWasMuted = !!video.muted;
                    video.__urainadaAdMuted = true;
                    video.__urainadaAdStartedAt = Date.now();
                  }
                  video.muted = true;
                  try { video.playbackRate = 16; } catch (e) {}
                  if (isFinite(video.duration) && video.duration > 0.2) {
                    if (video.currentTime < video.duration - 0.05) {
                      try { video.currentTime = video.duration; } catch (e) {}
                    }
                  }
                  // Critical: keep ad playing to completion so 'ended' fires even when screen is locked (fixes 00:06/00:06 freeze!)
                  if (video.paused && !video.ended) {
                    video.play().catch(function(){});
                    if (player && typeof player.playVideo === 'function') {
                      try { player.playVideo(); } catch (e) {}
                    }
                  } else if (Date.now() - (video.__urainadaAdStartedAt || 0) > 1200) {
                    // Safety nudge if ad stalls right at duration boundary
                    if (isFinite(video.duration) && video.duration > 0.2) {
                      try { video.currentTime = video.duration; } catch (e) {}
                    }
                    video.play().catch(function(){});
                  }
                } else if (video && video.__urainadaAdMuted) {
                  var forceSound = (window.__URAINADA_FORCE_UNMUTE_UNTIL__ || 0) > Date.now();
                  video.muted = forceSound ? false : !!video.__urainadaAdWasMuted;
                  if (forceSound || !video.muted) {
                    if (video.volume < 0.05) video.volume = 1.0;
                    if (player && typeof player.unMute === 'function') player.unMute();
                  }
                  video.__urainadaAdMuted = false;
                  video.__urainadaAdStartedAt = 0;
                  try { video.playbackRate = 1.0; } catch (e) {}
                  if (window.__URAINADA_REAPPLY_FX__) {
                    window.__URAINADA_REAPPLY_FX__();
                  }
                  if (!window.__URAINADA_USER_PAUSED__ && video.paused && !video.ended) {
                    video.play().catch(function(){});
                  }
                  if (window.__URAINADA_REPORT_MEDIA__) {
                    window.__URAINADA_REPORT_MEDIA__(true);
                  }
                }

                var skipBtns = document.querySelectorAll(
                  '.ytp-ad-skip-button, .ytp-skip-ad-button, .ytp-ad-skip-button-modern, .ytp-ad-skip-button-container button, .ytp-ad-skip-button-slot button, .ytp-ad-overlay-close-button'
                );
                for (var i = 0; i < skipBtns.length; i++) {
                  if (skipBtns[i] && typeof skipBtns[i].click === 'function') skipBtns[i].click();
                }

                // Auto-confirm "Are you still watching?" so overnight YT Music playlists never stall
                var confirmBtn = document.querySelector('ytmusic-you-there-renderer button, yt-confirm-dialog-renderer #confirm-button button');
                if (confirmBtn && confirmBtn.offsetParent !== null) {
                  confirmBtn.click();
                }
              } catch (e) {}
            }

            sweepAds();
            setInterval(sweepAds, 250);
          } else {
            // Non-YouTube generic web popup/popunder shield (stops empty/ad-network window.open before leaving A/1)
            if (!window.__URAINADA_POPUP_GUARD__) {
              window.__URAINADA_POPUP_GUARD__ = true;
              var origOpenWin = window.open;
              if (typeof origOpenWin === 'function') {
                window.open = function(url, target, features) {
                  try {
                    var raw = String(url || '').trim();
                    if (!raw || raw === 'about:blank') return null;
                    var low = raw.toLowerCase();
                    if (/popads|popcash|adsterra|exoclick|propellerads|clickadu|hilltopads|monetag|adcash|juicyads|trafficjunky|trafficstars|tsyndicate|realsrv|highperformanceformat|profitablegatecpm|effectivegatecpm|plugrush|richads|evadav|galaksion|zeropark|admaven|onclickalgo|onclicksuper|alwingulla|dolohen|\/afu\.php|popunder|zoneid=/.test(low)) {
                      return null;
                    }
                  } catch (e) {}
                  return origOpenWin.apply(window, arguments);
                };
              }
            }
          }
        })();
    """.trimIndent()
}
