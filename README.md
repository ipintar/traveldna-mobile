# TravelDNA Mobile

## My trips visual refinement

The trip list uses rounded cover-ready cards with a local landscape illustration, compact date ranges and inclusive day counts. Photos/uploads remain a separate feature. New trip is the primary action; Refresh and explicit Load more remain secondary actions. The empty state and creation form follow the existing green/cream Material theme. Pagination, API requests and the `items(count)` Live Edit workaround are preserved; no dependencies, remote images or backend changes are added.

Verified with JDK 21: `./gradlew.bat --offline :androidApp:assembleDebug :composeApp:compileCommonMainKotlinMetadata` passed. This presentation-only change does not add behavior tests. Android visual checks (long names, one-day/cross-year trips, empty state, creating/opening a trip and pagination) remain manual. iOS compilation/device testing requires macOS/Xcode and was not run.

The broader visual pass applies shared headline typography, rounded controls and softer borders to the existing screens. Sign-in has a clearer layout; the signed-in header has a compact Account menu containing the email and Sign out. Trip details reuse the local cover artwork, with larger day chips, a selected-day caption and grouped Timeline/Map/Refresh controls. Activity cards retain their menus and show long notes through Read notes/Show less. Place suggestions use separate cards; form labels and empty states are simplified. Existing authentication, API, pagination and map behavior are unchanged. The same Android/metadata command passed after this pass; native visual and accessibility checks remain manual, including large text, narrow screens, Account/Sign out, day changes, notes expansion and activity forms.

Future city photos are not implemented. The proposed model stores a reusable city ID, image path and source/license/attribution metadata in the database, with optimized image files in object storage and the local illustration as fallback. Photo sources, storage provider, destination selection and ingestion require a separate agreed feature.

