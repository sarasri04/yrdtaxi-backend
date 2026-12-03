package com.yrdtaxi.dto;

/** Admin assigns a driver and a car to a booking. */
public record AssignRequest(Long driverId, Long vehicleId) {
}
