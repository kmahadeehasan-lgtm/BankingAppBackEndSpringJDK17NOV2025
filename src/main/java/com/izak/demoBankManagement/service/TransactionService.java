package com.izak.demoBankManagement.service;

import com.izak.demoBankManagement.dto.*;
import com.izak.demoBankManagement.entity.Account;
import com.izak.demoBankManagement.entity.Transaction;
import com.izak.demoBankManagement.exception.*;
import com.izak.demoBankManagement.repository.AccountRepository;
import com.izak.demoBankManagement.repository.TransactionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.UUID;
import java.math.RoundingMode;

@Service
@RequiredArgsConstructor
@Slf4j
public class TransactionService {
    private final AccountRepository accountRepository;
    private final TransactionRepository transactionRepository;

    private static final BigDecimal NEFT_FEE = new BigDecimal("2.00");
    private static final BigDecimal HIGH_PRIORITY_FEE = new BigDecimal("7.00");
    private static final BigDecimal SERVICE_TAX_RATE = new BigDecimal("0.18"); // 18%
    private static final BigDecimal HIGH_AMOUNT_THRESHOLD = new BigDecimal("10000.00");

    // ============================================
    // FUND TRANSFER (Account to Account)
    // ============================================
    @Transactional
    public TransactionResponseDTO transferFunds(TransferRequestDTO request) {
        log.info("Processing fund transfer from {} to {}", request.getFromAccountNumber(), request.getToAccountNumber());

        // 1. Validate accounts exist and are active
        Account fromAccount = accountRepository.findByAccountNumberWithLock(request.getFromAccountNumber())
                .orElseThrow(() -> new AccountNotFoundException("Source account not found: " + request.getFromAccountNumber()));

        Account toAccount = accountRepository.findByAccountNumberWithLock(request.getToAccountNumber())
                .orElseThrow(() -> new AccountNotFoundException("Destination account not found: " + request.getToAccountNumber()));

        if (fromAccount.getStatus() != Account.Status.ACTIVE) {
            throw new AccountInactiveException("Source account is not active");
        }

        if (toAccount.getStatus() != Account.Status.ACTIVE) {
            throw new AccountInactiveException("Destination account is not active");
        }

        // 2. Calculate fees and total amount
        BigDecimal transferFee = calculateTransferFee(request);
        BigDecimal serviceTax = transferFee.multiply(SERVICE_TAX_RATE).setScale(2, BigDecimal.ROUND_HALF_UP);
        BigDecimal totalAmount = request.getAmount().add(transferFee).add(serviceTax);

        // 3. Check sufficient balance
        if (fromAccount.getBalance().compareTo(totalAmount) < 0) {
            throw new InsufficientBalanceException("Insufficient balance. Available: " + fromAccount.getBalance() + ", Required: " + totalAmount);
        }

        // 4. Perform transfer (debit from source, credit to destination)
        BigDecimal fromBalanceBefore = fromAccount.getBalance();
        BigDecimal toBalanceBefore = toAccount.getBalance();

        fromAccount.setBalance(fromAccount.getBalance().subtract(totalAmount));
        toAccount.setBalance(toAccount.getBalance().add(request.getAmount()));

        accountRepository.save(fromAccount);
        accountRepository.save(toAccount);

        // 5. Create transaction record
        Transaction transaction = new Transaction();
        transaction.setTransactionId(generateTransactionId());
        transaction.setReferenceNumber(generateReferenceNumber());
        transaction.setFromAccount(fromAccount);
        transaction.setFromAccountNumber(fromAccount.getAccountNumber());
        transaction.setToAccount(toAccount);
        transaction.setToAccountNumber(toAccount.getAccountNumber());
        transaction.setAmount(request.getAmount());
        transaction.setCurrency("USD");
        transaction.setTransferFee(transferFee);
        transaction.setServiceTax(serviceTax);
        transaction.setTotalAmount(totalAmount);
        transaction.setTransferMode(Transaction.TransferMode.valueOf(request.getTransferMode().toUpperCase()));
        transaction.setTransactionType(Transaction.TransactionType.TRANSFER);
        transaction.setTransferType(determineTransferType(request.getTransferType()));
        transaction.setStatus(Transaction.Status.COMPLETED);
        transaction.setDescription(request.getDescription());
        transaction.setRemarks(request.getRemarks());
        transaction.setBalanceBefore(fromBalanceBefore);
        transaction.setBalanceAfter(fromAccount.getBalance());
        transaction.setTimestamp(LocalDateTime.now());
        transaction.setCompletedAt(LocalDateTime.now());
        transaction.setReceiptNumber(generateReceiptNumber());
        transaction.setVerified(true);
        transaction.setFraudCheckPassed(true);
        transaction.setRequiresApproval(request.getAmount().compareTo(HIGH_AMOUNT_THRESHOLD) > 0);
        transaction.setBeneficiaryName(toAccount.getCustomer().getFirstName() + " " + toAccount.getCustomer().getLastName());
        transaction.setBeneficiaryBank("Same Bank");
        transaction.setBeneficiaryBranch(toAccount.getBranch());

        transactionRepository.save(transaction);

        log.info("Fund transfer completed successfully. Transaction ID: {}", transaction.getTransactionId());

        // 6. Return response DTO
        return mapToResponseDTO(transaction);
    }

