package com.izak.demoBankManagement.service;

import com.izak.demoBankManagement.dto.*;
import com.izak.demoBankManagement.entity.*;
import com.izak.demoBankManagement.exception.*;
import com.izak.demoBankManagement.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class DPSService {

    private final DPSRepository dpsRepository;
    private final DPSInstallmentRepository installmentRepository;
    private final CustomerRepository customerRepository;
    private final AccountRepository accountRepository;
    private final BranchRepository branchRepository;
    private final TransactionRepository transactionRepository;

    private static final BigDecimal PENALTY_RATE = new BigDecimal("0.02"); // 2% penalty per missed installment

    @Transactional
    public DPSResponseDTO createDPS(DPSCreateRequestDTO request) {
        log.info("Creating new DPS for customer: {}", request.getCustomerId());

        Customer customer = customerRepository.findByCustomerId(request.getCustomerId())
                .orElseThrow(() -> new CustomerNotFoundException("Customer not found: " + request.getCustomerId()));

        Branch branch = branchRepository.findByBranchCode(request.getBranchCode())
                .orElseThrow(() -> new ResourceNotFoundException("Branch not found: " + request.getBranchCode()));

        Account linkedAccount = null;
        if (request.getLinkedAccountNumber() != null) {
            linkedAccount = accountRepository.findByAccountNumber(request.getLinkedAccountNumber())
                    .orElseThrow(() -> new AccountNotFoundException("Linked account not found: " + request.getLinkedAccountNumber()));
        }

        // Calculate maturity amount and maturity date
        BigDecimal maturityAmount = calculateMaturityAmount(
                request.getMonthlyInstallment(),
                request.getTenureMonths(),
                request.getInterestRate()
        );

        LocalDate startDate = LocalDate.now();
        LocalDate maturityDate = startDate.plusMonths(request.getTenureMonths());

        DPS dps = new DPS();
        dps.setDpsNumber(generateDPSNumber());
        dps.setCustomer(customer);
        dps.setCustomerId(customer.getCustomerId());
        dps.setLinkedAccount(linkedAccount);
        dps.setBranch(branch);
        dps.setMonthlyInstallment(request.getMonthlyInstallment());
        dps.setTenureMonths(request.getTenureMonths());
        dps.setInterestRate(request.getInterestRate());
        dps.setMaturityAmount(maturityAmount);
        dps.setStartDate(startDate);
        dps.setMaturityDate(maturityDate);
        dps.setNextPaymentDate(startDate.plusMonths(1));
        dps.setPendingInstallments(request.getTenureMonths());
        dps.setAutoDebitEnabled(request.getAutoDebitEnabled() != null ? request.getAutoDebitEnabled() : false);
        dps.setNomineeFirstName(request.getNomineeFirstName());
        dps.setNomineeLastName(request.getNomineeLastName());
        dps.setNomineeRelationship(request.getNomineeRelationship());
        dps.setNomineePhone(request.getNomineePhone());
        dps.setRemarks(request.getRemarks());
        dps.setStatus(DPS.DPSStatus.ACTIVE);

        dps = dpsRepository.save(dps);

        // Generate installment schedule
        generateInstallmentSchedule(dps);

        log.info("DPS created successfully: {}", dps.getDpsNumber());
        return mapToResponseDTO(dps);
    }

    @Transactional
    public TransactionResponseDTO payInstallment(DPSPaymentRequestDTO request) {
        log.info("Processing DPS payment for: {}", request.getDpsNumber());

        DPS dps = dpsRepository.findByDpsNumber(request.getDpsNumber())
                .orElseThrow(() -> new ResourceNotFoundException("DPS not found: " + request.getDpsNumber()));

        if (dps.getStatus() != DPS.DPSStatus.ACTIVE) {
            throw new InvalidTransactionException("DPS is not active");
        }

        // Find next pending installment
        List<DPSInstallment> pendingInstallments = installmentRepository
                .findByDpsIdAndStatus(dps.getId(), DPSInstallment.InstallmentStatus.PENDING);

        if (pendingInstallments.isEmpty()) {
            throw new InvalidTransactionException("No pending installments");
        }

        DPSInstallment installment = pendingInstallments.get(0);

        // Calculate penalty if overdue
        BigDecimal penalty = BigDecimal.ZERO;
        if (LocalDate.now().isAfter(installment.getDueDate())) {
            penalty = dps.getMonthlyInstallment().multiply(PENALTY_RATE);
            installment.setPenaltyAmount(penalty);
        }

        BigDecimal totalAmount = request.getAmount().add(penalty);

        // Update installment
        installment.setStatus(DPSInstallment.InstallmentStatus.PAID);
        installment.setPaymentDate(LocalDate.now());
        installment.setTotalPaid(totalAmount);
        installment.setPaymentMode(request.getPaymentMode());
        installment.setRemarks(request.getRemarks());
        installment.setTransactionId(generateTransactionId());
        installment.setReceiptNumber(generateReceiptNumber());
        installmentRepository.save(installment);

        // Update DPS
        dps.setTotalDeposited(dps.getTotalDeposited().add(request.getAmount()));
        dps.setTotalInstallmentsPaid(dps.getTotalInstallmentsPaid() + 1);
        dps.setPendingInstallments(dps.getPendingInstallments() - 1);
        dps.setLastPaymentDate(LocalDate.now());
        dps.setPenaltyAmount(dps.getPenaltyAmount().add(penalty));

        // Find next pending installment for next payment date
        List<DPSInstallment> remainingPending = installmentRepository
                .findByDpsIdAndStatus(dps.getId(), DPSInstallment.InstallmentStatus.PENDING);
        if (!remainingPending.isEmpty()) {
            dps.setNextPaymentDate(remainingPending.get(0).getDueDate());
        } else {
            dps.setNextPaymentDate(null);
            dps.setStatus(DPS.DPSStatus.MATURED);
            dps.setMaturedDate(LocalDateTime.now());
        }

        dpsRepository.save(dps);

        log.info("DPS installment paid successfully");

        // Create transaction response
        TransactionResponseDTO response = new TransactionResponseDTO();
        response.setTransactionId(installment.getTransactionId());
        response.setReferenceNumber(installment.getReceiptNumber());
        response.setAmount(request.getAmount());
        response.setTransferFee(penalty);
        response.setTotalAmount(totalAmount);
        response.setStatus("COMPLETED");
        response.setDescription("DPS Installment Payment - " + installment.getInstallmentNumber());
        response.setTimestamp(LocalDateTime.now().toString());

        return response;
    }

    public DPSStatementDTO getDPSStatement(String dpsNumber) {
        DPS dps = dpsRepository.findByDpsNumber(dpsNumber)
                .orElseThrow(() -> new ResourceNotFoundException("DPS not found: " + dpsNumber));

        List<DPSInstallment> installments = installmentRepository.findByDpsId(dps.getId());

        DPSStatementDTO statement = new DPSStatementDTO();
        statement.setDpsNumber(dps.getDpsNumber());
        statement.setCustomerName(dps.getCustomer().getFirstName() + " " + dps.getCustomer().getLastName());
        statement.setMonthlyInstallment(dps.getMonthlyInstallment());
        statement.setTotalInstallments(dps.getTenureMonths());
        statement.setPaidInstallments(dps.getTotalInstallmentsPaid());
        statement.setPendingInstallments(dps.getPendingInstallments());
        statement.setTotalDeposited(dps.getTotalDeposited());
        statement.setMaturityAmount(dps.getMaturityAmount());
        statement.setMaturityDate(dps.getMaturityDate());

        List<DPSInstallmentDTO> installmentDTOs = installments.stream()
                .map(this::mapToInstallmentDTO)
                .collect(Collectors.toList());
        statement.setInstallments(installmentDTOs);

        return statement;
    }

    @Transactional
    public DPSResponseDTO closeDPS(String dpsNumber, String reason) {
        log.info("Closing DPS: {}", dpsNumber);

        DPS dps = dpsRepository.findByDpsNumber(dpsNumber)
                .orElseThrow(() -> new ResourceNotFoundException("DPS not found: " + dpsNumber));

        if (dps.getStatus() == DPS.DPSStatus.CLOSED) {
            throw new InvalidTransactionException("DPS is already closed");
        }

        dps.setStatus(DPS.DPSStatus.CLOSED);
        dps.setClosedDate(LocalDateTime.now());
        dps.setRemarks(reason != null ? reason : dps.getRemarks());

        dpsRepository.save(dps);

        log.info("DPS closed successfully");
        return mapToResponseDTO(dps);
    }

    @Transactional
    public DPSResponseDTO matureDPS(String dpsNumber) {
        log.info("Maturing DPS: {}", dpsNumber);

        DPS dps = dpsRepository.findByDpsNumber(dpsNumber)
                .orElseThrow(() -> new ResourceNotFoundException("DPS not found: " + dpsNumber));

        if (dps.getPendingInstallments() > 0) {
            throw new InvalidTransactionException("Cannot mature DPS with pending installments");
        }

        dps.setStatus(DPS.DPSStatus.MATURED);
        dps.setMaturedDate(LocalDateTime.now());

        dpsRepository.save(dps);

        log.info("DPS matured successfully");
        return mapToResponseDTO(dps);
    }

    public DPSMaturityCalculationDTO calculateMaturity(
            BigDecimal monthlyInstallment,
            Integer tenureMonths,
            BigDecimal interestRate) {

        BigDecimal maturityAmount = calculateMaturityAmount(monthlyInstallment, tenureMonths, interestRate);
        BigDecimal totalDeposit = monthlyInstallment.multiply(new BigDecimal(tenureMonths));
        BigDecimal interestEarned = maturityAmount.subtract(totalDeposit);

        DPSMaturityCalculationDTO dto = new DPSMaturityCalculationDTO();
        dto.setMonthlyInstallment(monthlyInstallment);
        dto.setTenureMonths(tenureMonths);
        dto.setInterestRate(interestRate);
        dto.setTotalDeposit(totalDeposit);
        dto.setInterestEarned(interestEarned);
        dto.setMaturityAmount(maturityAmount);

        return dto;
    }

    public DPSResponseDTO getDPSById(Long id) {
        DPS dps = dpsRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("DPS not found with ID: " + id));
        return mapToResponseDTO(dps);
    }

    public DPSResponseDTO getDPSByNumber(String dpsNumber) {
        DPS dps = dpsRepository.findByDpsNumber(dpsNumber)
                .orElseThrow(() -> new ResourceNotFoundException("DPS not found: " + dpsNumber));
        return mapToResponseDTO(dps);
    }

    public List<DPSResponseDTO> getAllDPS() {
        return dpsRepository.findAll().stream()
                .map(this::mapToResponseDTO)
                .collect(Collectors.toList());
    }

    public List<DPSResponseDTO> getDPSByCustomerId(String customerId) {
        return dpsRepository.findByCustomerId(customerId).stream()
                .map(this::mapToResponseDTO)
                .collect(Collectors.toList());
    }

    public List<DPSResponseDTO> getDPSByBranch(Long branchId) {
        return dpsRepository.findByBranchId(branchId).stream()
                .map(this::mapToResponseDTO)
                .collect(Collectors.toList());
    }

    public List<DPSResponseDTO> getDPSByStatus(String status) {
        DPS.DPSStatus dpsStatus = DPS.DPSStatus.valueOf(status.toUpperCase());
        return dpsRepository.findByStatus(dpsStatus).stream()
                .map(this::mapToResponseDTO)
                .collect(Collectors.toList());
    }

    @Transactional
    public DPSResponseDTO updateDPS(Long id, DPSUpdateRequestDTO request) {
        DPS dps = dpsRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("DPS not found with ID: " + id));

        if (request.getLinkedAccountNumber() != null) {
            Account account = accountRepository.findByAccountNumber(request.getLinkedAccountNumber())
                    .orElseThrow(() -> new AccountNotFoundException("Account not found"));
            dps.setLinkedAccount(account);
        }
        if (request.getAutoDebitEnabled() != null) dps.setAutoDebitEnabled(request.getAutoDebitEnabled());
        if (request.getNomineeFirstName() != null) dps.setNomineeFirstName(request.getNomineeFirstName());
        if (request.getNomineeLastName() != null) dps.setNomineeLastName(request.getNomineeLastName());
        if (request.getNomineeRelationship() != null) dps.setNomineeRelationship(request.getNomineeRelationship());
        if (request.getNomineePhone() != null) dps.setNomineePhone(request.getNomineePhone());
        if (request.getRemarks() != null) dps.setRemarks(request.getRemarks());
        if (request.getStatus() != null) {
            dps.setStatus(DPS.DPSStatus.valueOf(request.getStatus().toUpperCase()));
        }

        dpsRepository.save(dps);
        return mapToResponseDTO(dps);
    }

    private void generateInstallmentSchedule(DPS dps) {
        List<DPSInstallment> installments = new ArrayList<>();
        LocalDate dueDate = dps.getStartDate().plusMonths(1);

        for (int i = 1; i <= dps.getTenureMonths(); i++) {
            DPSInstallment installment = new DPSInstallment();
            installment.setDps(dps);
            installment.setInstallmentNumber(i);
            installment.setDueDate(dueDate);
            installment.setAmount(dps.getMonthlyInstallment());
            installment.setStatus(DPSInstallment.InstallmentStatus.PENDING);
            installments.add(installment);
            dueDate = dueDate.plusMonths(1);
        }

        installmentRepository.saveAll(installments);
    }

    private BigDecimal calculateMaturityAmount(BigDecimal monthlyInstallment, Integer tenureMonths, BigDecimal interestRate) {
        // Using compound interest formula for monthly deposits
        BigDecimal monthlyRate = interestRate.divide(new BigDecimal("1200"), 10, RoundingMode.HALF_UP);
        BigDecimal onePlusRate = BigDecimal.ONE.add(monthlyRate);
        BigDecimal power = onePlusRate.pow(tenureMonths);
        BigDecimal numerator = power.subtract(BigDecimal.ONE);
        BigDecimal maturity = monthlyInstallment.multiply(numerator).divide(monthlyRate, 2, RoundingMode.HALF_UP);
        return maturity.setScale(2, RoundingMode.HALF_UP);
    }

    private String generateDPSNumber() {
        String dpsNumber;
        do {
            long randomNum = (long) (Math.random() * 10000000000L);
            dpsNumber = "DPS" + randomNum;
        } while (dpsRepository.existsByDpsNumber(dpsNumber));
        return dpsNumber;
    }

    private String generateTransactionId() {
        return "TXN" + System.currentTimeMillis();
    }

    private String generateReceiptNumber() {
        return "RCP" + System.currentTimeMillis();
    }

    private DPSResponseDTO mapToResponseDTO(DPS dps) {
        DPSResponseDTO dto = new DPSResponseDTO();
        dto.setId(dps.getId());
        dto.setDpsNumber(dps.getDpsNumber());
        dto.setCustomerId(dps.getCustomerId());
        dto.setCustomerName(dps.getCustomer().getFirstName() + " " + dps.getCustomer().getLastName());
        dto.setLinkedAccountNumber(dps.getLinkedAccount() != null ? dps.getLinkedAccount().getAccountNumber() : null);
        dto.setBranchName(dps.getBranch().getBranchName());
        dto.setMonthlyInstallment(dps.getMonthlyInstallment());
        dto.setTenureMonths(dps.getTenureMonths());
        dto.setInterestRate(dps.getInterestRate());
        dto.setMaturityAmount(dps.getMaturityAmount());
        dto.setTotalDeposited(dps.getTotalDeposited());
        dto.setTotalInstallmentsPaid(dps.getTotalInstallmentsPaid());
        dto.setPendingInstallments(dps.getPendingInstallments());
        dto.setStartDate(dps.getStartDate());
        dto.setMaturityDate(dps.getMaturityDate());
        dto.setNextPaymentDate(dps.getNextPaymentDate());
        dto.setStatus(dps.getStatus().name().toLowerCase());
        dto.setAutoDebitEnabled(dps.getAutoDebitEnabled());
        dto.setPenaltyAmount(dps.getPenaltyAmount());
        dto.setMissedInstallments(dps.getMissedInstallments());
        dto.setCurrency(dps.getCurrency());
        dto.setNomineeFirstName(dps.getNomineeFirstName());
        dto.setNomineeLastName(dps.getNomineeLastName());
        dto.setCreatedDate(dps.getCreatedDate());
        return dto;
    }

    private DPSInstallmentDTO mapToInstallmentDTO(DPSInstallment installment) {
        DPSInstallmentDTO dto = new DPSInstallmentDTO();
        dto.setInstallmentNumber(installment.getInstallmentNumber());
        dto.setDueDate(installment.getDueDate());
        dto.setPaymentDate(installment.getPaymentDate());
        dto.setAmount(installment.getAmount());
        dto.setPenaltyAmount(installment.getPenaltyAmount());
        dto.setStatus(installment.getStatus().name().toLowerCase());
        dto.setTransactionId(installment.getTransactionId());
        dto.setReceiptNumber(installment.getReceiptNumber());
        return dto;
    }
}
