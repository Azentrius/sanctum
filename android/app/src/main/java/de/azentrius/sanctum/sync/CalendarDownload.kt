// SPDX-License-Identifier: GPL-3.0-or-later
package de.azentrius.sanctum.sync

import android.provider.CalendarContract.Events
import at.bitfire.dav4jvm.ktor.DavCalendar
import at.bitfire.dav4jvm.ktor.MultiStatusItem
import at.bitfire.dav4jvm.property.caldav.CalendarData
import at.bitfire.dav4jvm.property.caldav.ScheduleTag
import at.bitfire.synctools.icalendar.CalendarUidSplitter
import at.bitfire.synctools.icalendar.ICalendarParser
import at.bitfire.synctools.mapping.calendar.AndroidEventBuilder
import at.bitfire.synctools.storage.calendar.AndroidCalendar
import at.bitfire.synctools.storage.calendar.AndroidRecurringCalendar
import at.bitfire.synctools.storage.calendar.EventsContract
import io.ktor.client.HttpClient
import io.ktor.http.Url
import kotlinx.coroutines.flow.Flow
import net.fortuna.ical4j.model.Component
import net.fortuna.ical4j.model.component.VEvent
import java.io.StringReader
import java.util.logging.Level
import at.bitfire.dav4jvm.ktor.Response as DavResponse

/**
 * Downloads the events of one calendar into its Android calendar ([CollectionDownload]). Each event is
 * stored with its exceptions through DAVx5's synctools; its file name is its sync id. An event changed
 * or deleted on the device and not uploaded yet is left alone; [CalendarUpload] takes care of it next
 * time.
 */
internal class CalendarDownload(
    http: HttpClient,
    private val calendar: AndroidCalendar,
    url: Url,
) : CollectionDownload(http, url) {

    private val recurring = AndroidRecurringCalendar(calendar)

    override fun readSyncState(): String? = calendar.readSyncState()

    override fun writeSyncState(state: String?) {
        calendar.writeSyncState(state)
    }

    override fun multiget(hrefs: List<Url>): Flow<MultiStatusItem> = DavCalendar(http, url).multiget(hrefs)

    override fun dataOf(response: DavResponse): String? = response[CalendarData::class.java]?.iCalendar

    override suspend fun store(name: String, data: String, eTag: String?, response: DavResponse, existingId: Long?): Boolean {
        // An event that cannot be read or mapped is skipped, not the whole sync; it is tried
        // again when it changes on the server.
        val event = try {
            val parsed = ICalendarParser().parse(StringReader(data))
            val byUid = CalendarUidSplitter<VEvent>().associateByUid(parsed, Component.VEVENT)
            if (byUid.size != 1) {
                logger.warning("Skipping a resource without exactly one event UID")
                return false
            }
            AndroidEventBuilder(
                calendar = calendar,
                syncId = name,
                eTag = eTag,
                scheduleTag = response[ScheduleTag::class.java]?.scheduleTag,
                flags = 0,
            ).build(byUid.values.first())
        } catch (e: Exception) {
            logger.log(Level.WARNING, "Skipping an event that could not be mapped", e)
            return false
        }
        if (existingId != null) {
            recurring.updateEventAndExceptions(existingId, event)
        } else {
            recurring.addEventAndExceptions(event)
        }
        return true
    }

    override fun delete(id: Long) {
        recurring.deleteEventAndExceptions(id)
    }

    /** The main events on the device (not their exceptions), by sync id. */
    override fun localItems(): Map<String, LocalItem> {
        val result = mutableMapOf<String, LocalItem>()
        calendar.iterateEventRows(
            arrayOf(Events._ID, Events._SYNC_ID, EventsContract.COLUMN_ETAG, Events.DIRTY, Events.DELETED),
            "${Events._SYNC_ID} IS NOT NULL AND ${Events.ORIGINAL_ID} IS NULL AND ${Events.ORIGINAL_SYNC_ID} IS NULL",
            null,
        ) { row ->
            val name = row.getAsString(Events._SYNC_ID)
            val id = row.getAsLong(Events._ID)
            if (name != null && id != null) {
                val pending = (row.getAsInteger(Events.DIRTY) ?: 0) != 0 || (row.getAsInteger(Events.DELETED) ?: 0) != 0
                result[name] = LocalItem(id, row.getAsString(EventsContract.COLUMN_ETAG), pending)
            }
        }
        return result
    }
}