    // ============================================
    // DEPOSIT MONEY
    // ============================================
    @Transactional
    public TransactionResponseDTO depositMoney(DepositRequestDTO request) {
        log.info("Processing deposit to account {}", request.getAccountNumber());

        // 1. Validate account
        Account account = accountRepository.findByAccountNumberWithLock(request.getAccountNumber())
                .orElseThrow(() -> new AccountNotFoundException("Account not found: " + request.getAccountNumber()));

        if (account.getStatus() != Account.Status.ACTIVE) {
            throw new AccountInactiveException("Account is not active");
        }

        // 2. Update balance (no fees for deposits)
        BigDecimal balanceBefore = account.getBalance();
        account.setBalance(account.getBalance().add(request.getAmount()));
        accountRepository.save(account);

        // 3. Create transaction record
        Transaction transaction = new Transaction();
        transaction.setTransactionId(generateTransactionId());
        transaction.setReferenceNumber(generateReferenceNumber());
        transaction.setFromAccount(null); // No source account for deposits
        transaction.setFromAccountNumber("CASH_DEPOSIT");
        transaction.setToAccount(account);
        transaction.setToAccountNumber(account.getAccountNumber());
        transaction.setAmount(request.getAmount());
        transaction.setCurrency("USD");
        transaction.setTransferFee(BigDecimal.ZERO);
        transaction.setServiceTax(BigDecimal.ZERO);
        transaction.setTotalAmount(request.getAmount());
        transaction.setTransferMode(Transaction.TransferMode.valueOf(request.getDepositMode().toUpperCase()));
        transaction.setTransactionType(Transaction.TransactionType.DEPOSIT);
        transaction.setStatus(Transaction.Status.COMPLETED);
        transaction.setDescription(request.getDescription());
        transaction.setRemarks(request.getRemarks());
        transaction.setBalanceBefore(balanceBefore);
        transaction.setBalanceAfter(account.getBalance());
        transaction.setTimestamp(LocalDateTime.now());
        transaction.setCompletedAt(LocalDateTime.now());
        transaction.setReceiptNumber(generateReceiptNumber());
        transaction.setVerified(true);
        transaction.setFraudCheckPassed(true);
        transaction.setRequiresApproval(false);

        transactionRepository.save(transaction);

        log.info("Deposit completed successfully. Transaction ID: {}", transaction.getTransactionId());

        return mapToResponseDTO(transaction);
    }

    // ============================================
    // WITHDRAW MONEY
    // ============================================
    @Transactional
    public TransactionResponseDTO withdrawMoney(WithdrawRequestDTO request) {
        log.info("Processing withdrawal from account {}", request.getAccountNumber());

        // 1. Validate account
        Account account = accountRepository.findByAccountNumberWithLock(request.getAccountNumber())
                .orElseThrow(() -> new AccountNotFoundException("Account not found: " + request.getAccountNumber()));

        if (account.getStatus() != Account.Status.ACTIVE) {
            throw new AccountInactiveException("Account is not active");
        }

        // 2. Check sufficient balance (no fees for withdrawals)
        if (account.getBalance().compareTo(request.getAmount()) < 0) {
            throw new InsufficientBalanceException("Insufficient balance. Available: " + account.getBalance() + ", Requested: " + request.getAmount());
        }

        // 3. Update balance
        BigDecimal balanceBefore = account.getBalance();
        account.setBalance(account.getBalance().subtract(request.getAmount()));
        accountRepository.save(account);

        // 4. Create transaction record
        Transaction transaction = new Transaction();
        transaction.setTransactionId(generateTransactionId());
        transaction.setReferenceNumber(generateReferenceNumber());
        transaction.setFromAccount(account);
        transaction.setFromAccountNumber(account.getAccountNumber());
        transaction.setToAccount(null); // No destination account for withdrawals
        transaction.setToAccountNumber("CASH_WITHDRAWAL");
        transaction.setAmount(request.getAmount());
        transaction.setCurrency("USD");
        transaction.setTransferFee(BigDecimal.ZERO);
        transaction.setServiceTax(BigDecimal.ZERO);
        transaction.setTotalAmount(request.getAmount());
        transaction.setTransferMode(Transaction.TransferMode.valueOf(request.getWithdrawalMode().toUpperCase()));
        transaction.setTransactionType(Transaction.TransactionType.WITHDRAWAL);
        transaction.setStatus(Transaction.Status.COMPLETED);
        transaction.setDescription(request.getDescription());
        transaction.setRemarks(request.getRemarks());
        transaction.setBalanceBefore(balanceBefore);
        transaction.setBalanceAfter(account.getBalance());
        transaction.setTimestamp(LocalDateTime.now());
        transaction.setCompletedAt(LocalDateTime.now());
        transaction.setReceiptNumber(generateReceiptNumber());
        transaction.setVerified(true);
        transaction.setFraudCheckPassed(true);
        transaction.setRequiresApproval(false);

        transactionRepository.save(transaction);

        log.info("Withdrawal completed successfully. Transaction ID: {}", transaction.getTransactionId());

        return mapToResponseDTO(transaction);
    }

