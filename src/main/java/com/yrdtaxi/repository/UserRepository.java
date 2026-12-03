package com.yrdtaxi.repository;


import com.yrdtaxi.model.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Long> {
	User findByEmail(String email);

	java.util.List<User> findByRole(String role);
}


