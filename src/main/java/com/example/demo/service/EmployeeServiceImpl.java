package com.example.demo.service;

import com.example.demo.models.EmployeeModel;
import com.example.demo.models.EmployeeModelCreate;
import com.example.demo.repository.EmployeeRepository;
import com.example.demo.service.EmployeePhotoStorage.PreparedPhoto;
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
    private final EmployeePhotoStorage photos;

    public EmployeeServiceImpl(EmployeeRepository employees, EmployeePhotoStorage photos) {
        this.photos = photos;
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
        // Preserve the internal legacy import API. HTTP requests always use the photo overload.
        String reference = input.getImageUrl();
        return create(input, null, reference != null && reference.startsWith("/images/") ? reference : null);
    }

    @Override
    public CompletableFuture<String> createEmployeeAsync(EmployeeModelCreate input, PreparedPhoto photo) {
        return create(input, photo, null);
    }

    private CompletableFuture<String> create(EmployeeModelCreate input, PreparedPhoto photo, String legacyPhoto) {
        EmployeeModel employee = new EmployeeModel();
        employee.setFirstName(input.getFirstName());
        employee.setLastName(input.getLastName());
        employee.setAddress(input.getAddress());
        employee.setImageUrl(legacyPhoto);
        employees.save(employee);
        if (photo != null) {
            employee.setImageUrl(photos.save(employee.getID(), photo));
            employees.flush();
        }
        return CompletableFuture.completedFuture("Employee created successfully!");
    }

    @Override
    public CompletableFuture<String> updateEmployeeAsync(EmployeeModel input) {
        return updateEmployeeAsync(input, null);
    }

    @Override
    public CompletableFuture<String> updateEmployeeAsync(EmployeeModel input, PreparedPhoto photo) {
        EmployeeModel employee = employees.findForUpdate(input.getID())
                .orElseThrow(() -> new EntityNotFoundException("Employee not found: " + input.getID()));

        if (photo != null) {
            retirePhoto(employee);
            employee.setImageUrl(photos.save(employee.getID(), photo));
        }
        employee.setFirstName(input.getFirstName());
        employee.setLastName(input.getLastName());
        employee.setAddress(input.getAddress());
        employees.flush();
        return CompletableFuture.completedFuture("Employee updated successfully!");
    }

    @Override
    public CompletableFuture<Void> deleteEmployeeAsync(int id) {
        EmployeeModel employee = employees.findForUpdate(id)
                .orElseThrow(() -> new EntityNotFoundException("Employee not found: " + id));
        retirePhoto(employee);
        employees.delete(employee);
        employees.flush();
        return CompletableFuture.completedFuture(null);
    }

    private void retirePhoto(EmployeeModel employee) {
        String reference = employee.getImageUrl();
        if (reference != null && !employees.existsByImageUrlAndIDNot(reference, employee.getID())) {
            photos.retire(employee.getID(), reference);
        }
    }
}
