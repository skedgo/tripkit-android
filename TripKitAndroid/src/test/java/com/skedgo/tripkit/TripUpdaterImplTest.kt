package com.skedgo.tripkit

import android.content.Context
import android.content.res.Resources
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.gson.Gson
import com.skedgo.tripkit.a2brouting.FailoverA2bRoutingApi
import com.skedgo.tripkit.common.model.TransportMode
import com.skedgo.tripkit.routing.SegmentType
import com.skedgo.tripkit.routing.TripSegment
import com.skedgo.tripkit.common.util.Gsons
import com.skedgo.tripkit.routing.RoutingResponse
import com.skedgo.tripkit.routing.Trip
import com.skedgo.tripkit.routing.TripGroup
import io.mockk.Runs
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.reactivex.Observable
import io.reactivex.observers.TestObserver
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.assertj.core.api.Java6Assertions.assertThat
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import retrofit2.Retrofit
import retrofit2.adapter.rxjava2.RxJava2CallAdapterFactory
import retrofit2.converter.gson.GsonConverterFactory
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class TripUpdaterImplTest {

    private lateinit var resources: Resources
    private lateinit var api: TripUpdateApi
    private lateinit var updater: TripUpdaterImpl

    @Before
    fun before() {
        resources = mockk()
        api = mockk()
        updater = TripUpdaterImpl(resources, api, Gson())
    }

    @Test
    fun revalidationRequiresTheSameServiceStopsAndUpdatedTiming() {
        val url = "https://example.test/v1/routing.json?wheelchair=1&ws=1&modes=pt_pub"
        fun itinerary(access: String, busTime: Long, startStop: String = "ACT-board") = Trip().apply {
            updateURL = "https://example.test/v1/trip/update/revalidated?hash=42"
            segmentList.add(TripSegment().apply {
                transportModeId = access
                setType(SegmentType.UNSCHEDULED)
            })
            segmentList.add(TripSegment().apply {
                setType(SegmentType.SCHEDULED)
                transportModeId = TransportMode.ID_PUBLIC_TRANSPORT
                serviceTripId = "Canberra-bus-2"
                startStopCode = startStop
                endStopCode = "ACT-alight"
                startTimeInSecs = busTime
                endTimeInSecs = 1796929860
            })
        }
        val original = itinerary(TransportMode.ID_WHEEL_CHAIR, 1796929370).apply { wheelchairRoutingUrl = url }
        val walking = itinerary(TransportMode.ID_WALK, 1796929380)
        val mismatched = itinerary(TransportMode.ID_WHEEL_CHAIR, 1796929370)
        val otherStop = itinerary(TransportMode.ID_WHEEL_CHAIR, 1796929380, "different-stop")
        val validated = itinerary(TransportMode.ID_WHEEL_CHAIR, 1796929380)
        val routing = mockk<FailoverA2bRoutingApi>()
        val response = mockk<RoutingResponse>()
        every { response.tripGroupList } returns arrayListOf(TripGroup().apply {
            setTrips(arrayListOf(mismatched, otherStop, validated))
        })
        every { routing.revalidateWheelchairRoute(url) } returns Observable.just(response)

        TripUpdaterImpl(resources, api, Gson(), routing)
            .revalidateWheelchairRoute(original, walking).test().assertResult(validated)
    }

    @Test
    fun shouldReturnEmpty() {
        val trip = mockk<Trip>()
        val updateUrl = "https://goo.gl/f2yv7k"

        every { trip.updateURL } returns updateUrl // Return a proper String value for updateURL

        val response = mockk<RoutingResponse>()
        every { response.tripGroupList } returns null
        every { api.fetchUpdateAsync(updateUrl) } returns Observable.just(response)

        // Mock processRawData as this seems to be part of the issue
        every { response.processRawData(any(), any()) } just Runs

        val subscriber = updater.getUpdateAsync(trip).test()
        subscriber.awaitTerminalEvent()
        subscriber.assertNoErrors()
        subscriber.assertNoValues()
    }

    @Test
    fun shouldReturnDisplayTrip() {
        val group = mockk<TripGroup>()
        val trip = mockk<Trip>()
        val updateUrl = "https://goo.gl/f2yv7k"
        val displayTrip = mockk<Trip>()
        val response = mockk<RoutingResponse>()

        every { trip.updateURL } returns updateUrl
        every { group.displayTrip } returns displayTrip
        every { response.tripGroupList } returns arrayListOf(group)
        every { api.fetchUpdateAsync(updateUrl) } returns Observable.just(response)

        // Mock processRawData as this seems to be part of the issue
        every { response.processRawData(any(), any()) } just Runs

        val subscriber = TestObserver<Trip>()
        updater.getUpdateAsync(trip).subscribe(subscriber)
        subscriber.awaitTerminalEvent()
        subscriber.assertNoErrors()
        assertThat(subscriber.events[0]).containsExactly(displayTrip)
    }

    @Test
    fun shouldReturnEmptyIfNoGroupsAvailable() {
        val trip = mockk<Trip>()
        val updateUrl = "https://goo.gl/f2yv7k"
        val response = mockk<RoutingResponse>()

        every { trip.updateURL } returns updateUrl
        every { response.tripGroupList } returns null
        every { api.fetchUpdateAsync(updateUrl) } returns Observable.just(response)

        // Mock processRawData as this seems to be part of the issue
        every { response.processRawData(any(), any()) } just Runs

        val subscriber = updater.getUpdateAsync(trip).test()
        subscriber.awaitTerminalEvent()
        subscriber.assertNoErrors()
        subscriber.assertNoValues()
    }

    @Test
    fun shouldReturnEmptyIfNoTripsAvailable() {
        val trip = mockk<Trip>()
        val updateUrl = "https://goo.gl/f2yv7k"
        val group = mockk<TripGroup>()
        val response = mockk<RoutingResponse>()

        every { trip.updateURL } returns updateUrl
        every { group.displayTrip } returns null
        every { response.tripGroupList } returns arrayListOf(group)
        every { api.fetchUpdateAsync(updateUrl) } returns Observable.just(response)

        // Mock processRawData as this seems to be part of the issue
        every { response.processRawData(any(), any()) } just Runs

        val subscriber = updater.getUpdateAsync(trip).test()
        subscriber.awaitTerminalEvent()
        subscriber.assertNoErrors()
        subscriber.assertNoValues()
    }

    @Test
    fun `realtime request preserves the issued URL and parses wheelchair and walking updates`() {
        MockWebServer().use { server ->
            val gson = Gsons.createForLowercaseEnum()
            val tripUpdateApi = Retrofit.Builder()
                .baseUrl(server.url("/"))
                .addCallAdapterFactory(RxJava2CallAdapterFactory.create())
                .addConverterFactory(GsonConverterFactory.create(gson))
                .build()
                .create(TripUpdateApi::class.java)
            val resources = ApplicationProvider.getApplicationContext<Context>().resources
            val tripUpdater = TripUpdaterImpl(resources, tripUpdateApi, gson)

            for ((index, mode) in listOf("wa_whe", "wa_wal").withIndex()) {
                val updateUrl = server.url("/v1/trip/update/trip-$index?hash=123")
                // Template hashes and times from the Samsung bus 2 routing/update pair.
                val (access, transit, egress) = if (mode == "wa_whe") {
                    Triple(951068713, 1544493223, -223856813)
                } else {
                    Triple(438085244, 939141244, -736840282)
                }
                server.enqueue(MockResponse().setBody("""
                    {
                      "segmentTemplates": [
                        {"hashCode": $access, "type": "unscheduled", "modeIdentifier": "$mode"},
                        {"hashCode": $transit, "type": "scheduled", "modeIdentifier": "pt_pub"},
                        {"hashCode": $egress, "type": "unscheduled", "modeIdentifier": "$mode"}
                      ],
                      "groups": [{"trips": [{
                        "updateURL": "${server.url("/v1/trip/update/trip-$index?hash=456")}",
                        "segments": [
                          {"segmentTemplateHashCode": $access, "startTime": 1796929038, "endTime": 1796929380},
                          {"segmentTemplateHashCode": $transit, "startTime": 1796929380, "endTime": 1796929860},
                          {"segmentTemplateHashCode": $egress, "startTime": 1796929860, "endTime": 1796930336}
                        ]
                      }]}]
                    }
                """.trimIndent()))

                val trip = tripUpdater.getUpdateAsync(updateUrl.toString())
                    .firstOrError().timeout(5, TimeUnit.SECONDS).blockingGet()
                val request = requireNotNull(server.takeRequest(5, TimeUnit.SECONDS))
                assertThat(request.method).isEqualTo("GET")
                assertThat(request.path).isEqualTo(
                    "/v1/trip/update/trip-$index?hash=123&includeStops=true&v=12"
                )
                val segments = trip.segmentList.filter { it.transportModeId != null }
                assertThat(segments.map { it.transportModeId }).containsExactly(mode, "pt_pub", mode)
                assertThat(segments[1].startTimeInSecs).isEqualTo(1796929380L)
                assertThat(trip.updateURL).isEqualTo(server.url("/v1/trip/update/trip-$index?hash=456").toString())
            }
        }
    }
}
