package com.yrdtaxi.controller;

import com.yrdtaxi.model.Vehicle;
import com.yrdtaxi.service.AdminService;
import com.yrdtaxi.service.VehicleService;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Cars. All ADMIN-only (no rule in AccessRules). */
@RestController
@RequestMapping("/api/vehicles")
public class VehicleController {

    @Autowired
    private VehicleService service;

    @Autowired
    private AdminService adminService;

    // { vehicleNumber, cabType (SWIFT/DZIRE/SUV/ERTIGA), vehicleStatus (ACTIVE/SERVICE/INACTIVE), brand, model, ... }
    @PostMapping
    public Vehicle save(@RequestBody Vehicle vehicle) {
        return adminService.createVehicle(vehicle);
    }

    @PutMapping("/{id}")
    public Vehicle update(@PathVariable Long id, @RequestBody Vehicle vehicle) {
        return adminService.updateVehicle(id, vehicle);
    }

    @GetMapping
    public List<Vehicle> getAll() {
        return service.getAll();
    }

    @GetMapping("/{id}")
    public Vehicle get(@PathVariable Long id) {
        return service.get(id);
    }

    // Refused (409) if the car was used in any booking — set it INACTIVE instead.
    @DeleteMapping("/{id}")
    public void delete(@PathVariable Long id) {
        adminService.deleteVehicle(id);
    }
}
