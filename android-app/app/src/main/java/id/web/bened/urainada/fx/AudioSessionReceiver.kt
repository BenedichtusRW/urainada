package id.web.bened.urainada.fx

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.audiofx.AudioEffect

/**
 * Listens for Android's standard audio effect session broadcasts emitted by native
 * music apps (Spotify, YouTube Music, YouTube, SoundCloud, local players) so
 * AudioDspManager attaches cleanly without root.
 */
class AudioSessionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent == null) return
        val sessionId = intent.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, AudioEffect.ERROR)
        if (sessionId <= 0) return

        when (intent.action) {
            AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION -> {
                AudioDspManager.onExternalSessionOpened(sessionId)
            }
            AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION -> {
                AudioDspManager.onExternalSessionClosed(sessionId)
            }
        }
    }
}
