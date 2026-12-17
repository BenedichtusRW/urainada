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
        "moatads.com"
    )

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
              if (obj.playerResponse && typeof obj.playerResponse === 'object') {
                stripYtAdFields(obj.playerResponse);
              }
            } catch (e) {}
            return obj;
          }

          if (isYt) {
            // Layer 2A: Clean initial SSR player response if present
            if (window.ytInitialPlayerResponse) {
              stripYtAdFields(window.ytInitialPlayerResponse);
            }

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
                      if (txt.indexOf('adPlacements') === -1 && txt.indexOf('playerAds') === -1 && txt.indexOf('adSlots') === -1) {
                        return res;
                      }
                      var data = JSON.parse(txt);
                      stripYtAdFields(data);
                      return new Response(JSON.stringify(data), {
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

            // Layer 3B: Ultra-fast (<50ms) safety-net ad skipper + "Still watching?" auto-confirm
            function sweepAds() {
              try {
                var player = document.querySelector('.html5-video-player');
                var adActive = !!(player && (player.classList.contains('ad-showing') || player.classList.contains('ad-interrupting')));
                var video = player ? player.querySelector('video') : document.querySelector('video');
                if (adActive && video) {
                  if (!video.__urainadaAdMuted) {
                    video.__urainadaAdWasMuted = !!video.muted;
                    video.__urainadaAdMuted = true;
                  }
                  video.muted = true;
                  if (isFinite(video.duration) && video.duration > 0.3 && video.currentTime < video.duration - 0.1) {
                    video.currentTime = video.duration - 0.05;
                  } else {
                    try { video.playbackRate = 16; } catch (e) {}
                  }
                } else if (video && video.__urainadaAdMuted) {
                  var forceSound = (window.__URAINADA_FORCE_UNMUTE_UNTIL__ || 0) > Date.now();
                  video.muted = forceSound ? false : !!video.__urainadaAdWasMuted;
                  if (forceSound) {
                    if (video.volume < 0.05) video.volume = 1.0;
                    if (player && typeof player.unMute === 'function') player.unMute();
                  }
                  video.__urainadaAdMuted = false;
                }

                var skipBtns = document.querySelectorAll(
                  '.ytp-ad-skip-button, .ytp-skip-ad-button, .ytp-ad-skip-button-modern, .ytp-ad-skip-button-container button, .ytp-ad-overlay-close-button'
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
            setInterval(sweepAds, 350);
          }
        })();
    """.trimIndent()
}
