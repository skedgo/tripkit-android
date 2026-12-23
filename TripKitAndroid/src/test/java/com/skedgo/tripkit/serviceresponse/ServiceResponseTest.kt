package com.skedgo.tripkit.serviceresponse

import androidx.arch.core.executor.testing.InstantTaskExecutorRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.gson.Gson
import com.skedgo.tripkit.ServiceResponse
import com.skedgo.tripkit.common.model.stop.ServiceStop
import com.skedgo.tripkit.booking.ui.base.MockKTest
import com.skedgo.tripkit.mock.MockServiceResponse
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.IOException

@RunWith(AndroidJUnit4::class)
class ServiceResponseTest: MockKTest() {

    @get:Rule
    val rule = InstantTaskExecutorRule()

    @Test
    @Throws(IOException::class)
    fun testSerialize() {
        val response = Gson().fromJson(
            MockServiceResponse.SERVICE_RESPONSE_TEST,
            ServiceResponse::class.java
        )

        assertThat(response).isNotNull
        assertThat(response.realTimeStatus()).isEqualTo("CAPABLE")
        assertThat(response.shapes())
            .isNotNull
            .hasSize(1)
            .doesNotContainNull()

        val firstShape = response.shapes()[0]
        assertThat(firstShape.stops)
            .isNotNull
            .hasSize(26)
    }

    @Test
    @Throws(IOException::class)
    fun testUpdatedExample() {
        val response = Gson().fromJson(
            MockServiceResponse.SERVICE_RESPONSE_TEST_STOPS,
            ServiceResponse::class.java
        )

        assertThat(response).isNotNull
        assertThat(response.realTimeStatus()).isEqualTo("CAPABLE")
        assertThat(response.shapes())
            .isNotNull
            .hasSize(1)
            .doesNotContainNull()

        val firstShape = response.shapes()[0]
        assertThat(firstShape.stops)
            .isNotNull
            .hasSize(58)
    }

    @Test
    @Throws(IOException::class)
    fun testRealTimeVehicle() {
        val response = Gson().fromJson(
            MockServiceResponse.SERVICE_RESPONSE_TEST_REAL_TIME,
            ServiceResponse::class.java
        )

        assertThat(response).isNotNull
        assertThat(response.realTimeStatus()).isEqualTo("IS_REAL_TIME")
        assertThat(response.shapes())
            .isNotNull
            .hasSize(1)
            .doesNotContainNull()

        val firstShape = response.shapes()[0]
        assertThat(firstShape.stops)
            .isNotNull
            .hasSize(41)

        val vehicle = response.realtimeVehicle()

        assertThat(vehicle).isNotNull
        assertThat(vehicle?.lastUpdateTime).isEqualTo(1468594846)
        assertThat(vehicle?.location).isNotNull

        val location = vehicle?.location

        assertThat(location?.lat).isEqualTo(-33.86224)
        assertThat(location?.lon).isEqualTo(151.21207)
        assertThat(location?.bearing).isEqualTo(6)

        assertThat(response.realtimeAlternativeVehicle())
            .isNotNull
            .hasSize(1)
            .doesNotContainNull()
    }

    private fun stopsOf(resource: String): List<ServiceStop> {
        val json = javaClass.getResourceAsStream(resource)!!.bufferedReader().use { it.readText() }
        val response = Gson().fromJson(json, ServiceResponse::class.java)
        return response.shapes().flatMap { it.stops.orEmpty() }
    }

    @Test
    fun stopSequenceTellsApartRepeatedStopsOfALoop() {
        // Captured from Darwin's route 24, which calls at 046 at the start and near the end of each run
        val stops = stopsOf("/service-darwin-loop-stopSequence.json")
        assertThat(stops).hasSize(19)
        assertThat(stops.map { it.stopSequence }).isEqualTo((1..19).map { it.toString() })

        val loopStops = stops.filter { it.code == "046" }
        assertThat(loopStops.map { it.stopSequence }).containsExactly("1", "17")
    }

    @Test
    fun realTimeStopTimesSitNextToTheTimetable() {
        // Captured from beta: Sydney light rail L2, about four minutes late (RM26721)
        val stops = stopsOf("/service-sydney-lightrail-realTimeStops.json")
        assertThat(stops).hasSize(14)

        // Central Chalmers Street
        val central = stops[6]
        assertThat(central.code).isEqualTo("2000448")
        assertThat(central.arrivalTime).isEqualTo(1_796_870_710L)
        assertThat(central.departureSecs()).isEqualTo(1_796_870_755L)
        assertThat(central.realTimeArrival).isEqualTo(1_796_870_960L)
        assertThat(central.realTimeDeparture).isEqualTo(1_796_871_005L)

        // The first stop only departs and the last only arrives
        assertThat(stops.first().realTimeArrival).isNull()
        assertThat(stops.first().realTimeDeparture).isEqualTo(1_796_869_740L)
        assertThat(stops.last().realTimeArrival).isEqualTo(1_796_872_042L)
        assertThat(stops.last().realTimeDeparture).isNull()
    }

    @Test
    fun stopsWithoutRealTimeStopTimesDecodeThemAsNull() {
        val stops = stopsOf("/service-darwin-loop-stopSequence.json")
        assertThat(stops).hasSize(19)
        assertThat(stops.mapNotNull { it.realTimeArrival ?: it.realTimeDeparture }).isEmpty()
    }
}
