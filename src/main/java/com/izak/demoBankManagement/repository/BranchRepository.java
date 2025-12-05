package com.izak.demoBankManagement.repository;

import com.izak.demoBankManagement.entity.Branch;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import java.util.Optional;
import java.util.List;

@Repository
public interface BranchRepository extends JpaRepository<Branch, Long> {
    Optional<Branch> findByBranchCode(String branchCode);
    Optional<Branch> findByIfscCode(String ifscCode);
    List<Branch> findByStatus(Branch.BranchStatus status);
    List<Branch> findByCity(String city);
    List<Branch> findByState(String state);
    boolean existsByBranchCode(String branchCode);
    boolean existsByIfscCode(String ifscCode);
}