package com.alraad.feature.browser.web

import android.app.Activity
import android.content.pm.ActivityInfo
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@Config(sdk = [35])
@RunWith(RobolectricTestRunner::class)
class WebViewFullscreenHostTest {
    private class RecordingCallback : WebChromeClient.CustomViewCallback {
        var hidden = 0

        override fun onCustomViewHidden() {
            hidden += 1
        }
    }

    private fun activity(): Activity = Robolectric.buildActivity(Activity::class.java).setup().get()

    private fun contentOf(activity: Activity): ViewGroup = activity.findViewById(android.R.id.content)

    @Test
    fun `showing adds one layer above the app content and reports it`() {
        val activity = activity()
        val host = WebViewFullscreenHost(activity)
        val playerView = FrameLayout(activity)
        val callback = RecordingCallback()

        host.show(playerView, callback)

        assertTrue(host.isShowingNow)
        assertTrue(host.isShowing.value)
        val content = contentOf(activity)
        assertEquals(1, content.childCount)
        val layer = content.getChildAt(0) as FrameLayout
        assertEquals(playerView, layer.getChildAt(0))
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, activity.requestedOrientation)
    }

    @Test
    fun `hiding removes the layer, restores the orientation and tells the page once`() {
        val activity = activity()
        val originalOrientation = activity.requestedOrientation
        val host = WebViewFullscreenHost(activity)
        val callback = RecordingCallback()

        host.show(FrameLayout(activity), callback)
        host.hide()

        assertFalse(host.isShowingNow)
        assertEquals(0, contentOf(activity).childCount)
        assertEquals(originalOrientation, activity.requestedOrientation)
        assertEquals(1, callback.hidden)
    }

    @Test
    fun `a page that exits fullscreen itself is not told again`() {
        val activity = activity()
        val host = WebViewFullscreenHost(activity)
        val callback = RecordingCallback()

        host.show(FrameLayout(activity), callback)
        host.onPageExit()

        assertFalse(host.isShowingNow)
        assertEquals(0, contentOf(activity).childCount)
        assertEquals(0, callback.hidden)
    }

    @Test
    fun `a second request replaces the first layer and closes the first request`() {
        val activity = activity()
        val host = WebViewFullscreenHost(activity)
        val first = RecordingCallback()
        val second = RecordingCallback()
        val secondView = FrameLayout(activity)

        host.show(FrameLayout(activity), first)
        host.show(secondView, second)

        assertTrue(host.isShowingNow)
        assertEquals(1, first.hidden)
        val content = contentOf(activity)
        assertEquals(1, content.childCount)
        assertEquals(secondView, (content.getChildAt(0) as FrameLayout).getChildAt(0))
    }

    @Test
    fun `dispose restores the window and notifies the player`() {
        val activity = activity()
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        val host = WebViewFullscreenHost(activity)
        val callback = RecordingCallback()

        host.show(FrameLayout(activity), callback)
        host.dispose()

        assertFalse(host.isShowingNow)
        assertEquals(0, contentOf(activity).childCount)
        assertEquals(1, callback.hidden)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, activity.requestedOrientation)
    }

    @Test
    fun `hiding without showing is a no-op`() {
        val activity = activity()
        val host = WebViewFullscreenHost(activity)

        host.hide()
        host.onPageExit()
        host.dispose()

        assertFalse(host.isShowingNow)
        assertEquals(0, contentOf(activity).childCount)
    }

    @Test
    fun `the page view is taken from its previous parent before it is shown`() {
        val activity = activity()
        val host = WebViewFullscreenHost(activity)
        val previousParent = FrameLayout(ApplicationProvider.getApplicationContext())
        val playerView = View(activity)
        previousParent.addView(playerView)

        host.show(playerView, RecordingCallback())

        assertEquals(0, previousParent.childCount)
        assertEquals(playerView, (contentOf(activity).getChildAt(0) as FrameLayout).getChildAt(0))
    }
}
