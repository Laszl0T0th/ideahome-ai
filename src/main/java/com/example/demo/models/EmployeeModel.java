package com.example.demo.models;

import jakarta.persistence.*;
import lombok.Data;
import jakarta.validation.constraints.*;

@Entity
@Data
@Table(name = "EMPLOYEE")
public class EmployeeModel {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "ID")
	private int ID;
	
	@Column(name = "FirstName")
	private String FirstName;

	@Column(name = "LastName")
	private String LastName;

	@Column(name = "Address")
	private String Address;

    @Column(name = "image_url", length = 255)
    private String imageUrl;


	public int getID() {
		return ID;
	}

	public void setID(int iD) {
		ID = iD;
	}

	@Size(max = 255, message = "Use at most 255 characters")
	@NotBlank(message = "The First Name is required")
	public String getFirstName() {
		return FirstName;
	}

	public void setFirstName(String firstName) {
		FirstName = firstName;
	}

	@Size(max = 255, message = "Use at most 255 characters")
	@NotBlank(message = "The Last Name is required")
	public String getLastName() {
		return LastName;
	}

	public void setLastName(String lastName) {
		LastName = lastName;
	}

	@Size(max = 255, message = "Use at most 255 characters")
	@NotBlank(message = "The Address is required")
	public String getAddress() {
		return Address;
	}

	public void setAddress(String address) {
		Address = address;
	}
	
	public String getImageUrl() {
		return imageUrl;
	}

	public void setImageUrl(String imageUrl) {
		this.imageUrl = imageUrl;
	}

}
