package com.traveldna.app.trip

import io.ktor.http.Url
import kotlin.test.*

class ActivityMapLinkTest {
    private val location = ActivityLocation("geoapify-id", "Colosseum", "Rome, Italy", 41.8902572, 12.4923841)

    @Test
    fun targetsTheSavedCoordinatesUsingTheUniversalMapsUrl() {
        val url = Url(activityMapUrl(location)!!)
        assertEquals("https", url.protocol.name)
        assertEquals("www.google.com", url.host)
        assertEquals("/maps/search/", url.encodedPath)
        assertEquals("1", url.parameters["api"])
        assertEquals("41.8902572,12.4923841", url.parameters["query"])
        assertEquals(setOf("api", "query"), url.parameters.names())
        assertNull(url.parameters["query_place_id"])
    }

    @Test
    fun preservesNegativeZeroAndBoundaryCoordinates() {
        for ((latitude, longitude) in listOf(-33.8567 to 151.2152, 0.0 to 0.0, -90.0 to -180.0, 90.0 to 180.0)) {
            val saved = location.copy(latitude = latitude, longitude = longitude)
            assertEquals("$latitude,$longitude", Url(activityMapUrl(saved)!!).parameters["query"])
        }
    }

    @Test
    fun namesAddressesAndProviderIdsCannotChangeTheDestinationOrAddUrlParameters() {
        val saved = location.copy(placeId = "geoapify-id&query_place_id=other",
            name = "Café & Museum #1", address = "https://example.com/?query=elsewhere&apiKey=secret")
        assertEquals(activityMapUrl(location), activityMapUrl(saved))
    }

    @Test
    fun missingOrInvalidLocationsDoNotLaunchAnything() {
        var launches = 0
        for (invalid in listOf(null, location.copy(latitude = Double.NaN), location.copy(longitude = Double.POSITIVE_INFINITY),
            location.copy(latitude = 90.1), location.copy(longitude = -180.1), location.copy(placeId = ""))) {
            assertNull(activityMapUrl(invalid))
            assertFalse(openActivityMap(invalid) { launches++ })
        }
        assertEquals(0, launches)
    }

    @Test
    fun launchFailureIsRecoverableAndDoesNotExposePlatformExceptionDetails() {
        assertFalse(openActivityMap(location) { throw IllegalArgumentException("Private platform details") })
        var opened: String? = null
        assertTrue(openActivityMap(location) { opened = it })
        assertEquals(activityMapUrl(location), opened)
    }
}
