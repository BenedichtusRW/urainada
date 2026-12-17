package id.web.bened.urainada.fx

import org.json.JSONObject
import java.net.URI
import java.util.Locale

data class DetectedDirectMedia(
    val url: String,
    val kind: DownloadMediaKind,
    val ext: String,
    val label: String
)

data class PageScanResult(
    val pageUrl: String,
    val pageTitle: String,
    val directMedia: List<DetectedDirectMedia>,
    val playingUrl: String = "",
    val hasPlayingElement: Boolean = false
)

/**
 * Inspects the active WebView page DOM & intercepted network requests to detect
 * direct HTML5 <video>/<audio> streams on generic websites unsupported by yt-dlp.
 */
object WebPageMediaScanner {

    private val KNOWN_YTDLP_HOSTS = listOf(
        "youtube.com",
        "youtu.be",
        "soundcloud.com",
        "tiktok.com",
        "instagram.com",
        "facebook.com",
        "fb.watch",
        "x.com",
        "twitter.com",
        "vimeo.com",
        "dailymotion.com",
        "bilibili.com",
        "bilibili.tv",
        "reddit.com",
        "redd.it",
        "twitch.tv",
        "bandcamp.com"
    )

    val SCAN_PAGE_MEDIA_JS: String = """
        (function() {
          try {
            var mediaMap = {};

            function toAbs(raw) {
              if (!raw) return '';
              raw = raw.trim();
              if (raw.indexOf('blob:') === 0) return '';
              try {
                var u = new URL(raw, location.href).href;
                if (u.indexOf('http://') === 0 || u.indexOf('https://') === 0) return u;
              } catch (e) {}
              return '';
            }

            function addMedia(rawUrl, kind, playing) {
              var u = toAbs(rawUrl);
              if (!u) return;
              var key = u.split('#')[0];
              if (!mediaMap[key]) mediaMap[key] = { u: u, k: kind, p: !!playing };
              else if (playing) mediaMap[key].p = true;
            }

            var anyPlaying = false;
            var videos = document.querySelectorAll('video');
            for (var v = 0; v < videos.length; v++) {
              var vPlaying = !videos[v].paused && !videos[v].ended && videos[v].readyState >= 2;
              if (vPlaying) anyPlaying = true;
              if (videos[v].currentSrc) addMedia(videos[v].currentSrc, 'video', vPlaying);
              if (videos[v].src) addMedia(videos[v].src, 'video', vPlaying);
              var vs = videos[v].querySelectorAll('source');
              for (var j = 0; j < vs.length; j++) addMedia(vs[j].src, 'video', vPlaying);
            }

            var audios = document.querySelectorAll('audio');
            for (var a = 0; a < audios.length; a++) {
              var aPlaying = !audios[a].paused && !audios[a].ended && audios[a].readyState >= 2;
              if (aPlaying) anyPlaying = true;
              if (audios[a].currentSrc) addMedia(audios[a].currentSrc, 'audio', aPlaying);
              if (audios[a].src) addMedia(audios[a].src, 'audio', aPlaying);
              var asrc = audios[a].querySelectorAll('source');
              for (var k = 0; k < asrc.length; k++) addMedia(asrc[k].src, 'audio', aPlaying);
            }

            var mediaArr = Object.keys(mediaMap).map(function(k) { return mediaMap[k]; }).slice(0, 12);

            return JSON.stringify({
              title: document.title || '',
              playing: anyPlaying,
              media: mediaArr
            });
          } catch (err) {
            return JSON.stringify({ title: '', media: [] });
          }
        })();
    """.trimIndent()

    fun isKnownVideoPlatform(url: String): Boolean {
        val host = runCatching { URI(url).host?.lowercase(Locale.US) }.getOrNull().orEmpty()
        return KNOWN_YTDLP_HOSTS.any { host == it || host.endsWith(".$it") }
    }

    fun detectDirectMediaFromUrl(url: String): DetectedDirectMedia? {
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) return null
        val low = url.lowercase(Locale.US).substringBefore('?').substringBefore('#')
        if (url.contains("googlevideo.com", true) || url.contains("ytimg.com", true)) return null
        return when {
            low.endsWith(".mp4") -> DetectedDirectMedia(url, DownloadMediaKind.VIDEO, "mp4", "Video MP4 Langsung")
            low.endsWith(".webm") -> DetectedDirectMedia(url, DownloadMediaKind.VIDEO, "webm", "Video WEBM Langsung")
            low.endsWith(".mov") -> DetectedDirectMedia(url, DownloadMediaKind.VIDEO, "mov", "Video MOV Langsung")
            low.endsWith(".m3u8") -> DetectedDirectMedia(url, DownloadMediaKind.VIDEO, "mp4", "Stream HLS (.m3u8)")
            low.endsWith(".mp3") -> DetectedDirectMedia(url, DownloadMediaKind.AUDIO, "mp3", "Audio MP3 Langsung")
            low.endsWith(".m4a") -> DetectedDirectMedia(url, DownloadMediaKind.AUDIO, "m4a", "Audio M4A Langsung")
            low.endsWith(".ogg") -> DetectedDirectMedia(url, DownloadMediaKind.AUDIO, "ogg", "Audio OGG Langsung")
            low.endsWith(".wav") -> DetectedDirectMedia(url, DownloadMediaKind.AUDIO, "wav", "Audio WAV Langsung")
            low.endsWith(".flac") -> DetectedDirectMedia(url, DownloadMediaKind.AUDIO, "flac", "Audio FLAC Langsung")
            else -> null
        }
    }

    fun parseJsScanOutput(
        rawJsResult: String?,
        pageUrl: String,
        interceptedStreams: List<DetectedDirectMedia>
    ): PageScanResult {
        val media = LinkedHashMap<String, DetectedDirectMedia>()
        for (m in interceptedStreams) {
            media[m.url] = m
        }

        var pageTitle = ""
        var playingUrl = ""
        var hasPlaying = false
        if (!rawJsResult.isNullOrBlank() && rawJsResult != "null") {
            runCatching {
                val unwrapped = if (rawJsResult.startsWith("\"")) {
                    JSONObject("{\"v\":$rawJsResult}").getString("v")
                } else {
                    rawJsResult
                }
                val root = JSONObject(unwrapped)
                pageTitle = root.optString("title", "").trim()
                hasPlaying = root.optBoolean("playing", false)

                val mArr = root.optJSONArray("media")
                if (mArr != null) {
                    for (i in 0 until mArr.length()) {
                        val obj = mArr.optJSONObject(i) ?: continue
                        val u = obj.optString("u").trim()
                        if (u.isEmpty()) continue
                        if (playingUrl.isEmpty() && obj.optBoolean("p", false)) playingUrl = u
                        val detected = detectDirectMediaFromUrl(u) ?: DetectedDirectMedia(
                            url = u,
                            kind = if (obj.optString("k") == "audio") DownloadMediaKind.AUDIO else DownloadMediaKind.VIDEO,
                            ext = if (obj.optString("k") == "audio") "mp3" else "mp4",
                            label = if (obj.optString("k") == "audio") "Audio Web Langsung" else "Video Web Langsung"
                        )
                        media[u] = detected
                    }
                }
            }
        }

        return PageScanResult(
            pageUrl = pageUrl,
            pageTitle = pageTitle.ifBlank { "Media Web" },
            directMedia = media.values.toList(),
            playingUrl = playingUrl,
            hasPlayingElement = hasPlaying
        )
    }
}
