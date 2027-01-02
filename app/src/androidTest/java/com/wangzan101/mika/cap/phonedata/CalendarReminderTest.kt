package com.wangzan101.mika.cap.phonedata

import android.content.ContentProvider
import android.content.ContentResolver
import android.content.ContentValues
import android.content.ContextWrapper
import android.database.MatrixCursor
import android.net.Uri
import android.provider.CalendarContract.Events
import android.provider.CalendarContract.Reminders
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

/** 只接内存里的日历，不向系统申请权限。 */
class CalendarReminderTest {
    private val provider = CalendarProvider()
    private val calendar = CalendarData(object : ContextWrapper(null) {
        override fun getContentResolver() = ContentResolver.wrap(provider)
    })

    private fun save(title: String? = null, minutes: Int? = 15) = calendar.save(buildJsonObject {
        put("id", "7")
        putJsonObject("fields") {
            title?.let { put("title", it) }
            minutes?.let { put("reminder_minutes", it) }
        }
    })

    @Test fun addingOnlyAReminderIsAChange() {
        provider.rows.add(30 to Reminders.METHOD_ALERT)
        provider.rows.add(15 to Reminders.METHOD_EMAIL)
        val result = save()
        assertEquals(listOf(30 to Reminders.METHOD_ALERT, 15 to Reminders.METHOD_EMAIL, 15 to Reminders.METHOD_ALERT), provider.rows)
        assertEquals(result.toString(), JsonPrimitive(true), result["changed"])
        assertEquals(JsonPrimitive(true), result["verified"])
    }

    @Test fun existingDeviceReminderIsVerifiedWithoutAnotherInsert() {
        provider.rows.add(15 to Reminders.METHOD_DEFAULT)
        val result = save()
        assertEquals(JsonPrimitive(false), result["changed"])
        assertEquals(JsonPrimitive(true), result["verified"])
        assertEquals(1, provider.rows.size)
    }

    @Test fun changingTitleAndAddingReminderCanBeRepeated() {
        val first = save("new")
        assertEquals(JsonPrimitive(true), first["changed"])
        assertEquals(JsonPrimitive(true), first["verified"])
        val again = save("new")
        assertEquals(JsonPrimitive(false), again["changed"])
        assertEquals(JsonPrimitive(true), again["verified"])
        assertEquals(1, provider.rows.size)
    }

    @Test fun unreadableBeforeDoesNotRiskADuplicate() {
        provider.rows.add(15 to Reminders.METHOD_ALERT)
        provider.unreadableWithRows = true
        val result = save()
        assertEquals(1, provider.rows.size)
        assertEquals(JsonPrimitive(false), result["changed"])
        assertEquals(JsonPrimitive(false), result["verified"])
    }

    @Test fun changingTitleDoesNotProveTheReminderWasSaved() {
        provider.dropInsert = true
        val result = save("new")
        assertEquals(JsonPrimitive(true), result["changed"])
        assertEquals(JsonPrimitive(false), result["verified"])
        assertEquals(JsonPrimitive(true), result["state_change_unconfirmed"])
    }

    @Test fun unreadableReminderIsNotProofOfChange() {
        provider.unreadableWithRows = true
        val result = save()
        assertEquals(JsonPrimitive(false), result["changed"])
        assertEquals(JsonPrimitive(false), result["verified"])
        assertEquals(JsonPrimitive(true), result["state_change_unconfirmed"])
    }

    @Test fun titleAloneNeverQueriesReminders() {
        val result = save("new", null)
        assertEquals(JsonPrimitive(true), result["verified"])
        assertEquals(0, provider.queries)
    }

    private class CalendarProvider : ContentProvider() {
        val rows = mutableListOf<Pair<Int, Int>>()
        var title = "old"
        var queries = 0
        var dropInsert = false
        var unreadableWithRows = false

        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, order: String?): MatrixCursor? {
            val columns = requireNotNull(projection)
            val cursor = MatrixCursor(columns)
            if (uri == Reminders.CONTENT_URI) {
                queries++
                if (unreadableWithRows && rows.isNotEmpty()) return null
                assertEquals("${Reminders.EVENT_ID}=?", selection)
                assertEquals("7", args?.first())
                for ((minutes, method) in rows) cursor.addRow(columns.map { if (it == Reminders.MINUTES) minutes else method })
            } else {
                assertEquals("7", uri.lastPathSegment)
                cursor.addRow(columns.map { if (it == Events.TITLE) title else null })
            }
            return cursor
        }

        override fun insert(uri: Uri, values: ContentValues?): Uri {
            assertEquals(Reminders.CONTENT_URI, uri)
            requireNotNull(values)
            assertEquals(7L, values.getAsLong(Reminders.EVENT_ID))
            if (!dropInsert) rows.add(values.getAsInteger(Reminders.MINUTES) to values.getAsInteger(Reminders.METHOD))
            return Uri.withAppendedPath(uri, "1")
        }

        override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?): Int {
            title = requireNotNull(values).getAsString(Events.TITLE)
            return 1
        }

        override fun onCreate() = true
        override fun getType(uri: Uri): String? = null
        override fun delete(uri: Uri, selection: String?, args: Array<out String>?): Int = error("unexpected delete")
    }
}
