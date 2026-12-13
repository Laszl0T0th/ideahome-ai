package com.example.demo.service;

import com.example.demo.models.EmployeeModel;
import com.example.demo.models.EmployeeModelCreate;
import com.example.demo.repository.EmployeeRepository;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.concurrent.CompletableFuture;

@Service
@Async
@Transactional
public class EmployeeServiceImpl implements EmployeeService {

    private final EmployeeRepository employees;

    public EmployeeServiceImpl(EmployeeRepository employees) {
        this.employees = employees;
    }

    @Override
    @Transactional(readOnly = true)
    public CompletableFuture<List<EmployeeModel>> getEmployeesAsync() {
        return CompletableFuture.completedFuture(employees.findAll());
    }

    @Override
    @Transactional(readOnly = true)
    public CompletableFuture<EmployeeModel> getEmployeeByIdAsync(int id) {
        return CompletableFuture.completedFuture(employees.findById(id).orElse(null));
    }

    @Override
    public CompletableFuture<String> createEmployeeAsync(EmployeeModelCreate input) {
        EmployeeModel employee = new EmployeeModel();
        employee.setFirstName(input.getFirstName());
        employee.setLastName(input.getLastName());
        employee.setAddress(input.getAddress());
        employee.setImageUrl(input.getImageUrl());
        employees.save(employee);
        return CompletableFuture.completedFuture("Employee created successfully!");
    }

    @Override
    public CompletableFuture<String> updateEmployeeAsync(EmployeeModel input) {
        EmployeeModel employee = employees.findById(input.getID())
                .orElseThrow(() -> new EntityNotFoundException("Employee not found: " + input.getID()));

        // Hibernate flushes changes to the managed entity when the transaction commits.
        employee.setFirstName(input.getFirstName());
        employee.setLastName(input.getLastName());
        employee.setAddress(input.getAddress());
        employee.setImageUrl(input.getImageUrl());
        return CompletableFuture.completedFuture("Employee updated successfully!");
    }

    @Override
    public CompletableFuture<Void> deleteEmployeeAsync(int id) {
        employees.deleteById(id);
        return CompletableFuture.completedFuture(null);
    }
}
