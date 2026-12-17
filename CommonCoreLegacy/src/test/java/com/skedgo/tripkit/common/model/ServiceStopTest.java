package com.skedgo.tripkit.common.model;

import com.google.gson.Gson;
import com.skedgo.tripkit.common.model.stop.ServiceStop;
import com.skedgo.tripkit.common.model.stop.StopType;

import org.junit.Test;
import org.junit.runner.RunWith;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import static org.assertj.core.api.Java6Assertions.assertThat;

@RunWith(AndroidJUnit4.class)
public class ServiceStopTest {
    /**
     * To prevent http://crashes.to/s/a42b1958de6.
     */
    @Test
    public void serializeAndDeserializeByGson() {
        final ServiceStop expected = new ServiceStop();
        expected.setCode("SomeCode");
        expected.setArrivalTime(345L);
        expected.setDepartureSecs(123L);
        expected.setType(StopType.BUS);

        final Gson gson = new Gson();
        final ServiceStop actual = gson.fromJson(gson.toJson(expected), ServiceStop.class);

        assertThat(actual.getCode()).isEqualTo(expected.getCode());
        assertThat(actual.getArrivalTime()).isEqualTo(expected.getArrivalTime());
        assertThat(actual.departureSecs()).isEqualTo(expected.departureSecs());
        assertThat(actual.getType()).isEqualTo(expected.getType());
    }

    @Test
    public void relativeTimesDecodeFromTheirOwnNames() {
        final ServiceStop stop = new Gson().fromJson(
                "{\"relativeArrival\": 60, \"relativeDeparture\": 90}", ServiceStop.class);

        assertThat(stop.getRelativeArrival()).isEqualTo(60L);
        assertThat(stop.getRelativeDeparture()).isEqualTo(90L);
    }
}