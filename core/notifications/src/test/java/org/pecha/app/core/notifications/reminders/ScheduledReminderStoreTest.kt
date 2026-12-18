package org.pecha.app.core.notifications.reminders

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ScheduledReminderStoreTest {
    @get:Rule val folder = TemporaryFolder()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val data = PreferenceDataStoreFactory.create(scope = scope) { File(folder.newFolder(), "r.preferences_pb") }
    private val store = ScheduledReminderStore(data)

    @After fun stop() = scope.cancel()

    @Test fun `reminders are kept by id, replaced and removed`() = runTest {
        store.put(reminder(5555, hour = 6))
        store.put(reminder(6666))
        store.put(reminder(5555, hour = 9))
        store.remove(6666)
        assertEquals(mapOf(5555 to reminder(5555, hour = 9)), store.all())
    }

    @Test fun `unreadable data reads as none`() = runTest {
        data.edit { it[stringPreferencesKey("reminders")] = "{not json" }
        assertTrue(store.all().isEmpty())
    }
}
