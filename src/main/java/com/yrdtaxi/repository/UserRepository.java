package com.yrdtaxi.repository;


import com.yrdtaxi.model.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {
	User findByEmail(String email);

	// List: old accounts may differ only by letter case.
	java.util.List<User> findAllByEmailIgnoreCase(String email);

	/** phone must be normalized (10 digits, see PhoneNumbers). */
	User findByPhone(String phone);

	java.util.List<User> findByRole(String role);
}


