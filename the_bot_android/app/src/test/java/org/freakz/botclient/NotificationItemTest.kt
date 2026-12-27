package org.freakz.botclient

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class NotificationItemTest {
    @Test fun savedAlertWithUnknownFieldsKeepsOriginalBody() {
        val item = Json { ignoreUnknownKeys = true }.decodeFromString<NotificationItem>(
            """{"eventId":"1","username":"alice","type":"RULE_MATCH","title":"Alert",
                "body":"Original alert","occurredAt":"2026-12-27T00:00:00Z","read":false,
                "retiredField":{"text":"unused"}}"""
        )

        assertEquals("Original alert", item.body)
        assertFalse(item.read)
    }
}
