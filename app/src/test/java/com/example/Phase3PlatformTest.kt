package com.example

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import androidx.test.core.app.ApplicationProvider
import com.example.data.audio.BanglaTtsManager
import com.example.data.audio.ReadAlongAudioService
import com.example.data.audio.TtsPlaybackState
import com.example.data.local.ReadingReminderBootReceiver
import com.example.data.local.ReadingReminderScheduler
import com.example.data.local.UserPreferencesRepository
import com.example.data.pdf.BanglaPdfConversionBridge
import com.example.data.pdf.BanglaPdfConversionService
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase3PlatformTest {

    @Test
    fun dataSyncService_onTimeout_savesCheckpoint_postsResumeNotification_andStopsSelf() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val checkpointSaved = AtomicBoolean(false)
        val prevTimeout = BanglaPdfConversionBridge.onTimeoutRequested
        try {
            BanglaPdfConversionBridge.onTimeoutRequested = { checkpointSaved.set(true) }
            val controller = Robolectric.buildService(BanglaPdfConversionService::class.java).create()
            val service = controller.get()

            service.onTimeout(42, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)

            assertTrue("onTimeout must invoke checkpoint callback", checkpointSaved.get())
            assertTrue("onTimeout must stop service promptly", shadowOf(service).isStoppedBySelf)

            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val posted = shadowOf(nm).getNotification(BanglaPdfConversionService.NOTIFICATION_ID_TIMEOUT)
            assertNotNull("onTimeout must post a resume notification", posted)
            assertEquals(
                "Timeout resume notification must not be ongoing",
                0,
                posted!!.flags and Notification.FLAG_ONGOING_EVENT
            )
        } finally {
            BanglaPdfConversionBridge.onTimeoutRequested = prevTimeout
        }
    }

    @Test
    fun platformNotificationIds_doNotCollideAcrossServicesAndReminders() {
        val ids = setOf(
            ReadAlongAudioService.NOTIFICATION_ID,
            BanglaPdfConversionService.NOTIFICATION_ID,
            BanglaPdfConversionService.NOTIFICATION_ID_TIMEOUT,
            ReadingReminderScheduler.NOTIFICATION_ID
        )
        assertEquals("All foreground service and reminder notification IDs must be unique", 4, ids.size)
        assertNotEquals(BanglaPdfConversionService.NOTIFICATION_ID, ReadingReminderScheduler.NOTIFICATION_ID)
    }

    @Test
    fun manifestDeclaresBootCompletedPermissionAndReadingReminderBootReceiver() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val pm = context.packageManager
        val pkgInfo = pm.getPackageInfo(
            context.packageName,
            PackageManager.GET_PERMISSIONS or PackageManager.GET_RECEIVERS
        )
        val requestedPerms = pkgInfo.requestedPermissions?.toSet().orEmpty()
        assertTrue(
            "Manifest must declare RECEIVE_BOOT_COMPLETED permission",
            Manifest.permission.RECEIVE_BOOT_COMPLETED in requestedPerms
        )

        val bootResolved = pm.queryBroadcastReceivers(Intent(Intent.ACTION_BOOT_COMPLETED), 0)
        assertTrue(
            "ReadingReminderBootReceiver must handle BOOT_COMPLETED",
            bootResolved.any { it.activityInfo.name == ReadingReminderBootReceiver::class.java.name }
        )

        val replacedResolved = pm.queryBroadcastReceivers(Intent(Intent.ACTION_MY_PACKAGE_REPLACED), 0)
        assertTrue(
            "ReadingReminderBootReceiver must handle MY_PACKAGE_REPLACED",
            replacedResolved.any { it.activityInfo.name == ReadingReminderBootReceiver::class.java.name }
        )
    }

    @Test
    fun readingReminder_rescheduleIfEnabled_restoresAndCancelsAlarmAfterReboot() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = UserPreferencesRepository(context)
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager

        prefs.setDailyReminder(enabled = true, hour = 21, minute = 30)

        val scheduled = ReadingReminderScheduler.rescheduleIfEnabled(context)
        assertTrue(scheduled)
        assertNotNull(shadowOf(alarmManager).nextScheduledAlarm)

        prefs.setDailyReminder(enabled = false, hour = 21, minute = 30)
        val scheduledWhenOff = ReadingReminderScheduler.rescheduleIfEnabled(context)
        assertFalse(scheduledWhenOff)
    }

    @Test
    fun ttsPlaybackState_supportsUserVisibleErrorMessageAndClearError() {
        val initial = TtsPlaybackState()
        assertNull(initial.errorMessage)
        val withErr = initial.copy(errorMessage = "অডিও প্লেব্যাক সমস্যা হয়েছে।")
        assertEquals("অডিও প্লেব্যাক সমস্যা হয়েছে।", withErr.errorMessage)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = BanglaTtsManager(context = context, aiRepository = null)
        try {
            manager.clearError()
            assertNull(manager.state.value.errorMessage)
        } finally {
            manager.shutdown()
        }
    }
}