    // ============================================
    // GET ACCOUNT BALANCE
    // ============================================
    public AccountBalanceDTO getAccountBalance(String accountNumber) {
        Account account = accountRepository.findByAccountNumber(accountNumber)
                .orElseThrow(() -> new AccountNotFoundException("Account not found: " + accountNumber));

        AccountBalanceDTO dto = new AccountBalanceDTO();
        dto.setAccountNumber(account.getAccountNumber());
        dto.setCustomerId(account.getCustomer().getCustomerId());
        dto.setAccountType(account.getAccountType());
        dto.setBalance(account.getBalance());
        dto.setCurrency(account.getCurrency());
        dto.setStatus(account.getStatus().name().toLowerCase());

        return dto;
    }

    // ============================================
    // HELPER METHODS
    // ============================================

    private BigDecimal calculateTransferFee(TransferRequestDTO request) {
        // High priority transfers cost more
        if ("high".equalsIgnoreCase(request.getPriority())) {
            return HIGH_PRIORITY_FEE;
        }

        // Own account transfers are free
        if ("own".equalsIgnoreCase(request.getTransferType())) {
            return BigDecimal.ZERO;
        }

        // Standard NEFT fee
        return NEFT_FEE;
    }

    private Transaction.TransferType determineTransferType(String type) {
        if (type == null) return Transaction.TransferType.OTHER;
        return "own".equalsIgnoreCase(type) ? Transaction.TransferType.OWN : Transaction.TransferType.OTHER;
    }

    private String generateTransactionId() {
        return "TXN" + System.currentTimeMillis();
    }

    private String generateReferenceNumber() {
        return "REF" + System.currentTimeMillis();
    }

    private String generateReceiptNumber() {
        return "RCP" + System.currentTimeMillis();
    }

    private TransactionResponseDTO mapToResponseDTO(Transaction transaction) {
        TransactionResponseDTO dto = new TransactionResponseDTO();
        dto.setTransactionId(transaction.getTransactionId());
        dto.setReferenceNumber(transaction.getReferenceNumber());
        dto.setFromAccountNumber(transaction.getFromAccountNumber());
        dto.setToAccountNumber(transaction.getToAccountNumber());
        dto.setAmount(transaction.getAmount());
        dto.setCurrency(transaction.getCurrency());
        dto.setTransferFee(transaction.getTransferFee());
        dto.setServiceTax(transaction.getServiceTax());
        dto.setTotalAmount(transaction.getTotalAmount());
        dto.setTransferMode(transaction.getTransferMode().name());
        dto.setTransactionType(transaction.getTransactionType().name());
        dto.setStatus(transaction.getStatus().name());
        dto.setDescription(transaction.getDescription());
        dto.setRemarks(transaction.getRemarks());
        dto.setTimestamp(transaction.getTimestamp().toString());
        dto.setCompletedAt(transaction.getCompletedAt() != null ? transaction.getCompletedAt().toString() : null);
        dto.setReceiptNumber(transaction.getReceiptNumber());
        dto.setBalanceBefore(transaction.getBalanceBefore());
        dto.setBalanceAfter(transaction.getBalanceAfter());
        dto.setBeneficiaryName(transaction.getBeneficiaryName());
        dto.setBeneficiaryBank(transaction.getBeneficiaryBank());
        dto.setFraudCheckPassed(transaction.getFraudCheckPassed());
        dto.setRequiresApproval(transaction.getRequiresApproval());

        return dto;
    }
}
