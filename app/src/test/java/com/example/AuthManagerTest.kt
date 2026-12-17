package com.example

import android.app.Activity
import android.content.ContextWrapper
import androidx.test.core.app.ApplicationProvider
import com.example.data.findActivity
import com.example.data.isPlaceholderWebClientId
import com.example.data.resolveDefaultWebClientId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AuthManagerTest {

    @Test
    fun `resolveDefaultWebClientId resolves real OAuth client id from google services`() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val clientId = resolveDefaultWebClientId(context)
        assertNotNull(clientId)
        assertFalse(isPlaceholderWebClientId(clientId!!))
    }

    @Test
    fun `isPlaceholderWebClientId detects CI placeholder client id`() {
        assertTrue(isPlaceholderWebClientId("000000000000-placeholder.apps.googleusercontent.com"))
        assertFalse(isPlaceholderWebClientId("87623792792-cni9lu8qe531m9f78l66t8inmv8gblfj.apps.googleusercontent.com"))
    }

    @Test
    fun `findActivity unwraps nested ContextWrapper to Activity`() {
        val activity = Robolectric.buildActivity(Activity::class.java).create().get()
        val wrapped = ContextWrapper(ContextWrapper(activity))
        assertEquals(activity, wrapped.findActivity())

        val appContext = ApplicationProvider.getApplicationContext<android.content.Context>()
        assertNull(appContext.findActivity())
    }
}
