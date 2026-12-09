package com.yrdtaxi.model;


import jakarta.persistence.*;
import lombok.*;
import com.fasterxml.jackson.annotation.JsonIgnore;

@Entity
@Data
@Table(name = "users")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String name;
    private String email;

    // 10-digit mobile (PhoneNumbers.normalize). One profile per number.
    // Set by OTP-verified registration, or by a guest's first booking (a profile
    // without password: it cannot log in until the owner registers with an OTP).
    @Column(unique = true)
    private String phone;

    @JsonIgnore
    private String password;
    private String role;

	public String getPhone() {
		return phone;
	}
	public void setPhone(String phone) {
		this.phone = phone;
	}
	/** False for profiles created automatically from a guest booking. */
	@JsonIgnore
	public boolean hasPassword() {
		return password != null && !password.isEmpty();
	}
	public Long getId() {
		return id;
	}
	public void setId(Long id) {
		this.id = id;
	}
	public String getName() {
		return name;
	}
	public void setName(String name) {
		this.name = name;
	}
	public String getEmail() {
		return email;
	}
	public void setEmail(String email) {
		this.email = email;
	}
	public String getPassword() {
		return password;
	}
	public void setPassword(String password) {
		this.password = password;
	}
	public String getRole() {
		return role;
	}
	public void setRole(String role) {
		this.role = role;
	}
    
    // ADMIN / USER / DRIVER
}

