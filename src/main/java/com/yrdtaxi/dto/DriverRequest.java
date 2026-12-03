package com.yrdtaxi.dto;

/**
 * Admin create/update of a driver. accountEmail (optional) links the driver
 * to a registered DRIVER login so they see their trips in the driver app.
 */
public record DriverRequest(
        String name,
        String phone,
        String licenseNumber,
        String accountEmail) {
}
