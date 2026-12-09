package com.yrdtaxi.repository;


import com.yrdtaxi.model.Booking;
import com.yrdtaxi.model.Driver;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface BookingRepository extends JpaRepository<Booking, Long> {
	
	
	  List<Booking> findByDriver(Driver driver);

	    List<Booking> findByDriverAndStatus(
	            Driver driver,
	            String status
	    );
	    
	    List<Booking> findByCustomerPhone(String customerPhone);

	    List<Booking> findByCustomerEmail(String customerEmail);

	    List<Booking> findByCustomerPhoneIn(java.util.Collection<String> phones);

	    List<Booking> findByCustomerUserId(Long customerUserId);

	    /**
	     * A customer's bookings: linked to their profile, or made with their email
	     * or (verified) mobile. Pass a value that matches nothing (e.g. "-") for an
	     * email the account doesn't have; phones = PhoneNumbers.storedVariants(...).
	     */
	    @org.springframework.data.jpa.repository.Query("""
	            select b from Booking b
	            where b.customerUserId = :userId
	               or lower(b.customerEmail) = lower(:email)
	               or b.customerPhone in :phones
	            order by b.id desc
	            """)
	    List<Booking> findForCustomer(
	            @org.springframework.data.repository.query.Param("userId") Long userId,
	            @org.springframework.data.repository.query.Param("email") String email,
	            @org.springframework.data.repository.query.Param("phones") java.util.Collection<String> phones);

	    List<Booking> findByStatus(String status);

	    List<Booking> findByStatusIn(java.util.Collection<String> statuses);

	    boolean existsByDriver(Driver driver);

	    boolean existsByVehicle(com.yrdtaxi.model.Vehicle vehicle);
}


