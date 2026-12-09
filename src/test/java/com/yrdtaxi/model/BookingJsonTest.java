package com.yrdtaxi.model;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;

/** The booking form's request (no lat/lng, fare, duration...) must deserialize into Booking. */
class BookingJsonTest {

    @Test
    void bookingFormRequestParses() {
        String json = """
                {"pickupLocation":"Thuraiyur","dropLocation":"Chennai",
                 "customerName":"A","customerPhone":"9876543210","customerEmail":"a@b.com",
                 "pickupDate":"2026-12-20","pickupTime":"2026-12-20T10:00:00","returnDate":null,
                 "tripType":"ONEWAY","cabType":"SWIFT","distance":300,"tollFees":0,
                 "status":"REQUESTED","paid":false}
                """;

        Booking b = JsonMapper.builder().build().readValue(json, Booking.class);

        assertEquals(300.0, b.getDistance());
        assertEquals(0.0, b.getPickupLat());
        assertEquals("SWIFT", b.getCabType());
        assertNull(b.getReturnDate());
    }
}
