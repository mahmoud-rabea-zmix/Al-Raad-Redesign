package com.alraad.feature.player

import android.content.Context
import android.view.ContextThemeWrapper
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ApplicationProvider
import com.alraad.feature.player.ui.audioDialogBuilder
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class AudioDialogTest {
    /**
     * The audio chooser must never offer a disable option: unlike subtitles,
     * a video needs an audio track. Media3 exposes no getter, and a player
     * without audio tracks renders the same view either way, so this checks
     * the builder's configured flag. It does not prove how the dialog renders
     * on a device.
     */
    @Test fun `audio dialog builder has no disable option`() {
        val context = ContextThemeWrapper(ApplicationProvider.getApplicationContext<Context>(), android.R.style.Theme_Material_Dialog)
        val player = ExoPlayer.Builder(context).build()
        try {
            val builder = audioDialogBuilder(context, player)
            val field = builder.javaClass.getDeclaredField("showDisableOption").apply { isAccessible = true }
            assertEquals(false, field.getBoolean(builder))
        } finally {
            player.release()
        }
    }
}
