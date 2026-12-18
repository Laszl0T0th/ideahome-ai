package com.example.demo.service;

import com.example.demo.models.EmployeeModel;
import com.example.demo.models.EmployeeModelCreate;
import com.example.demo.service.EmployeePhotoStorage.PreparedPhoto;

import java.util.List;
import java.util.concurrent.CompletableFuture;

public interface EmployeeService {
    CompletableFuture<List<EmployeeModel>> getEmployeesAsync();

    CompletableFuture<String> createEmployeeAsync(EmployeeModelCreate input);

    CompletableFuture<String> createEmployeeAsync(EmployeeModelCreate input, PreparedPhoto photo);

    CompletableFuture<EmployeeModel> getEmployeeByIdAsync(int id);

    CompletableFuture<String> updateEmployeeAsync(EmployeeModel input);

    CompletableFuture<String> updateEmployeeAsync(EmployeeModel input, PreparedPhoto photo);

    CompletableFuture<Void> deleteEmployeeAsync(int id);
}
