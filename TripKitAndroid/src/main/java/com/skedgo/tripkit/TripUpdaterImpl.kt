package com.skedgo.tripkit

import android.content.res.Resources
import com.google.gson.Gson
import com.haroldadmin.cnradapter.NetworkResponse
import com.skedgo.tripkit.a2brouting.FailoverA2bRoutingApi
import com.skedgo.tripkit.routing.SegmentType
import com.skedgo.tripkit.routing.Trip
import com.skedgo.tripkit.routing.TripGroup
import io.reactivex.Observable
import io.reactivex.schedulers.Schedulers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import retrofit2.HttpException

internal class TripUpdaterImpl(
    private val resources: Resources,
    private val api: TripUpdateApi,
    private val gson: Gson,
    private val routingApi: FailoverA2bRoutingApi? = null
) : TripUpdater, WheelchairTripRevalidator {

    override fun getUpdateAsync(tripUrl: String): Observable<Trip> {
        val trip = Trip()
        trip.updateURL = tripUrl
        return getUpdateAsync(trip)
    }

    override fun getUpdateAsyncFlow(tripUrl: String): Flow<Trip> {
        val trip = Trip()
        trip.updateURL = tripUrl
        return getUpdateAsyncFlow(trip)
    }

    override fun getUpdateAsyncFlow(trip: Trip): Flow<Trip> {
        val updateURL = trip.updateURL
        if (updateURL.isNullOrEmpty()) {
            return flow { throw RuntimeException("Empty updateURL") }
        }
        return flow {
            val response = api.fetchUpdateAsyncKt(updateURL)
            when (response) {
                is NetworkResponse.Success -> {
                    response.body.processRawData(resources, gson)
                    emit(response.body.tripGroupList ?: listOf<TripGroup>())
                }

                else -> throw response.toException()
            }
        }.filter { it.isNotEmpty() }
            .filter { it.firstOrNull()?.displayTrip != null }
            .map { it.first().displayTrip!! }

    }

    override fun getUpdateAsync(trip: Trip): Observable<Trip> {
        val updateURL = trip.updateURL
        return if (updateURL.isNullOrEmpty()) {
            Observable.empty()
        } else {
            api.fetchUpdateAsync(updateURL)
                .map { response ->
                    response.processRawData(resources, gson)
                    response.tripGroupList ?: listOf<TripGroup>()
                }
                .filter {
                    it.isNotEmpty()
                }
                .filter { it.first().displayTrip != null }
                .map {
                    it.first().displayTrip!!
                }
                .subscribeOn(Schedulers.io())
        }
    }

    override fun revalidateWheelchairRoute(original: Trip, update: Trip): Observable<Trip> {
        val routingUrl = original.wheelchairRoutingUrl ?: return Observable.empty()
        val api = routingApi ?: return Observable.empty()
        val originalServices = original.serviceLegs()
        val updatedServices = update.serviceLegs()
        if (originalServices.isEmpty() ||
            originalServices.map { it.serviceTripId } != updatedServices.map { it.serviceTripId }
        ) {
            return Observable.empty()
        }

        return api.revalidateWheelchairRoute(routingUrl)
            .flatMapIterable { response -> response.tripGroupList.orEmpty().flatMap { it.trips.orEmpty() } }
            .filter { candidate ->
                candidate.updateURL != null &&
                    candidate.segmentList.any { it.isWheelchair } &&
                    candidate.segmentList.none {
                        (it.isWalking && !it.isWheelchair) || it.wheelchairAccessible == false
                    } &&
                    candidate.getAvailability() == update.getAvailability() &&
                    candidate.serviceLegs().let { services ->
                        services.size == updatedServices.size &&
                            services.zip(updatedServices).all { (fresh, now) ->
                                !now.serviceTripId.isNullOrBlank() && fresh.serviceTripId == now.serviceTripId &&
                                    !now.startStopCode.isNullOrBlank() && fresh.startStopCode == now.startStopCode &&
                                    !now.endStopCode.isNullOrBlank() && fresh.endStopCode == now.endStopCode &&
                                    fresh.startTimeInSecs == now.startTimeInSecs &&
                                    fresh.endTimeInSecs == now.endTimeInSecs &&
                                    fresh.availability == now.availability &&
                                    (now.wheelchairAccessible != true || fresh.wheelchairAccessible == true)
                            }
                    }
            }
            .take(1)
    }

    private fun Trip.serviceLegs() = segmentList.filter { it.getType() == SegmentType.SCHEDULED }

    override fun tripSubscription(url: String): Observable<Any> =
        Observable.defer {
            val endpoint = validatedSubscriptionUrl(url)
                ?: return@defer Observable.error<Any>(IllegalArgumentException("Invalid subscription URL"))
            api.tripSubscription(endpoint)
            .map<Any> { response ->
                // Subscription endpoints can acknowledge success with HTTP 204 and no body.
                // Emit a non-null acknowledgement; body adapters otherwise send null into Rx.
                if (!response.isSuccessful) throw HttpException(response)
                Unit
            }
        }
            .subscribeOn(Schedulers.io())
}
