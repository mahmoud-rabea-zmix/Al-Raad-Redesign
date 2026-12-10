package com.alraad.feature.browser.web

import android.app.Activity
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.widget.FrameLayout
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Hosts the view a page asks to show fullscreen (`WebChromeClient.onShowCustomView`).
 *
 * The page keeps running while it is fullscreen: the WebView is never detached,
 * hidden, paused or reloaded here, so the player, the stream sniffer and every
 * user script inside the page carry on exactly as before. The page's own view is
 * added as one extra opaque layer above the app's content (which also covers the
 * address bar, the bottom toolbar and the app's navigation bar), the screen turns
 * landscape, the system bars go away, and the screen stays on. Leaving fullscreen
 * removes that layer and restores the orientation, the system bars and the
 * keep-screen-on flag to what they were before.
 *
 * Only one layer exists at a time: a page that asks for fullscreen again while it
 * is already fullscreen gets the previous layer closed first.
 */
class WebViewFullscreenHost(
    private val activity: Activity,
    private val rootProvider: (Activity) -> ViewGroup? = { it.findViewById(android.R.id.content) },
) {
    private val _isShowing = MutableStateFlow(false)

    /** Drives the back handler: back leaves fullscreen before it leaves the page. */
    val isShowing: StateFlow<Boolean> = _isShowing.asStateFlow()

    /** The same state without collecting it, for a key press handled outside composition. */
    val isShowingNow: Boolean get() = _isShowing.value

    private var layer: FrameLayout? = null
    private var pageCallback: WebChromeClient.CustomViewCallback? = null
    private var savedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    private var savedKeepScreenOn = false

    fun show(
        view: View,
        callback: WebChromeClient.CustomViewCallback,
    ) {
        if (activity.isFinishing || activity.isDestroyed) {
            runCatching { callback.onCustomViewHidden() }
            return
        }
        // A second request replaces the layer instead of stacking two.
        if (isShowingNow) hide()
        val root = rootProvider(activity)
        if (root == null) {
            runCatching { callback.onCustomViewHidden() }
            return
        }
        val frame =
            FrameLayout(activity).apply {
                setBackgroundColor(Color.BLACK)
                isClickable = true
            }
        (view.parent as? ViewGroup)?.removeView(view)
        frame.addView(
            view,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        root.addView(
            frame,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        layer = frame
        pageCallback = callback
        savedOrientation = activity.requestedOrientation
        savedKeepScreenOn = activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0
        enterChrome()
        _isShowing.value = true
    }

    /** The app leaves fullscreen (back, section or tab change): the page is told, so its player resets. */
    fun hide() = removeLayer(notifyPage = true)

    /** The page left fullscreen by itself; telling it again would re-enter its own exit path. */
    fun onPageExit() = removeLayer(notifyPage = false)

    /** The activity or the browser surface is going away: drop the layer without touching the window. */
    fun dispose() {
        layer?.let { frame ->
            (frame.parent as? ViewGroup)?.removeView(frame)
            frame.removeAllViews()
        }
        layer = null
        pageCallback = null
        _isShowing.value = false
    }

    private fun removeLayer(notifyPage: Boolean) {
        val frame = layer ?: return
        val callback = pageCallback
        layer = null
        pageCallback = null
        (frame.getChildAt(0) as? View)?.let(frame::removeView)
        (frame.parent as? ViewGroup)?.removeView(frame)
        restoreChrome()
        _isShowing.value = false
        if (notifyPage) runCatching { callback?.onCustomViewHidden() }
    }

    private fun enterChrome() {
        runCatching {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun restoreChrome() {
        if (activity.isFinishing || activity.isDestroyed) return
        runCatching {
            activity.requestedOrientation = savedOrientation
            if (!savedKeepScreenOn) activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
}
