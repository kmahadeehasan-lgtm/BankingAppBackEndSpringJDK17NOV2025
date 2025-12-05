package com.izak.demoBankManagement.repository;

import com.izak.demoBankManagement.entity.DPS;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import java.util.Optional;
import java.util.List;

@Repository
public interface DPSRepository extends JpaRepository<DPS, Long> {
    Optional<DPS> findByDpsNumber(String dpsNumber);
    List<DPS> findByCustomerId(String customerId);
    List<DPS> findByStatus(DPS.DPSStatus status);
    List<DPS> findByBranchId(Long branchId);
    boolean existsByDpsNumber(String dpsNumber);
}
