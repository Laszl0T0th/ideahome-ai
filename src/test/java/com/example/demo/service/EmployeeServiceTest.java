package com.example.demo.service;

import com.example.demo.models.EmployeeModel;
import com.example.demo.models.EmployeeModelCreate;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ActiveProfiles("test")
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:employees;DB_CLOSE_DELAY=-1",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "ecommerce.app.jwtSecret=test-only"
})
class EmployeeServiceTest {
    @Autowired EmployeeService service;
    @Autowired JdbcTemplate jdbc;

    @Test
    void persistsChangesAcrossTransactionsUsingExistingColumnNames() {
        EmployeeModelCreate input = new EmployeeModelCreate();
        input.setFirstName("Alex");
        input.setLastName("Smith");
        input.setAddress("Vienna");
        input.setImageUrl("/images/alex.jpg");
        service.createEmployeeAsync(input).join();

        var employees = service.getEmployeesAsync().join();
        assertThat(employees).hasSize(1);
        int id = employees.getFirst().getID();
        assertThat(id).isPositive();
        assertThat(jdbc.queryForObject("SELECT FirstName FROM EMPLOYEE WHERE ID = ?", String.class, id))
                .isEqualTo("Alex");

        var employee = service.getEmployeeByIdAsync(id).join();
        assertThat(employee.getImageUrl()).isEqualTo(input.getImageUrl());
        employee.setLastName("Jones");
        employee.setAddress("Budapest");
        service.updateEmployeeAsync(employee).join();

        var updated = service.getEmployeeByIdAsync(id).join();
        assertThat(updated.getLastName()).isEqualTo("Jones");
        assertThat(updated.getAddress()).isEqualTo("Budapest");
        service.deleteEmployeeAsync(id).join();
        assertThat(service.getEmployeeByIdAsync(id).join()).isNull();
    }

    @Test
    void updatingMissingEmployeeDoesNotInsertIt() {
        var missing = new EmployeeModel();
        missing.setID(999);
        assertThatThrownBy(() -> service.updateEmployeeAsync(missing).join())
                .hasRootCauseInstanceOf(EntityNotFoundException.class);
        assertThat(service.getEmployeeByIdAsync(999).join()).isNull();
    }
}
