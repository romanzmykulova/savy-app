package im.savy.app

import im.savy.app.account.siteAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SiteAddressTest {
    @Test fun whatPeopleTypeAndPaste() {
        for (typed in listOf("crm.example.com", " CRM.Example.com ", "http://crm.example.com", "https://crm.example.com/crm/team-chat/?room=4#m7", "crm.example.com.", "crm.example.com/login?redirect_to=https://evil.example/x", "crm.example.com/#https://evil.example", "crm.example.com:443"))
            assertEquals("https://crm.example.com", siteAddress(typed), typed)
        assertEquals("https://crm.example.com:8443", siteAddress("crm.example.com:8443/x"))
    }

    @Test fun whatIsNoAddress() {
        for (typed in listOf("", "crm", "crm example.com", "me@example.com", "https://crm.example.com@evil.example", "crm.example.com\\evil.example", "-a.example.com", "a..com", "example.com:0", "example.com:x", "192.168.1.1", "https://"))
            assertNull(siteAddress(typed), typed)
    }
}
