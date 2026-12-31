package com.traveldna.app.offline
import com.traveldna.app.auth.SessionStorage
import com.traveldna.app.trip.Trip
import kotlinx.coroutines.test.runTest
import kotlin.time.Clock
import kotlin.test.*
class OfflineVaultTest {
    private class Storage:SessionStorage {
        var value:String?=null
        override suspend fun read()=value
        override suspend fun write(value:String) { this.value=value }
        override suspend fun clear() { value=null }
    }
    @Test fun plansAreBoundedIsolatedAndRemovedOnSignOut()=runTest {
        val storage=Storage(); val vault=OfflineVault(storage,"api")
        repeat(4) { vault.save("user",TripSnapshot(Trip("$it","Rome","2027-01-01","2027-01-02"),emptyList(),Clock.System.now().toString())) }
        assertEquals(3,vault.plans("user").size)
        assertEquals("3",vault.plans("user").first().trip.id)
        assertTrue(vault.plans("other").isEmpty())
        assertTrue(OfflineVault(storage,"different-api").plans("user").isEmpty())
        vault.activate("other"); assertTrue(vault.plans().isEmpty())
        vault.save("other",TripSnapshot(Trip("new","Paris","2027-01-01","2027-01-02"),emptyList(),Clock.System.now().toString()))
        vault.clear(); assertNull(storage.value)
    }
    @Test fun staleInvalidAndCorruptCopiesCannotBeOpened()=runTest {
        val storage=Storage(); val vault=OfflineVault(storage)
        assertFailsWith<IllegalArgumentException> { vault.save("user",TripSnapshot(Trip("id","Old","2020-01-01","2020-01-01"),emptyList(),"2020-01-01T00:00:00Z")) }
        storage.value="broken json"; assertTrue(vault.plans().isEmpty())
    }
}