Sign-in is now required before loading trips. See [Supabase Auth setup](#supabase-auth-setup) to configure the development project and two test accounts. The backend still uses local PostgreSQL.

Android-first travel planning app built with Kotlin Multiplatform and a shared Compose UI for Android/iOS. The companion Java API is maintained separately in [traveldna-backend](https://github.com/ipintar/traveldna-backend).

## Stack

| Technology | Version |
| --- | --- |
| Kotlin / Compose Compiler / serialization plugin | 2.5.0 |
| Compose Multiplatform / Material 3 | 1.13.0 |
| AGP / Gradle Wrapper | 9.4.0 / 9.8.1 |
| Gradle JDK / JVM bytecode | 21 / 17 |
| AndroidX Activity Compose | 1.13.0 |
| Android compile / target / min SDK | 37.2 / 37 / 24 |
| Ktor | 3.6.2 |
| kotlinx.serialization | 1.13.0 |
| Coroutines | 1.11.0 |
| kotlinx-datetime | 0.8.0 |
| Supabase Kotlin Auth | 3.9.0 |
| Android core-library desugaring | 2.1.5 |
| MapLibre Compose (approved beta) | 0.22.0 |

Versions are centralized in gradle/libs.versions.toml, except for the Wrapper. Kotlin/Compose/AGP/Gradle versions follow the official compatibility matrix; datetime validates actual calendar dates. OkHttp is the Android HTTP engine, Darwin is available for future iOS integration. Sources: [KMP compatibility](https://kotlinlang.org/docs/multiplatform/multiplatform-compatibility-guide.html), [Compose compatibility](https://kotlinlang.org/docs/multiplatform/compose-compatibility-and-versioning.html), [Ktor releases](https://ktor.io/docs/releases.html), [serialization](https://github.com/Kotlin/kotlinx.serialization/releases), [Coroutines](https://github.com/Kotlin/kotlinx.coroutines/releases), [datetime](https://github.com/Kotlin/kotlinx-datetime/releases).

## Structure

```text
androidApp/     Android entry point, build configuration, debug network policy
composeApp/     Shared UI, trip API, state, validation, and common tests
iosApp/         SwiftUI wrapper and Xcode project
gradle/         Version Catalog, daemon criteria, and Wrapper
```

## Android setup

Open this repository root in Android Studio. Use the Wrapper and installed JDK 21; daemon criteria require 21, without automatic JDK download repositories. Install Android SDK Platform 37.2, Build Tools 36.0.0, Platform-Tools, and an emulator system image. A Pixel 8 x86_64 emulator with API 37 is sufficient. The ignored local.properties was copied for this machine; on fresh checkouts configure sdk.dir or ANDROID_HOME.

Start PostgreSQL and the current backend in the companion repository, then run androidApp from Android Studio or use PowerShell at this repository root:

```powershell
.\gradlew.bat :androidApp:assembleDebug
.\gradlew.bat :androidApp:installDebug
```

APK: androidApp/build/outputs/apk/debug/androidApp-debug.apk. On macOS/Linux use sh ./gradlew. Gradle, Kotlin, and Compose do not need global installations.

Debug builds default to http://10.0.2.2:8080, the emulator alias for the host loopback interface. The backend can remain bound to 127.0.0.1. Override the URL with -Ptraveldna.apiBaseUrl=https://your-server or a user Gradle property. For a USB device, use http://127.0.0.1:8080 with adb reverse tcp:8080 tcp:8080. LAN cleartext HTTP is not enabled by the current policy.

Only debug builds allow HTTP to 10.0.2.2, localhost, and 127.0.0.1. On Android 17/API 37+, allow the local network permission prompt; its permission is declared only in debug. A release build requires an explicit HTTPS URL, and has no debug HTTP or local-network exception. Sources: [emulator networking](https://developer.android.com/studio/run/emulator-networking), [local network permission](https://developer.android.com/privacy-and-security/local-network-permission).

## Trips

The app loads GET /api/trips at startup and on Refresh. New trip opens a form for a name and ISO start/end dates (YYYY-MM-DD), then sends POST /api/trips. Validation requires a name of at most 120 characters after trimming, real calendar dates, and a non-reversed range. Same-day and past trips are allowed. Saved trips use server-generated IDs, immediately appear in the list, and are loaded from PostgreSQL again after app restart.

StateFlow tracks loading, saving, existing trips, and errors without a DI framework or extra architectural layers. Requests use timeouts and propagate cancellation. Failed loads preserve an existing list; failed saves retain input. Concurrent refresh/save and duplicate submissions are blocked. POST is not automatically retried; an ambiguous response asks the user to refresh before retrying. No offline persistence, authentication, or trip editing/deleting is implemented. Dates use text fields for this initial integration.

Tap a trip to load its current details through GET /api/trips/{id}. The screen shows its name, date range, inclusive duration, and a lazy day selector; selecting a date does not make another request. Calendar days are calculated by index without allocating a list or adding database rows. A saved selection outside an updated date range falls back to the first day. Date ranges too large for the selector produce a recoverable error rather than overflowing or allocating excessive memory.

The two-screen flow retains the list, scroll position, and unfinished form while visiting details. The selected trip ID and date are saved across Android activity/process recreation; data is fetched again after recreation. Both the details Back button and Android system Back return to the list. Loading, not found, and retryable failure have distinct states; leaving details cancels pending requests. The shared flow owns the HTTP client until the flow is disposed. Destination photos and trip editing remain deferred.

### Activities and timeline

The selected day loads GET /api/trips/{id}/activities with date, zero-based page, and size=50. Activities are displayed lazily in server time/UUID order with stable IDs, timeline markers, and notes. Load more appends a page and preserves existing rows on failure; Retry repeats the failed page. Refresh resets to the first page. Switching days cancels obsolete loads and uses a separate day-scoped state, preventing another day's response from replacing the current timeline.

Add activity opens a form for a name (1–120 characters), required HH:mm local time (00:00–23:59), and optional notes (up to 1,000 characters). The form stays pinned to its selected day until Save or Cancel; draft fields survive activity recreation. Successful POST confirms the save and reloads the day's first page. A late-time entry may need Load more to become visible. There is no automatic save retry; a timeout or interrupted save retains input and asks the user to refresh/check before submitting again. Duplicate requests are blocked. Empty, loading, missing-trip and failure states remain distinct.

Activity editing/deleting, duration, conflict detection, custom ordering and offline storage are not implemented. Existing pinned versions and dependencies are unchanged.

## iOS

Targets: iosArm64 and iosSimulatorArm64, minimum iOS 15.5. On an Apple Silicon Mac with Xcode 27.0 and JDK 21, open iosApp/iosApp.xcodeproj and select scheme iosApp. For a physical device configure your own Development Team and bundle identifier. Intel simulator support is not configured.

The iOS entry point currently has no backend URL and displays sync as unavailable. iOS networking and the full Xcode build have not been verified. No signing certificates or production URL are committed. Android MVP development remains the priority.

## Tests and verification

```powershell
.\gradlew.bat :androidApp:assembleDebug :composeApp:testAndroidHostTest :composeApp:compileCommonMainKotlinMetadata
.\gradlew.bat :androidApp:processReleaseMainManifest
```

The common tests executed as Android host tests cover trip/activity validation, JSON encoding/decoding, server error handling, retries with retained state, duplicate request prevention, cancellation, single-trip retrieval, not-found handling, inclusive calendar days across year/leap-day boundaries, saved date fallback, activity pagination, day isolation, activity updates/deletion, trip editing and date conflicts, cached list updates, trip deletion and existence checks, stale-list race handling, moving activities, saved-activity review, debounced place search, stale-response rejection, location create/move/removal, external map URL validation and launch failure recovery, and ambiguous/confirmed mutation outcomes. The release manifest was checked during initial setup to exclude debug network settings.

The debug APK was tested on a Pixel 8 API 37 emulator against the actual Java backend: load an empty list, create a trip through the form, and reload that trip after force-stopping/restarting the app. Only the exact temporary test trip was removed afterward. No development data was otherwise changed. Checks from this standalone checkout are recorded in the split summary.

## Repository split

This repository preserves the mobile subtree history from the original TravelDNA monorepo and includes the verified Android/backend integration. The original monorepo and checkout remain available as a fallback. Android and iOS intentionally remain in this one mobile repository because they share Kotlin/Compose code.

Standalone checkout verification on December 15, 2026: assembleDebug, testAndroidHostTest, compileCommonMainKotlinMetadata, and processReleaseMainManifest all completed with BUILD SUCCESSFUL from this repository root; all 9 tests passed. GRADLE_USER_HOME was set only for the verification process to reuse the old checkout's ignored download cache. No project configuration depends on that cache path, and normal Gradle runs use the standard user cache. All transferred source files matched the original checkout by hash.

### Editing and deleting activities

Each timeline card has an overflow menu (⋮) with Edit and Delete. Add and Edit open a scrollable modal bottom sheet; Edit fills in the name, start time, and notes, and offers the trip days as a lazy horizontal selector. Creating an activity keeps the current day fixed. The sheet preserves its draft across recreation and blocks dismissal while saving. Delete requires confirmation. Successful changes reload the first page to restore server ordering and pagination. If a response is uncertain, refresh and check the timeline before another mutation; requests are not automatically repeated. Missing activities are distinguished from missing trips.

The shared client uses PUT and DELETE at `/api/trips/{tripId}/activities/{activityId}`. Restart the companion backend after updating it. No dependency or database migration changes are required. iOS device builds and Android Studio Live Edit still require platform/manual verification.

The trip detail header reserves a panoramic destination-photo area with a neutral placeholder; no image upload, remote image loading, or destination-photo API is implemented. The editorial title, day selector, timeline, and cards follow the approved green and warm off-white direction.

### Editing trips

The trip-detail header menu offers Edit trip. A modal bottom sheet contains the saved name and dates, reuses creation validation, and preserves entries on errors and recreation. PUT `/api/trips/{id}` returns the updated trip; the app updates the title, duration, available days, and cached My Trips row without another list request. A selected day is kept if it is still within the saved range; otherwise the first day is selected and made visible.

A 409 response explains that activities must be moved or deleted before excluding their days. Neither the app nor API automatically moves or removes activities. Uncertain responses require refreshing and reviewing the saved trip before resubmission; entries remain in the form. Restart the backend for the new PUT endpoint. There are no new dependencies or database migrations. iOS and Android Studio Live Edit need manual platform verification.

### Deleting trips

The trip-detail overflow menu offers Delete trip, with the name and a warning that all activities will be permanently deleted. Cancel sends no delete request. While deletion/checking is in progress, confirmation controls are disabled. After DELETE `/api/trips/{id}` succeeds (204), or returns 404 because the trip is already absent, the app removes the cached row and returns to My Trips. A list request already in flight cannot restore a removed row.

An interrupted or uncertain DELETE is not repeated automatically. The confirmation switches to Check trip, which GETs the single trip. A 404 completes local removal; a successful GET keeps the trip and enables another explicit confirmation. Failed checks keep retry blocked. Pending deletion review survives screen recreation. Restart the backend for the new endpoint. No new dependencies or database migrations are required.

### Moving activities

Edit activity includes a day selector limited to the trip's date range. Saving sends the chosen date through the existing activity PUT, keeps the activity ID, removes the confirmed moved row from the source day, invalidates the source paging cursor, and selects/loads the destination day in server order. The app does not fetch the source day again during a confirmed move. Same-day edits and creation keep their existing behavior. No dependencies or database migrations are added.

An uncertain or interrupted edit keeps its draft and blocks submission until Check saved activity retrieves GET `/api/trips/{tripId}/activities/{activityId}`. The form shows the saved name/date/time/notes next to the retained entries, so the user can review before another explicit save. Refreshing only the source day does not count as verifying a move; the activity may already be on another page or day. A missing activity disables saving that form, with instructions to close and refresh. After closing an uncertain edit, the screen's Refresh also checks the same activity before unlocking changes.

Manual check: restart the backend, run the Android app, create/open a trip with at least two days, edit an activity via its card menu, choose the last day and save. Verify that the last day opens with the activity sorted by time, then return to the first day and verify it is absent. Move it back and check the name, time, and notes. Canceling a changed day must leave it on the original day. Emulator interaction is left to the developer; iOS and Android Studio Live Edit have not been verified for this change.

### Activity locations and Geoapify search

Add/Edit activity offers an optional Location field. Search begins at two trimmed characters, waits 500 ms after typing stops, cancels obsolete requests, ignores older responses, and displays at most five suggestions. The UI shows the selected name and address; typing again clears the selection, and Remove location clears both selection and query. Unselected search text must be cleared or resolved to a suggestion before saving, so a typed place is not silently discarded. Search failure does not block saving an activity after clearing its optional location.

Locations store placeId/name/address/latitude/longitude and are included in activity create/update payloads, day lists, single-activity review, and moves. Selection/removal and query drafts survive recreation via saved JSON strings. The timeline shows compact linked Geoapify/OpenStreetMap attribution once below its loaded activities; search results and selected locations keep their own attribution in the editor. There is no map or GPS permission in this slice. No mobile SDK, API key, or dependency changes are required.

Configure GEOAPIFY_API_KEY only in the companion backend's existing ignored .env file, then restart it so V4 is applied. Missing configuration produces an actionable search-unavailable message while trip/activity editing remains usable. The backend enforces provider rate/daily limits; 429 and timeout responses are presented without leaking server/provider details.

Manual check: set the backend key, restart it, run Android from Android Studio, create an activity, type Colosseum, Rome, choose the correct address, and save. Verify the location on its card, reopen Edit, replace/remove it, and move the activity to another day while retaining its location. Test a rapid query change and verify results match the latest text. Also check saving without any location. Live provider calls, emulator interaction, iOS device builds, and Live Edit have not been performed for this change.

Nearby place prioritization is deferred and disabled by default. The activity editor has no nearby toggle and does not request device location. Ordinary search sends the complete input without device coordinates. Revisit provider latency, ranking, and permission behavior before enabling nearby suggestions.

### Open saved activity locations in maps

Timeline cards with a valid saved location offer Open in maps in their overflow menu, alongside Edit and Delete. The shared Compose UriHandler opens a universal Google Maps HTTPS search URL using only the saved latitude and longitude. Google Maps can handle the link when installed; otherwise it opens in a browser. Geoapify IDs are not Google place IDs and are not passed to Google. Names and addresses do not change the pinned coordinates. Missing or invalid locations have no action; a launch failure shows a retryable message on the card. Opening maps does not modify the activity or issue another backend/Geoapify request. No new dependencies, permissions, API keys, or backend changes are required.

Verified with JDK 21: `./gradlew.bat :androidApp:assembleDebug :composeApp:testAndroidHostTest :composeApp:compileCommonMainKotlinMetadata` passed, with 73 tests and no failures/errors. iOS build/device validation requires macOS and Xcode; external app launching and Live Edit remain manual checks.

Manual check: run the Android app, open an activity with a saved location, open its overflow menu, tap Open in maps, and verify the pin matches that location. Return to TravelDNA and confirm the selected trip/day and activity are retained. Also check a southern/western-hemisphere location, an activity without a location, and the browser fallback when Google Maps is unavailable. Emulator interaction is left to the developer. The developer confirmed that opening a saved location in maps works; the subsequent menu placement and compact attribution still need a visual check.

### Optional activity duration and category

Add/Edit activity includes an optional duration of 1-1440 whole minutes and an optional category selector, including No category. Timeline entries show the finish time, duration and a category badge when present. Crossing midnight is marked +1 day; the activity remains on its start date. Blank duration and No category clear saved values. Drafts are preserved during errors/recreation, and edits, moves and saved-activity review include both fields. Existing activities remain unset. No new dependencies or version changes are required.

Before manual testing, restart the backend to apply V5, then Run the Android app. Try 09:00 with 90 minutes, 23:30 with 90 minutes, and leaving duration empty. Choose/change/remove a category; reopen Edit and move the activity to another day to check retention. Invalid durations such as 0 or 1441 must not save. Android build, host tests and common metadata are checked with the existing Gradle commands on JDK 21. The developer confirmed Android manual testing; iOS remains unverified.

### Activity overlap warnings

The activity editor checks the selected date, time and valid non-empty duration after a 500 ms pause. It excludes the edited activity and ignores obsolete responses after interval changes. Warnings show up to five activity names, dates and time ranges, including +1 day where needed, plus a notice when more conflicts exist. Save anyway keeps overlapping plans possible. A failed check is explicitly shown with Retry overlap check and Save without checking; it is never presented as a conflict-free result. Clearing duration removes the preview. Name, category and notes changes do not issue another check. No new dependencies are required.

Targeted verification on JDK 21: `./gradlew.bat :androidApp:assembleDebug :composeApp:testAndroidHostTest --tests '*ActivityOverlapStateTest' --tests '*ActivityDetailsTest' :composeApp:compileCommonMainKotlinMetadata`. The full suite was not rerun for this change. iOS build/device validation requires macOS and Xcode; manual Android testing is left to the developer.

Manual check: restart the backend, Run Android, and create an activity at 09:00 lasting 90 minutes. Add another at 09:30 for 30 minutes: verify the named warning and Save anyway. Starting at the first activity's exact finish must not trigger a conflict with that activity. Also check editing without self-conflicts, moving to another day, an overnight activity overlapping the next morning, clearing duration, and changing the interval while a check is pending.

### Duplicate an activity

The activity overflow menu offers Duplicate. Choose a destination trip day, then review the prefilled activity form before saving. A saved JSON snapshot carries the existing name, time, duration, category, notes and location across the day change/recreation; it contains no activity ID. Canceling does not create data. Saving uses the existing POST endpoint on the destination day, so the original is never updated and the copy receives a new ID. The destination uses its normal day loading and uncertain-save review, with no background duplication or automatic POST retries. Overlap checks include the original when copying to the same day. No backend, schema, dependency or version changes are required.

Manual check: duplicate a fully populated activity to the same day and another day, verify the preview and overlap warning, edit the draft and save. Check that the source remains unchanged and that canceling creates nothing. Test without optional fields and recreate the app while reviewing the draft. Android UI/device checks remain with the developer; iOS still requires macOS/Xcode validation.

Verification: JDK 21, `./gradlew.bat :androidApp:assembleDebug :composeApp:testAndroidHostTest --tests '*ActivityDuplicateTest' --tests '*ActivityOverlapStateTest' :composeApp:compileCommonMainKotlinMetadata` passed (five targeted tests). The full suite was not rerun.

### Optional activity link

The activity form includes Link (optional). A saved valid link adds Open link to the existing overflow menu; it adds no card text or button. Only HTTP/HTTPS URLs up to 2048 characters are accepted. Opening uses the existing shared UriHandler, preserves the saved URL, and shows a retryable card message if launching fails. The application does not fetch link titles, thumbnails or previews. Link drafts survive recreation, are retained during edit/move/review/duplication, and can be removed by clearing the field. No new dependencies, permissions or API keys are required.

Before manual testing, restart the backend to apply V6, then Run Android. Add a link with a query and fragment, save it and use Open link. Replace it, duplicate/move the activity, and reopen Edit to confirm retention. Clear it and verify Open link disappears. Check an activity without a link and an invalid value such as a missing scheme. iOS and external-app behavior still require platform/manual validation.

Relevant JDK 21 verification: `./gradlew.bat :androidApp:assembleDebug :composeApp:testAndroidHostTest --tests '*ActivityLinkTest' --tests '*ActivityDuplicateTest' :composeApp:compileCommonMainKotlinMetadata` (five targeted tests). The full suite was not rerun.

### Faster time and duration entry

The start-time field keeps manual HH:mm entry and adds a clock action. Its 24-hour Material 3 dialog opens in digital keyboard mode and supports switching to the clock; Set time applies the selection and Cancel leaves the draft unchanged. Existing valid times initialize the picker; an empty/invalid input starts it at 09:00 without modifying the field. The duration field keeps custom whole-minute input and offers a compact dropdown with No duration and 15, 30, 45, 60, 90, 120 minute presets. Picker changes remain local until confirmed; confirmed times and duration presets reuse the existing debounced overlap check. There are no new timeline buttons, network integrations, backend changes, dependencies, or version changes.

Verification: JDK 21, `./gradlew.bat :androidApp:assembleDebug :composeApp:testAndroidHostTest --tests '*ActivityDetailsTest' --tests '*ActivityOverlapStateTest' :composeApp:compileCommonMainKotlinMetadata` passed (nine relevant existing tests). No tests were added for static picker layout, and the full suite was not rerun. Manual Android checks and iOS validation on macOS/Xcode remain pending.

Manual check: Run Android and open New/Edit/Duplicate activity. Pick midnight, noon and 23:59; switch to keyboard mode and confirm an exact minute. Cancel a changed selection and verify the old value remains. Select a duration preset, enter a custom duration, and clear it with No duration. Check end-time preview, overnight +1 day, overlap warnings, saving and reopening. The backend does not need restarting for this change.

The activity map is implemented below. Trip-name search remains deferred.

### Trip date range calendar

New trip and Edit trip share one Trip dates control instead of separate manual ISO date fields. It opens a full-screen Material 3 range calendar with optional native keyboard mode. Choose both endpoints (the same day twice for a one-day trip); Use dates applies the pair atomically, and Cancel or Back leaves the draft unchanged. Existing dates are preselected. Picker selection survives recreation through the native saved state. Calendar years 1-9999 are supported; past trips remain allowed. Date conversion uses UTC epoch days rather than the device timezone, and API values remain YYYY-MM-DD. Existing trip/activity boundary validation still applies. No backend, migration, dependency or version changes are required.

Verification: JDK 21, `./gradlew.bat :androidApp:assembleDebug :composeApp:testAndroidHostTest --tests '*TripDateRangeTest' --tests '*TripFormTest' --tests '*TripEditStateTest' :composeApp:compileCommonMainKotlinMetadata` passed (14 relevant tests). Manual Android UI and iOS checks remain with the developer.

Manual check: Run Android and use Trip dates in New trip and Edit trip. Check a multi-day range, a one-day trip, a leap day and a range crossing New Year. Cancel a changed selection, recreate the screen, save and reopen the trip. Verify that shortening dates past saved activities still shows the existing backend warning. No backend restart is needed.

### Selected-day activity map

Daily plan has a compact Plan / Map switch. Map shows saved locations for the selected trip day; activities without coordinates are excluded. Tap a marker to see the activity name, planned start/end, place and address, with Open in maps. Choose activity provides an accessible alternative and distinguishes activities sharing the same coordinates. Show all fits the loaded markers with padding and a maximum initial zoom of 15. The native map is bounded to 420 dp and exists only while its list item is composed. Changing day replaces the map; successful local mutations and Refresh invalidate marker data. Switching between Plan and Map reuses already loaded data until invalidated. Changes made by other clients require Refresh.

`ActivityMapState` uses the independent `GET /api/trips/{id}/activities/map?date=YYYY-MM-DD&page=0&size=100` projection endpoint rather than the timeline's first 50 rows. Load more locations explicitly loads another page; a partial-day label remains until all pages are loaded. At most 500 markers are retained/rendered, with an explicit limit notice for unusually large days. Requests are serialized, cancellation propagates, and retrying a failed next page preserves existing markers. Refresh removes stale markers before requesting current locations. One shared GeoJSON source and native circle/symbol layers render the markers, avoiding a Compose view per marker. No geolocation, routing, offline downloads or place-search requests are introduced.

MapLibre Compose 0.22.0 is pinned in the Version Catalog. The developer explicitly approved beta use: Android/iOS remain beta and pre-1.0 minor releases may break API compatibility; 0.22.0 introduces the experimental mln-rs renderer. Its Kotlin 2.5.0 and Compose 1.13.0 match this app; compileSdk rises to the required 37.2, with target/min SDK unchanged. The iOS app deployment floor rises to the required 15.5; Apple silicon simulator/device targets are retained. No Kotlin, Compose, AGP or JDK upgrade is required. Sources: [release](https://github.com/maplibre/maplibre-compose/releases/tag/v0.22.0), [platform requirements](https://maplibre.org/maplibre-compose/platform-setup/), [upstream version catalog](https://github.com/maplibre/maplibre-compose/blob/v0.22.0/gradle/libs.versions.toml).

The public [OpenFreeMap Liberty style](https://openfreemap.org/quick_start/) supplies online vector tiles without an API key. Built-in MapLibre logo/attribution controls remain visible, including the style's OpenFreeMap/OpenMapTiles/OpenStreetMap attribution. Geoapify attribution for saved place data remains below the map. The backend Geoapify key is never embedded in the app. The public tile service requires internet and has no app-controlled availability guarantee; style failures show Retry map. Tile/style/glyph requests go directly from MapLibre to the tile service, independently of the REST client.

Verified with JDK 21: `./gradlew.bat :androidApp:assembleDebug :composeApp:testAndroidHostTest --tests '*ActivityMapTest' --tests '*ActivitiesTest' :composeApp:compileCommonMainKotlinMetadata` passed (22 targeted tests). iOS compilation/rendering requires macOS/Xcode and remains unverified. No emulator interaction was performed.

Manual check: restart the backend, sync Gradle and Run Android. Open a day with saved locations, switch to Map, pan/zoom, tap markers, use Show all and Choose activity, and check overlapping coordinates. Switch days and back to Plan; edit/move/delete a located activity and check Map again. Verify empty days, activities without locations, Refresh after another client's edit, offline/retry behavior, and pagination/partial labels on large days. Map interaction, attribution layout and renderer behavior on real Android/iOS devices remain pending. The initial map was delivered with numbered selectable markers.

Markers are numbered 1..N in the backend's chronological startTime/id order among located activities, continuing across loaded map pages. The same number appears in Choose activity and the selected activity details. The selected marker changes color, grows, gains a thicker outline and draws above other markers; selection works both by tapping and through Choose activity. Numbers use the Liberty style's Noto Sans font. Selection changes layer filters/styles without rebuilding GeoJSON or requesting locations. Activities without locations do not consume map numbers.

Numbered-marker verification: JDK 21, `./gradlew.bat :androidApp:assembleDebug :composeApp:testAndroidHostTest --tests '*ActivityMapTest' :composeApp:compileCommonMainKotlinMetadata` (five targeted tests, including GeoJSON numbering). Device rendering and iOS checks remain manual.

### Schematic travel connections

Map connects consecutive loaded locations in the selected day with directional arrows. Activities without a location are skipped; days are never linked. Unspecified travel is gray/dashed. Walking is dotted, car is solid, bus is short-dashed/orange, boat is dashed/blue, and flight is a curved dashed/purple schematic line. Coincident coordinates have no drawable segment. The UI explicitly identifies these as schematic connections, with no road/ferry routing, distances or travel times.

Select the source marker (or Choose activity), open the selected detail card's overflow menu, and choose Travel to next activity. The dialog offers Walking, Car, Bus, Flight, Boat and Not specified (clear). Open in maps is now in the same overflow menu. The selected card summarizes the destination number/name and mode. The final loaded point offers no connection editor until its following page is loaded; the partial-day and 500-marker limit notices remain. No controls are added to timeline cards.

The map uses the source's saved targetActivityId/transportMode only when that target matches the next loaded point. A reorder, move or removed location cannot silently apply an old mode to a different destination. Choices are bound to explicit activity pairs, not marker numbers; a pair restored to adjacency retains its choice. Deleting an endpoint removes the saved choice on the backend. Connections crossing a page boundary appear after Load more locations. Save uses the idempotent connection PUT and updates the source marker metadata in place, retaining loaded pages. Saving is serialized against map loading and blocks conflicting local edits/day changes. Unconfirmed/cancelled saves require Refresh locations before another connection edit; there is no automatic write retry.

`ActivityConnections.kt` builds bounded Mercator-based line and arrow GeoJSON on Dispatchers.Default; antimeridian connections use the nearest world copy and polar inputs are clamped for projection. Flight curves and arrow orientation are schematic rather than a flight path or geodesic calculation. Native line layers share one connection source behind the existing markers; no Compose view per segment, new dependency, permission, API key or version change is introduced.

Verified with JDK 21: `./gradlew.bat :androidApp:assembleDebug :composeApp:testAndroidHostTest --tests '*ActivityConnectionsTest' --tests '*ActivityMapTest' :composeApp:compileCommonMainKotlinMetadata` passed (ten targeted tests). Geometry/order/pair binding, antimeridian/polar inputs, page boundaries, save/clear, failed saves, cancellation and refresh are covered. Android visual checks and iOS compilation/device testing remain manual. The full suite was not rerun.

Manual check: restart the backend to apply V7, then Run Android. Add at least three located activities on one day, open Map, choose the first marker, open its overflow menu and choose Travel to next activity. Save each mode and check the line/arrow styling and persistence after reopening. Clear with Not specified. Insert or move an activity between the pair and confirm the old mode does not transfer to the new destination; remove a location or delete an endpoint and Refresh. Check the last point, an unlocated activity, identical coordinates, another day, and failed network save followed by Refresh locations. This enhancement is delivered together with incoming travel in activity forms below. After manual review, prioritize core MVP features rather than further map polish.

### Incoming travel in New/Edit activity

After selecting a location and a valid time, the form checks the previous located activity in the selected day. When one exists it shows From [previous] → [draft] and a compact Travel from previous dropdown with the five existing modes and Not specified. No previous location means no field. Editing displays a saved mode only for the matching incoming pair. An untouched field preserves existing connections; selecting Not specified explicitly clears the source choice. New/duplicate drafts do not inherit another activity's incoming travel. Unsaved choices are retained across recreation and reused only for the same source/day. Moving/changing time fetches current context and never carries a choice to another predecessor.

`ActivityPredecessorState` debounces checks by 400 ms and cancels/discards obsolete results. The backend preview finds one previous location through indexed queries rather than loading the full day or using incomplete timeline/map pages. Saves wait for the current preview; a failed check allows saving without changing travel. Activity and an explicitly selected incomingConnection are sent in one POST/PUT and saved atomically, with no second connection write. A definitive 409 retains the form and refreshes previous-activity context rather than reporting an uncertain successful write. Existing timeout/interruption review remains in place for ambiguous write outcomes.

For new activities at the exact same start time as another located activity, incoming travel is intentionally unavailable until a different minute is selected or the activity is saved and edited/connected through Map. The form explains this because the new UUID tie-breaker is not known yet. Existing activities use their UUID to resolve tied times. No extra map polish, dependency, permission, API key or version change is included.

JDK 21 verification passed: `./gradlew.bat :androidApp:assembleDebug :composeApp:testAndroidHostTest --tests '*ActivityPredecessorTest' --tests '*ActivityConnectionsTest' --tests '*ActivitiesTest' --tests '*ActivityMoveStateTest' --tests '*ActivityDuplicateTest' :composeApp:compileCommonMainKotlinMetadata` (36 targeted tests). The full suite was not rerun. Android form/rendering and iOS compilation/device checks remain manual.

Manual check: restart the updated backend (V7 if not yet applied), then Run Android. Create an 08:00 located activity and another at 09:00; select a location for the latter and choose Travel from previous → Bus before saving. Confirm the mode on Map and after reopening Edit. Change it, clear with Not specified, and save a notes-only edit without changing it. Move/change time and confirm the predecessor label updates. Check a first activity, no location, equal-time new activity, duplication, cancellation, and a concurrent inserted predecessor. No additional map changes are planned after this enhancement; prioritize core MVP features next.

## Supabase Auth setup

Accounts support email/password sign-in, registration with email confirmation, password recovery, persistent session restoration/automatic refresh and device sign-out. Profiles, groups and realtime remain separate steps. The Java backend and local PostgreSQL remain the data API/database; no cloud database migration or Render deployment is performed.

### Registration, confirmation and password recovery

Sign in offers Create an account and Forgot password. Registration validates the email, an 8–128 character password and matching confirmation; Supabase enforces the project's additional password rules. Confirmation opens the app and returns to Sign in with a success message. Recovery sends a neutral account-existence message, opens a new-password form through the email link, and returns to Sign in after updating the password. Rejected backend sessions now display a sign-in message rather than silently dropping the user at the login form.

The existing Supabase Auth SDK 3.9.0 is retained with its standard PKCE flow. Add these **exact** Redirect URLs under Authentication > URL Configuration:

```text
traveldna://auth/signup
traveldna://auth/recovery
```

Under Authentication > Sign In / Providers, allow new users to sign up, keep Email/password enabled, keep Confirm email enabled, and keep anonymous sign-ins disabled. Set the minimum password length to at least eight characters; stronger server rules are allowed. Keep the standard Confirm sign up and Reset password email templates using `{{ .ConfirmationURL }}`. No template edits, custom website, Site URL workaround or new API keys are required for these flows.

Email delivery is a separate Supabase project setting. The built-in service only sends to organization team-member addresses and imposes low send limits. For signups/recovery to other addresses, configure a custom SMTP provider under Authentication > Emails / SMTP Settings: sender email/name, host, port, username and password from that provider. Keep SMTP credentials only in Supabase; the app/backend do not need them. Do not invite app testers into the Supabase organization simply to bypass email delivery restrictions. Sources: [SMTP restrictions](https://supabase.com/docs/guides/auth/auth-smtp), [password flows](https://supabase.com/docs/guides/auth/passwords), [mobile callbacks and PKCE](https://supabase.com/docs/reference/kotlin/initializing).

The session manager stores pending email purpose/address and the SDK-generated PKCE verifier in the existing project-scoped encrypted Android Keystore/Keychain storage. Legacy stored sessions remain readable. Only the matching pending purpose and exact callback route can exchange a code; fragments carrying implicit-flow tokens are not imported. Pending flows expire locally after one hour. Open the latest email on the same app installation that requested it; a new request replaces the previous verifier. A password-recovery session stays in memory, cannot supply a trips API token, and is never persisted as a normal signed-in session. Process death during password editing requires a new recovery email. A callback cannot replace an already signed-in account. Passwords and callback URLs are not logged or saved in instance state; Android removes the delivered URL from its Intent.

Android handles both cold launches and onNewIntent callbacks. The iOS wrapper registers the same URL scheme and forwards SwiftUI onOpenURL events, including a bounded pending callback for cold launch. iOS compilation/native callback behavior requires macOS/Xcode and remains unverified. No Java API, database migration, backend restart, new dependency or version change is required. Full Run/reinstall of the updated Android build is needed for the manifest change; do not clear app data between requesting and opening an email.

Verification with JDK 21: `./gradlew.bat --offline :androidApp:assembleDebug :composeApp:testAndroidHostTest --tests '*AuthTest' --tests '*AccountFlowTest' :composeApp:compileCommonMainKotlinMetadata` passed (10 targeted tests). Coverage includes legacy-session compatibility, persisted PKCE after restart, signup confirmation, wrong-purpose/replayed/invalid callbacks, memory-only recovery, password validation/update, existing-account protection, rejected-session feedback, rate-limit errors and the previous session/owner-bound API checks. No emulator interaction or real email delivery was performed.

Manual check: Run Android, create an account with an email authorized for the project's mail provider, open its confirmation email on the same emulator/device, then sign in and create a private trip. Sign out, request Forgot password, open the latest reset email in that same installation, choose matching new passwords, and verify that the old password fails and the new one succeeds. Repeat a confirmation after closing/reopening the app; check invalid/expired/repeated links, mismatched passwords, failed mail delivery and another existing account. Clicking a link on Windows does not automatically open the Android emulator: open webmail inside the emulator to click the original email link. Do not paste email links or credentials into chat. Native email/browser handoff and real Supabase delivery remain pending developer validation.

1. Follow the backend README to create a development Supabase project, enable Email/password sign-in, keep anonymous sign-ins disabled, and use an active asymmetric signing key (ES256/RS256). Create two confirmed test accounts under Authentication > Users. Do not send passwords, secret keys or tokens in chat.
2. Obtain the project HTTPS URL and its **publishable** `sb_publishable_...` key from the project's Connect/API Keys settings. Do not use a secret/service-role key, JWT signing secret or database password in the app. Add these entries to your local **user** Gradle properties (`%USERPROFILE%\.gradle\gradle.properties`), preserving existing settings:

```properties
traveldna.supabaseUrl=https://YOUR-PROJECT.supabase.co
traveldna.supabasePublishableKey=sb_publishable_YOUR-KEY
```

3. Configure the backend's ignored `.env` with the same `SUPABASE_URL`, preserving its database/Geoapify settings, then restart it normally for V8. Gradle Sync and a full Android Run are required for new BuildConfig values/dependencies. Missing mobile configuration shows a setup message; there is no unauthenticated trips fallback.
4. Sign in as account A, create a trip, sign out, then sign in as account B. B must see only B's trips. Reopen/restart to verify session restoration. Wrong credentials and offline failures keep the sign-in form recoverable.

Existing local trips are preserved but unassigned/invisible after V8. To adopt them, copy your chosen test account's UUID from Supabase Users and run the explicit local ownership UPDATE in the backend README. This was not executed automatically. New trips receive their owner on the server, never from mobile request fields.

Supabase Auth 3.9.0 is a stable pinned release compatible with the existing Kotlin 2.5.0/Ktor 3.6.2/coroutines 1.11.0 stack. Only auth-kt is added. Core-library desugaring 2.1.5 keeps Android minSdk 24 as required by the SDK's Java-time usage. Kotlin, Compose, AGP, target/compile SDK and JDK versions are unchanged. Sources: [SDK release](https://github.com/supabase-community/supabase-kt/releases/tag/3.9.0), [installation/Android requirements](https://supabase.com/docs/reference/kotlin/installing), [publishable key guidance](https://supabase.com/docs/guides/getting-started/api-keys).

`AuthState` uses the SDK's session flow/refresh behavior with logging disabled and bounded requests. It exposes only UI identity/status; an ApiSession bound to that user and login generation supplies a fresh token for each backend request. A rejected token clears only its matching current session; late responses from another user/generation cannot sign out a new account. Backend writes are never automatically retried after 401. API redirects are disabled, and only the Java API client receives Bearer headers; tile providers, links and Geoapify URLs do not receive them.

Session serialization is behind the SDK SessionManager interface. Android stores authenticated AES-GCM ciphertext in noBackupFilesDir using a non-exportable Android Keystore key; iOS uses device-only Keychain generic-password items. Storage is scoped to the Supabase project. There is no plaintext preferences fallback. Password input uses a non-saveable secure text state and is cleared on submission; passwords are not stored. Corrupt Android credentials are discarded; corrupt session JSON is cleared. Logout immediately removes private UI, blocks later credential writes, clears persisted credentials even on network failure, and invalidates old API scopes. Token refresh keeps the current trip UI while valid; session failure/sign-out/account switch disposes user-scoped API clients, pending work, trip lists and forms. A signed access JWT can remain valid until expiry on the server after logout; offline logout cannot guarantee remote refresh-token revocation.

The trips API now returns an owner-filtered page (size 20, server max 100). Load more trips explicitly appends a page with ID deduplication. No unbounded full-list request is sent on sign-in. Existing trip/activity mutations and selected-day paging remain in place.

Android retains the authentication controller in an Activity ViewModel across configuration changes. Session persistence still handles process restarts; disposing a controller does not delete the saved session.

Verified with JDK 21: `./gradlew.bat --offline :androidApp:assembleDebug :composeApp:testAndroidHostTest --tests '*AuthTest' --tests '*TripsApiTest' --tests '*TripDeleteStateTest' --tests '*TripEditStateTest' :composeApp:compileCommonMainKotlinMetadata` passed (26 targeted tests). Coverage includes stored-session restoration, offline logout, late responses after account switching, Bearer headers without write retries, and paginated trip loading. Native secure-storage behavior and real Supabase authentication require device testing.

For iOS, the wrapper reads the `TRAVELDNA_API_BASE_URL`, `SUPABASE_URL` and `SUPABASE_PUBLISHABLE_KEY` user-defined Xcode build settings through Info.plist. Set the API base URL to HTTPS. The Keychain implementation and SDK linking require macOS/Xcode compilation and device testing; neither was available on Windows. The Android emulator is left to the developer. Real Supabase login/refresh/sign-out remain unverified until the development project is configured.

## Duplicate a trip

Open a trip's overflow menu and choose Duplicate trip. The bottom sheet suggests a copy name, lets the user choose a new start through the calendar, and previews the derived end while preserving the original duration. The API copies the complete latest saved itinerary independently of loaded timeline/map pages. Success opens the new trip and refreshes the trip list; selected-day state resets for the new trip. The original remains unchanged.

TripDetailsState serializes duplication against edit/delete with its existing mutex. It accepts a new trip ID only, retains the original details state until navigation, allows correcting a definitive 400, and shows Not found for a missing source. Cancellation, malformed success or an uncertain server/network response requires checking My trips rather than resubmitting. Pending submission state survives recreation and the sheet blocks dismissing while saving. The request is never automatically retried. After an uncertain response, use Check My trips and Refresh/page through the list before choosing to create another copy.

No dependency/version changes are included. Restart the updated backend, then Run Android. Manual check: choose a trip with activities on multiple days, locations, a duration/category/link/notes and saved travel choices; duplicate with a new name/start; verify the new end/date offsets and map connections; edit/delete part of the copy and confirm the original is intact. Check a single-day/empty trip and invalid date overflow. Native rendering, navigation, recreation and iOS compilation/device checks remain manual; no emulator control was performed.

Verified with JDK 21: `./gradlew.bat --offline :androidApp:assembleDebug :composeApp:testAndroidHostTest --tests '*TripDuplicateStateTest' --tests '*TripEditStateTest' --tests '*TripDeleteStateTest' :composeApp:compileCommonMainKotlinMetadata` passed (22 targeted tests). Coverage includes leap/cross-year preview, invalid input, the POST contract, new identity without replacing the original, validation/not-found handling, unknown outcome, shared write serialization and cancellation. The full suite was not rerun. No commit/push was performed.

## Read-only trip groups

My trips and Shared with me use separate paginated state and owner/viewer API access metadata. Open an owned trip's overflow menu > Trip group > Create new group code > Copy code. One reusable code admits multiple accounts and expires after seven days. It stays only in memory; copying occurs only on explicit user action. A new code replaces the previous code, retains active members and permits previously removed members to rejoin with the new code. Android marks the native clipboard entry sensitive; iOS uses UIPasteboard. Raw codes are not saved in instance state or included in model string output.

On another account, choose Shared with me > Join a trip, paste the complete code, enter a public group name (1–80 characters) and confirm. Success opens the trip. Names are visible to group members; private account emails are not shared. New members start as readers. The access label shows Read only or Editor. Editors may edit trip name/dates and activities/connections; duplication, whole-trip deletion, invitation codes and member administration remain owner-only. Existing map gestures, markers, Open in maps and activity links remain usable. Viewer Refresh reloads trip metadata and the daily plan; a missing/revoked response removes loaded details. Returning to the shared list refreshes membership visibility. Owned/shared tabs cannot interrupt a pending trip creation.

Trip group shows the owner and a roster with Previous / Next controls. Only one 20-person page is retained in memory; the list has a bounded viewport and uses the count overload for Live Edit compatibility. Refresh members reloads the first page. Owners can remove a viewer after confirmation; removed accounts cannot rejoin with the current code. Viewer details provide a Group button, where members can change their own public name or leave after confirmation. Self metadata is independent of roster pagination. Leaving returns to the shared list; voluntary leavers can rejoin with a valid code. The owner cannot leave.

Owner Trip group > Stop sharing confirms removal of all memberships and the current code. Code creation, joining and group actions are serialized without automatic write retries. An uncertain join can be retried idempotently while the code remains current; it does not overwrite the existing name. Failed replacement clears the old displayed code. The backend enforces all permissions independently of UI controls. Independent cross-trip groups, editable member roles and email/deep-link invitations remain deferred. Foreground realtime plan updates are described below.

Restart the backend, then Run Android. The unpublished backend migrations were consolidated into V9__create_trip_groups.sql; the local development database was aligned without resetting trip/activity data. Fresh databases apply V9 normally; other development databases with the superseded scripts need explicit alignment first (see backend README). No new libraries, version changes or Supabase settings are needed. Manual check with accounts A/B/C: A creates one code; B and C join with that same code and see the trip under Shared with me. Check the roster and B's name change. Remove B: B loses access on Refresh and cannot reuse that code; C retains access. Create a fresh code: B can join again, while the previous code stops working. C leaves and can rejoin voluntarily. Stop sharing removes all viewers and invalidates the code. Confirm viewer edit restrictions, pagination, cancellation/rotation, copy/paste and account switching. Native UI/clipboard and iOS compilation/device behavior require manual validation; no emulator control was performed.

JDK 21 verification passed: `./gradlew.bat --offline :androidApp:assembleDebug :composeApp:testAndroidHostTest --tests '*TripGroupTest' --tests '*TripSharingTest' --tests '*TripEditStateTest' --tests '*TripDeleteStateTest' --tests '*TripDuplicateStateTest' --tests '*ActivityMapTest' --tests '*AuthTest' :composeApp:compileCommonMainKotlinMetadata` (43 targeted tests). Tests cover bounded roster pagination, off-page self metadata, name validation, removal/reload and failures, leave after revocation, role guards, joining with a public name, existing write behavior, maps and sessions. No commit/push was performed.

## Live group plan refresh

Trip details subscribe to `/api/trips/{id}/events` while the host lifecycle is STARTED. Leaving details, signing out or backgrounding cancels the plan subscription; returning starts a fresh authorized REST read and WebSocket subscription. A shared plan connection per open trip serves metadata, selected-day activities, visible map and an open member roster. The separate signed-in inbox socket is described below. Maps for other days remain unloaded until selected. Refresh stays available when live delivery is reconnecting.

TripsApi uses a separate timeout configuration for its live HTTP client, converts HTTP/HTTPS to ws/wss and sends the current Supabase token only in Authorization. The upgrade is limited to 15 seconds and missing server traffic to 65 seconds. Received notification payloads larger than 1 KiB are rejected before parsing. Do not configure WebSockets.maxFrameSize: Android's OkHttp engine rejects nondefault values at connection time, preventing any live subscription. The application size check happens after receipt and is not an engine-level allocation limit. Application ping frames receive pong replies, including with OkHttp (whose native ping configuration differs from other Ktor engines). Token expiry closes the server connection; the next attempt reads the current token. The authorized REST retry handles rejected sessions and revoked/deleted trips.

TripLiveUpdates coalesces bursts in a single-slot channel with a 300 ms refresh window. Events during a REST read remain pending for another read. Failed/closed connections trigger an access recheck and exponential reconnection from one to 30 seconds with jitter. There is no background polling or automatic write retry. A transient REST failure preserves the last readable plan; subsequent signals/reconnects and manual Refresh can recover it. The authoritative GET runs outside the write mutex and discards a response superseded by a local operation. Live activity refresh waits for an open activity editor, pending-save review and map writes to finish, preserving drafts. It invalidates visible map data using the existing map revision mechanism. Updated trip dates clamp the selected day to the valid range. Revocation/deletion clears details through the existing unavailable state.

Dependencies: add official ktor-client-websockets at existing Ktor 3.6.2 and explicitly declare lifecycle-runtime-compose 2.11.0 (already present transitively) for shared Android/iOS lifecycle handling. Other versions remain unchanged. See [Ktor WebSockets](https://ktor.io/docs/client-websockets.html) and [Compose Multiplatform lifecycle](https://kotlinlang.org/docs/multiplatform/compose-lifecycle.html). No Supabase Realtime configuration or new permission is needed. The backend must include the single-instance socket implementation; restart it normally, then Run Android. Manual testing requires two simultaneous authenticated clients in the same group. Verify owner edits appear on the member's selected day/map, changed dates remain valid, removal revokes access, and background/network interruption recovers. No emulator control or iOS build/device validation was performed on Windows. Chat, push notifications, event replay and multi-instance delivery remain outside this scope.

JDK 21 verification passed: `./gradlew.bat --offline :androidApp:assembleDebug :composeApp:testAndroidHostTest --tests '*TripLiveUpdatesTest' --tests '*TripGroupTest' --tests '*TripSharingTest' --tests '*TripEditStateTest' --tests '*ActivityMapTest' :composeApp:compileCommonMainKotlinMetadata` (30 tests, zero failures/errors). New behavior tests cover burst conflation, events during reads, reconnect/backoff/cancellation, foreground restart, stale read versus local save, metadata revision and revoked-trip clearing. After adding a handshake deadline, Android/shared builds and the five TripLiveUpdatesTest cases passed again using the same command with only `--tests '*TripLiveUpdatesTest'`. Final UI-effect changes are checked with `./gradlew.bat --offline :androidApp:assembleDebug :composeApp:compileCommonMainKotlinMetadata`. The full suite and native/manual UI behavior were not tested. No commit/push is performed.

Android transport regression: the initial two-emulator manual check showed reconnecting status and approximately ten-second delayed updates. TripSocketTransportTest reproduced the unsupported maxFrameSize exception using the real Android OkHttp engine and a local RFC 6455 fixture. After removing that setting, `./gradlew.bat --offline :androidApp:assembleDebug :composeApp:testAndroidHostTest --tests '*TripSocketTransportTest' --tests '*TripLiveUpdatesTest' :composeApp:compileCommonMainKotlinMetadata` passed (six tests). The transport test verifies prompt connection callbacks and additional changes delivered over one persistent connection. Reinstall via Run on both emulators before repeating the manual check; the backend does not need restarting for this fix. Dependencies and versions are unchanged.

## Bell, notification inbox and profile avatar

The signed-in header has a bell with an unread badge (99+ when capped visually) and a circular avatar using the email initial. The avatar opens the existing private email/Sign out menu; no profile-photo service is introduced. The bell opens a bounded dropdown with exact change descriptions, trip names, UTC timestamps, read styling, per-item X and page navigation. Only one 20-item page is retained. Its at-most-20 keyed rows use a regular Column and DropdownMenu's built-in scrolling. Do not nest LazyColumn here: the menu requests intrinsic height as well as width, which lazy layouts do not support; a fixed width alone does not prevent the crash. Plan/group lazy lists retain their separate count-overload Live Edit workaround.

AccountScreen owns one shared TripsApi for the header/inbox and trip screens. API clients and both socket subscriptions are disposed on sign-out/account generation changes. The /api/notifications/live/events channel runs only while signed in and the app lifecycle is STARTED, including while the trip list is open. It uses the same real-engine-tested bearer-header transport and bounded reconnect/conflation policy as plan updates. For inbox data, closed dropdowns fetch only the unread count; open dropdowns refresh the inbox page. The same invalidation also refreshes the first page of the currently visible owned/shared trip list so renamed trips and changed dates update without opening details. Hidden lists wait until shown; no per-card requests are issued. List invalidations are conflated and collected serially, and refreshLive waits for a current load/save instead of silently dropping the refresh. List reads do not depend on the loading flag as a cancellation key, and existing create-form state is retained. Reconnect/foreground return always rechecks server state. There is no system notification permission, background delivery or push provider.

Opening an item first PUTs its read state, keeps the item in the inbox and navigates only on success. The server returns a fresh trip/day/activity destination, so later moves/deletion do not use stale routing data. An existing activity opens a compact read-only detail dialog above its daily plan, fetched directly by ID rather than loading every activity page; View daily plan closes it. Deleted activities open the trip/day without a dialog. Unavailable/revoked notifications cannot navigate; the count is rechecked and Refresh can reload the inbox. X dismisses only the current user's receipt and reloads the first page to avoid offset skips. Failed/uncertain writes are not retried automatically. Inbox interactions and live reads are serialized; repeated opens cannot decrement the unread count twice.

Restart the backend for V10__create_notifications.sql, then Run Android on both clients. No new dependencies, versions, Supabase settings or device permissions are required. Owner changes should produce a badge on the member's trip list and exact dropdown descriptions. Verify that opening marks read but preserves the item, X affects only that member, and items/read state survive app restarts. Test activity move/deletion after the notification, account switching, network/foreground recovery and removal from the group. The owner does not receive their own changes; earlier edits are not backfilled. iOS compilation/device and visual UI behavior remain unverified on Windows; manual testing is left to the developer. No emulator control or commit/push was performed.

JDK 21 verification commands: `./gradlew.bat --offline :androidApp:assembleDebug :composeApp:testAndroidHostTest --tests '*NotificationsStateTest' --tests '*TripSocketTransportTest' --tests '*TripLiveUpdatesTest' --tests '*TripGroupTest' --tests '*AuthTest' :composeApp:compileCommonMainKotlinMetadata` (22 targeted tests), followed by `./gradlew.bat --offline :androidApp:assembleDebug :composeApp:testAndroidHostTest --tests '*NotificationsStateTest' --tests '*TripSocketTransportTest' :composeApp:compileCommonMainKotlinMetadata` after the final route/dropdown changes (eight tests). The real Android engine fixture checks both persistent trip and inbox connections and bearer headers. Behavior tests cover count-only reads, bounded paging, read/navigation targets, per-item dismissal, revocation, uncertain writes, stale clicks and serialized live count updates. The full suite was not rerun.

Follow-up manual validation exposed a stale shared-trip card and a bell-open crash. Read-only AndroidRuntime crash logs confirmed an intrinsic-height request reaching LazyColumn; the dropdown now uses bounded regular rows. Account invalidation now refreshes visible list data as described above. JDK 21 verification passed: `./gradlew.bat --offline :androidApp:assembleDebug :composeApp:testAndroidHostTest --tests '*TripsLiveRefreshTest' --tests '*NotificationsStateTest' --tests '*TripLiveUpdatesTest' --tests '*TripSharingTest' :composeApp:compileCommonMainKotlinMetadata` (21 tests, zero failures/errors). New tests cover renamed/date-changed shared cards, burst conflation and pending refresh during an existing read or creation. The popup fix still needs manual visual/device confirmation; no emulator screen interactions were performed. Run on both emulators before repeating these checks. This mobile-only fix requires no backend restart, migration or dependency/version change. No commit/push was performed.

### Unread and all notifications

The bell defaults to Unread. All includes both read and unread notifications until dismissed or removed by backend retention. Opening an unread item removes it from Unread and opens its current destination; All keeps the read item. Filter changes return to page zero, and refresh/pagination preserve the selected filter. Only one server-filtered page of 20 items is retained. Restart the backend and rebuild/run Android before manual testing.

Verified with JDK 21: `./gradlew.bat --offline :androidApp:assembleDebug :composeApp:testAndroidHostTest --tests "*NotificationsStateTest" :composeApp:compileCommonMainKotlinMetadata` (8 tests passed). iOS was not verified on Windows.

### Owner, editor and reader roles

In Trip group, the owner uses the menu beside a member to choose Editor or Read only, or remove the member. Ownership is fixed and is not assignable in this menu. Roles are displayed beside names and on shared trip cards. Editors can change trip name/dates, activities, locations and travel connections; they can also change their public name or leave. Only the owner can duplicate/delete the whole trip or manage access. Rejoining an existing group preserves Editor access.

Role changes refresh via existing live updates. Downgrading removes editing controls, including open editors; the backend independently rejects writes after a downgrade. One current roster page is retained. Failed role changes keep the last confirmed roster and ask for refresh instead of automatically retrying. Restart the backend (V12 migration) and rebuild/run Android before manual testing. iOS requires macOS and was not verified here.

JDK 21 verification: `./gradlew.bat --offline :androidApp:assembleDebug :composeApp:testAndroidHostTest --tests "*TripGroupTest" --tests "*TripSharingTest" --tests "*TripLiveUpdatesTest" --tests "*TripsLiveRefreshTest" --tests "*TripDetailsTest" :composeApp:compileCommonMainKotlinMetadata` passed. The matching group/sharing/live test classes ran 23 tests; the TripDetailsTest pattern matched no class. Editor metadata editing and live downgrade are covered in TripSharingTest.

### Trip checklist

Open Trip options → Checklist on any readable trip. Owners/editors can add, rename, check/uncheck and delete items; readers see the same shared list without write controls. The checklist is separate from the daily plan and has no categories or assignees. Newest items appear first, with Previous/Next pagination and one page of 20 retained in memory. Creation returns to the first page. Item actions live in a menu; deletion asks for confirmation.

Existing trip WebSocket invalidations refresh an open checklist. Reads and writes are serialized; a rename sends text only and checking sends an explicit desired boolean, never a toggle command or full stale object. Uncertain/cancelled writes keep confirmed state and require manual Refresh before another mutation; no write retries or optimistic check marks. Revoked read access clears the loaded list. Role changes recreate the store with current permissions and hide editing controls.

Restart backend for V12/V13 and rebuild/run mobile when ready. Role and checklist manual testing are both pending and intentionally deferred; no emulator interaction was performed. No dependencies or versions changed. iOS remains unverified on Windows.

JDK 21 verification: `./gradlew.bat --offline :androidApp:assembleDebug :composeApp:testAndroidHostTest --tests "*ChecklistStateTest" --tests "*TripSharingTest" --tests "*TripGroupTest" :composeApp:compileCommonMainKotlinMetadata` passed (21 tests: 6 checklist, 8 sharing, 7 group).

### Expenses

Trip options → Expenses opens paginated costs and whole-trip/category totals. One ISO currency per trip (EUR initially); change it while no expenses exist. No conversion or splitting. Positive amounts support the currency's fractional precision with exact decimal-string transport; comma input is accepted without floating-point arithmetic. Owners/editors can add/edit/delete; readers view. Live refresh and uncertain-write review follow the checklist pattern. Copies retain currency but start empty. No dependency changes.
Verification: JDK21 `./gradlew.bat --offline :androidApp:assembleDebug :composeApp:testAndroidHostTest --tests "*ExpensesStateTest" :composeApp:compileCommonMainKotlinMetadata` passed (2 tests). Manual testing pending. Expense UI currency is frozen while a form is open and blocks saving if the trip currency changes underneath it.

### Saved offline itinerary
Trip options → Save offline downloads an explicit read-only plan snapshot. Profile/sign-in/restoring-session screens expose Saved offline plans, so a failed session renewal does not block locally saved copies. No offline writes or automatic synchronization. Maps, attachments, checklist and expenses require a connection.
Retain at most 3 trip snapshots and 4 MiB of serialized data per backend/auth scope, capped at 500 activities each. Saved copies expire after 7 days and are pruned on access. Another authenticated account cannot read previous copies; account activation discards another user's cache, and explicit sign-out clears copies before ending the session. Offline access on the same unlocked device remains possible during expired-session renewal, deliberately using the last saved account's local snapshots. Remote revocation cannot recall downloaded copies while offline; this is shown as an outdated read-only snapshot, not current authorization. Android reuses scoped Android Keystore encryption in no-backup files; iOS uses protected Application Support files excluded from backup (not verified on Windows).
Verification: JDK21 `./gradlew.bat --offline :androidApp:assembleDebug :composeApp:testAndroidHostTest --tests "*OfflineVaultTest" --tests "*AuthTest" :composeApp:compileCommonMainKotlinMetadata` passed (6 tests). Manual testing pending.

### PDF itinerary export
Trip options → Export PDF downloads the same authorized bounded snapshot and opens the native print preview; choose Save as PDF on Android. Saved offline plans can export without a connection. Unicode text is rendered by the OS, no bundled font or PDF library. HTML generation runs off the UI thread, escapes all user fields, embeds no external resources and disables scripts/network/file access in Android WebView. Android retains/destroys the WebView for the print job lifecycle. iOS uses UIMarkupTextPrintFormatter/UIPrintInteractionController; Xcode/device verification is still required. Output contains itinerary metadata and activities/notes/locations, not files, maps or expenses.
References: [Android HTML printing](https://developer.android.com/training/printing/html-docs), [Apple print formatter](https://developer.apple.com/documentation/uikit/uimarkuptextprintformatter).

Android emulator QA follow-up (2026-12-31): pass the native WebView print adapter directly; wrapping it caused Save as PDF to stall after preview. The WebView is retained until the export screen is disposed or another export starts, superseding the lifecycle description above. Successfully saved a 43,858-byte PDF and reopened it in the native viewer with the complete synthetic itinerary visible.

Two-device QA also verified live role promotion/demotion, read-only controls, checklist add/check/rename/delete, exact expense totals/edit/delete and currency lock, activity time/duration/category/place/notes/link entry, PDF/PNG upload/open/delete, reader downloads, oversized and invalid-signature rejection, notification open/read/All/dismiss, offline reading after process restart with both networks disabled, map rendering, duplication and deletion of the synthetic copy. Duplicates reset checklist completion, retain currency and exclude expenses/files. Existing trips were untouched; network settings were restored.

Cleared a stale picker error when choosing another attachment. Two initial picker returns navigated to the trip list without uploading; this did not reproduce after rebuilding, and the root cause remains unconfirmed. This is not a complete regression or load test. iOS, physical-device behavior, large multi-page PDFs, account credential flows and exhaustive offline account/expiry boundaries remain unverified in this QA session. No versions changed, commits or pushes.

QA verification: JDK21 `./gradlew.bat --offline :androidApp:assembleDebug :composeApp:testAndroidHostTest --tests '*PlanExportTest' --tests '*AttachmentsStateTest' :composeApp:compileCommonMainKotlinMetadata` passed (3 tests). Backend JDK25 `./mvnw.cmd '-Dtest=TravelDnaApplicationTests#groupRole*+checklist*+expenses*+snapshot*+attachments*' verify` passed (12 integration tests).
Verification: JDK21 `./gradlew.bat --offline :androidApp:assembleDebug :composeApp:testAndroidHostTest --tests "*PlanExportTest" :composeApp:compileCommonMainKotlinMetadata` passed (1 test for complete content/Unicode/HTML escaping). Manual print-preview/PDF verification pending.

### Activity attachments
Activity menu → Attachments opens private PDFs/JPGs/PNGs. Current members may open files; owner/editors can add/delete with confirmation. File picker and viewer are native; no upload retry or optimistic deletion. Files require a connection and are excluded from offline snapshots/PDF export. Lists contain at most ten metadata entries and scroll on small screens. Client/server enforce 5 MiB files, and server additionally limits each trip to 10 files/20 MiB. Downloads check Content-Length and never fetch blobs while rendering the list.
Android uses the existing version-catalog activity-compose dependency in the shared Android source set for OpenDocument, plus a non-exported FileProvider scoped only to the attachments cache path; temporary read permission is granted only for the chosen viewer. At most three downloaded files are retained in this temporary cache. iOS supplies a security-scoped document picker and native share/view sheet with protected temporary files; iOS compilation/device testing remains pending on macOS. Downloaded/exported copies in other apps cannot be recalled by later server access revocation.
References: [Android scoped file sharing](https://developer.android.com/training/secure-file-sharing/setup-sharing), [Apple document picker](https://developer.apple.com/documentation/uikit/uidocumentpickerviewcontroller).
Verification: JDK21 `./gradlew.bat --offline :androidApp:assembleDebug :composeApp:testAndroidHostTest --tests "*AttachmentsStateTest" :composeApp:compileCommonMainKotlinMetadata` passed (2 tests). Final cross-feature command adds `--tests "*ExpensesStateTest" --tests "*OfflineVaultTest" --tests "*PlanExportTest"` and passed all 7 selected tests plus Android/common builds. Roles, checklist, expenses, offline, native PDF preview and file picker/viewer manual testing are all still pending, explicitly deferred. No push performed.
