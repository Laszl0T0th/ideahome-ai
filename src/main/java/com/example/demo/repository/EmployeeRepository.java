package com.example.demo.repository;

import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import com.example.demo.models.EmployeeModel;

@Repository
public interface EmployeeRepository extends JpaRepository<EmployeeModel, Integer> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from EmployeeModel e where e.ID = :id")
    Optional<EmployeeModel> findForUpdate(int id);

    boolean existsByImageUrlAndIDNot(String imageUrl, int ID);
}
