package id.web.bened.urainada.fx

import android.content.Context
import android.util.AttributeSet
import android.view.View
import android.webkit.WebView

/**
 * Custom WebView subclass that keeps HTML5 <video> elements (such as m.youtube.com and
 * www.youtube.com) alive when the screen turns off or the user switches apps.
 * Standard Android WebView pauses all <video> streams at the Chromium C++ layer whenever
 * onWindowVisibilityChanged receives View.GONE or View.INVISIBLE.
 */
class BackgroundWebView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : WebView(context, attrs) {

    @Volatile
    var allowBackgroundPlayback: Boolean = true

    override fun onWindowVisibilityChanged(visibility: Int) {
        if (allowBackgroundPlayback && visibility != View.VISIBLE) {
            super.onWindowVisibilityChanged(View.VISIBLE)
            return
        }
        super.onWindowVisibilityChanged(visibility)
    }

    override fun onVisibilityChanged(changedView: View, visibility: Int) {
        if (allowBackgroundPlayback && visibility != View.VISIBLE) {
            super.onVisibilityChanged(changedView, View.VISIBLE)
            return
        }
        super.onVisibilityChanged(changedView, visibility)
    }
}
