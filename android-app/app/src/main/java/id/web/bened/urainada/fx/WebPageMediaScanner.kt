package id.web.bened.urainada.fx

import org.json.JSONObject
import java.net.URI
import java.util.Locale

data class DetectedPhoto(
    val url: String,
    val width: Int,
    val height: Int,
    val alt: String,
    val guessedExt: String,
    @Volatile var estimatedBytes: Long = 0L,
    @Volatile var exactSizeKnown: Boolean = false
)

data class DetectedDirectMedia(
    val url: String,
    val kind: DownloadMediaKind,
    val ext: String,
    val label: String
)

data class PageScanResult(
    val pageUrl: String,
    val pageTitle: String,
    val photos: List<DetectedPhoto>,
    val directMedia: List<DetectedDirectMedia>
)

/**
 * Inspects the active WebView page DOM & intercepted network requests to detect:
 * 1) High-resolution real photos (filtering out tiny UI icons, SVGs, and 1x1 trackers)
 * 2) Direct HTML5 <video>/<audio> streams on generic websites unsupported by yt-dlp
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
            var photoMap = {};
            var mediaMap = {};

            function pickBestSrcset(srcset) {
              if (!srcset) return '';
              var parts = srcset.split(',');
              var bestUrl = '';
              var bestScore = -1;
              for (var i = 0; i < parts.length; i++) {
                var item = parts[i].trim();
                if (!item) continue;
                var segs = item.split(/\s+/);
                var u = segs[0];
                var score = 1;
                if (segs[1]) {
                  var m = segs[1].match(/^(\d+(?:\.\d+)?)(w|x)$/i);
                  if (m) score = parseFloat(m[1]) * (m[2].toLowerCase() === 'x' ? 1000 : 1);
                }
                if (u && score > bestScore) {
                  bestScore = score;
                  bestUrl = u;
                }
              }
              return bestUrl;
            }

            function toAbs(raw) {
              if (!raw) return '';
              raw = raw.trim();
              if (raw.indexOf('data:image/svg') === 0) return '';
              if (raw.indexOf('data:image/') === 0) return raw.length > 400 ? raw : '';
              try {
                var u = new URL(raw, location.href).href;
                if (u.indexOf('http://') === 0 || u.indexOf('https://') === 0) return u;
              } catch (e) {}
              return '';
            }

            function looksLikeJunkImage(u) {
              var low = u.toLowerCase();
              if (low.indexOf('.svg') !== -1 || low.indexOf('favicon') !== -1) return true;
              if (low.indexOf('sprite') !== -1 || low.indexOf('blank.gif') !== -1) return true;
              if (low.indexOf('1x1') !== -1 || low.indexOf('pixel.gif') !== -1) return true;
              return false;
            }

            function addPhoto(rawUrl, w, h, alt, forceKeep) {
              var u = toAbs(rawUrl);
              if (!u || looksLikeJunkImage(u)) return;
              w = Math.round(w || 0);
              h = Math.round(h || 0);
              if (!forceKeep && (w < 180 || h < 180)) return;
              var key = u.split('#')[0];
              var existing = photoMap[key];
              if (!existing || (w * h) > (existing.w * existing.h)) {
                photoMap[key] = { u: u, w: w, h: h, alt: (alt || '').trim().slice(0, 80) };
              }
            }

            function addMedia(rawUrl, kind) {
              var u = toAbs(rawUrl);
              if (!u || u.indexOf('blob:') === 0) return;
              var key = u.split('#')[0];
              if (!mediaMap[key]) mediaMap[key] = { u: u, k: kind };
            }

            var metas = document.querySelectorAll('meta[property="og:image"], meta[name="twitter:image"], meta[property="og:image:secure_url"]');
            for (var m = 0; m < metas.length; m++) {
              addPhoto(metas[m].getAttribute('content'), 1080, 1080, document.title, true);
            }

            var imgs = document.querySelectorAll('img');
            for (var i = 0; i < imgs.length; i++) {
              var img = imgs[i];
              var rect = img.getBoundingClientRect ? img.getBoundingClientRect() : { width: 0, height: 0 };
              var w = img.naturalWidth || rect.width || 0;
              var h = img.naturalHeight || rect.height || 0;
              var best = pickBestSrcset(img.getAttribute('srcset') || img.getAttribute('data-srcset')) ||
                         img.currentSrc ||
                         img.getAttribute('data-original') ||
                         img.getAttribute('data-src') ||
                         img.getAttribute('src');
              addPhoto(best, w, h, img.alt || '', false);
            }

            var sources = document.querySelectorAll('picture source[srcset]');
            for (var s = 0; s < sources.length; s++) {
              var pImg = sources[s].parentElement ? sources[s].parentElement.querySelector('img') : null;
              var pw = pImg ? (pImg.naturalWidth || 640) : 640;
              var ph = pImg ? (pImg.naturalHeight || 640) : 640;
              addPhoto(pickBestSrcset(sources[s].getAttribute('srcset')), pw, ph, pImg ? pImg.alt : '', false);
            }

            var bgEls = document.querySelectorAll('div, section, article, figure, a');
            var bgLimit = Math.min(bgEls.length, 250);
            for (var b = 0; b < bgLimit; b++) {
              var el = bgEls[b];
              var st = window.getComputedStyle ? window.getComputedStyle(el) : null;
              if (!st || !st.backgroundImage || st.backgroundImage === 'none') continue;
              var bm = st.backgroundImage.match(/url\(["']?([^"')]+)["']?\)/i);
              if (bm && bm[1]) {
                var br = el.getBoundingClientRect ? el.getBoundingClientRect() : { width: 0, height: 0 };
                addPhoto(bm[1], br.width, br.height, '', false);
              }
            }

            var videos = document.querySelectorAll('video');
            for (var v = 0; v < videos.length; v++) {
              if (videos[v].currentSrc) addMedia(videos[v].currentSrc, 'video');
              if (videos[v].src) addMedia(videos[v].src, 'video');
              var vs = videos[v].querySelectorAll('source');
              for (var j = 0; j < vs.length; j++) addMedia(vs[j].src, 'video');
            }

            var audios = document.querySelectorAll('audio');
            for (var a = 0; a < audios.length; a++) {
              if (audios[a].currentSrc) addMedia(audios[a].currentSrc, 'audio');
              if (audios[a].src) addMedia(audios[a].src, 'audio');
              var asrc = audios[a].querySelectorAll('source');
              for (var k = 0; k < asrc.length; k++) addMedia(asrc[k].src, 'audio');
            }

            var photosArr = Object.keys(photoMap).map(function(k) { return photoMap[k]; });
            photosArr.sort(function(x, y) { return (y.w * y.h) - (x.w * x.h); });
            if (photosArr.length > 40) photosArr = photosArr.slice(0, 40);

            var mediaArr = Object.keys(mediaMap).map(function(k) { return mediaMap[k]; }).slice(0, 12);

            return JSON.stringify({
              title: document.title || '',
              photos: photosArr,
              media: mediaArr
            });
          } catch (err) {
            return JSON.stringify({ title: '', photos: [], media: [] });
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
        // Ignore YouTube/Googlevideo segmented internal chunks (yt-dlp handles those cleanly)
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

    fun guessImageExtFromUrl(url: String): String {
        val low = url.lowercase(Locale.US)
        if (low.startsWith("data:image/png")) return "png"
        if (low.startsWith("data:image/webp")) return "webp"
        if (low.startsWith("data:image/gif")) return "gif"
        if (low.startsWith("data:image/jpeg") || low.startsWith("data:image/jpg")) return "jpg"
        val path = low.substringBefore('?').substringBefore('#')
        return when {
            path.endsWith(".png") || low.contains("format=png") || low.contains("fm=png") -> "png"
            path.endsWith(".webp") || low.contains("format=webp") || low.contains("fm=webp") -> "webp"
            path.endsWith(".gif") || low.contains("format=gif") -> "gif"
            path.endsWith(".avif") -> "avif"
            path.endsWith(".jpeg") || path.endsWith(".jpg") -> "jpg"
            else -> "jpg"
        }
    }

    fun parseJsScanOutput(
        rawJsResult: String?,
        pageUrl: String,
        interceptedStreams: List<DetectedDirectMedia>
    ): PageScanResult {
        val photos = ArrayList<DetectedPhoto>()
        val media = LinkedHashMap<String, DetectedDirectMedia>()
        for (m in interceptedStreams) {
            media[m.url] = m
        }

        var pageTitle = ""
        if (!rawJsResult.isNullOrBlank() && rawJsResult != "null") {
            runCatching {
                // evaluateJavascript returns a JSON-quoted string; unwrap via JSONObject wrapper
                val unwrapped = if (rawJsResult.startsWith("\"")) {
                    JSONObject("{\"v\":$rawJsResult}").getString("v")
                } else {
                    rawJsResult
                }
                val root = JSONObject(unwrapped)
                pageTitle = root.optString("title", "").trim()

                val pArr = root.optJSONArray("photos")
                if (pArr != null) {
                    for (i in 0 until pArr.length()) {
                        val obj = pArr.optJSONObject(i) ?: continue
                        val u = obj.optString("u").trim()
                        if (u.isEmpty()) continue
                        val w = obj.optInt("w", 0)
                        val h = obj.optInt("h", 0)
                        val alt = obj.optString("alt", "")
                        val ext = guessImageExtFromUrl(u)
                        val est = WebPhotoDownloader.estimatePhotoBytesFallback(w, h, ext)
                        photos.add(
                            DetectedPhoto(
                                url = u,
                                width = w,
                                height = h,
                                alt = alt,
                                guessedExt = ext,
                                estimatedBytes = est,
                                exactSizeKnown = false
                            )
                        )
                    }
                }

                val mArr = root.optJSONArray("media")
                if (mArr != null) {
                    for (i in 0 until mArr.length()) {
                        val obj = mArr.optJSONObject(i) ?: continue
                        val u = obj.optString("u").trim()
                        if (u.isEmpty()) continue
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
            pageTitle = pageTitle.ifBlank { "Halaman Web" },
            photos = photos,
            directMedia = media.values.toList()
        )
    }
}
