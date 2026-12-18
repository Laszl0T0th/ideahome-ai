package com.example.demo.models;

import jakarta.persistence.Column;
import jakarta.validation.constraints.*;

public class EmployeeModelCreate {

	@Size(max = 255, message = "Use at most 255 characters")
	@NotBlank(message = "The First Name is required")
	private String firstName;

	@Size(max = 255, message = "Use at most 255 characters")
	@NotBlank(message = "The Last Name is required")
	private String lastName;

	@Size(max = 255, message = "Use at most 255 characters")
	@NotBlank(message = "The Address is required")
	private String address;

    @Column(name = "image_url", length = 255)
    private String imageUrl;

    
	public String getFirstName() {
		return firstName;
	}

	public void setFirstName(String firstName) {
		this.firstName = firstName;
	}

	public String getLastName() {
		return lastName;
	}

	public void setLastName(String lastName) {
		this.lastName = lastName;
	}

	public String getAddress() {
		return address;
	}

	public void setAddress(String address) {
		this.address = address;
	}
	
	public String getImageUrl() {
		return imageUrl;
	}

	public void setImageUrl(String imageUrl) {
		this.imageUrl = imageUrl;
	}

}
