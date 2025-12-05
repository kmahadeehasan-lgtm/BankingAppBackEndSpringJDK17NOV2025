package com.izak.demoBankManagement.service;
import com.izak.demoBankManagement.dto.*;
import com.izak.demoBankManagement.entity.Account;
import com.izak.demoBankManagement.entity.Customer;
import com.izak.demoBankManagement.entity.Transaction;
import com.izak.demoBankManagement.exception.*;
import com.izak.demoBankManagement.repository.AccountRepository;
import com.izak.demoBankManagement.repository.CustomerRepository;
import com.izak.demoBankManagement.repository.TransactionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Random;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class AccountService {

    private final AccountRepository accountRepository;
    private final CustomerRepository customerRepository;
    private final TransactionRepository transactionRepository;

    // ============================================
    // CREATE ACCOUNT
    // ============================================
    @Transactional
    public AccountResponseDTO createAccount(AccountCreateRequestDTO request) {
        log.info("Creating new account for customer: {}", request.getCustomerId());

        // 1. Validate customer exists
        Customer customer = customerRepository.findByCustomerId(request.getCustomerId())
                .orElseThrow(() -> new CustomerNotFoundException("Customer not found: " + request.getCustomerId()));

        if (customer.getStatus() != Customer.Status.ACTIVE) {
            throw new InvalidTransactionException("Cannot create account for inactive customer");
        }

        // 2. Create Account
        Account account = new Account();
        account.setAccountNumber(generateAccountNumber());
        account.setCustomer(customer);
        account.setCustomerId(customer.getCustomerId());
        account.setAccountType(request.getAccountType());
        account.setBranch(request.getBranch());
        account.setBalance(request.getBalance());
        account.setCurrency(request.getCurrency());
        account.setInterestRate(request.getInterestRate());
        account.setNomineeFirstName(request.getNomineeFirstName());
        account.setNomineeLastName(request.getNomineeLastName());
        account.setNomineeRelationship(request.getNomineeRelationship());
        account.setNomineePhone(request.getNomineePhone());
        account.setStatus(Account.Status.ACTIVE);
        account.setKycStatus(customer.getKycStatus() == Customer.KycStatus.VERIFIED ?
                Account.KycStatus.VERIFIED : Account.KycStatus.PENDING);

        account = accountRepository.save(account);

        log.info("Account created successfully: {}", account.getAccountNumber());

        return mapToResponseDTO(account);
    }

    // ============================================
    // GET ACCOUNT BY ID
    // ============================================
    public AccountResponseDTO getAccountById(Long id) {
        Account account = accountRepository.findById(id)
                .orElseThrow(() -> new AccountNotFoundException("Account not found with ID: " + id));

        return mapToResponseDTO(account);
    }

    // ============================================
    // GET ACCOUNT BY ACCOUNT NUMBER
    // ============================================
    public AccountResponseDTO getAccountByAccountNumber(String accountNumber) {
        Account account = accountRepository.findByAccountNumber(accountNumber)
                .orElseThrow(() -> new AccountNotFoundException("Account not found: " + accountNumber));

        return mapToResponseDTO(account);
    }

    // ============================================
    // GET ALL ACCOUNTS
    // ============================================
    public List<AccountListItemDTO> getAllAccounts() {
        return accountRepository.findAll().stream()
                .map(this::mapToListItemDTO)
                .collect(Collectors.toList());
    }

    // ============================================
    // GET ACCOUNTS BY CUSTOMER ID
    // ============================================
    public List<AccountListItemDTO> getAccountsByCustomerId(String customerId) {
        return accountRepository.findByCustomerId(customerId).stream()
                .map(this::mapToListItemDTO)
                .collect(Collectors.toList());
    }

    // ============================================
    // GET ACCOUNTS BY STATUS
    // ============================================
    public List<AccountListItemDTO> getAccountsByStatus(String status) {
        Account.Status accountStatus = Account.Status.valueOf(status.toUpperCase());
        return accountRepository.findByStatus(accountStatus).stream()
                .map(this::mapToListItemDTO)
                .collect(Collectors.toList());
    }

    // ============================================
    // UPDATE ACCOUNT
    // ============================================
    @Transactional
    public AccountResponseDTO updateAccount(Long id, AccountUpdateRequestDTO request) {
        log.info("Updating account with ID: {}", id);

        Account account = accountRepository.findById(id)
                .orElseThrow(() -> new AccountNotFoundException("Account not found with ID: " + id));

        // Update fields if provided
        if (request.getBranch() != null) {
            account.setBranch(request.getBranch());
        }
        if (request.getInterestRate() != null) {
            account.setInterestRate(request.getInterestRate());
        }
        if (request.getNomineeFirstName() != null) {
            account.setNomineeFirstName(request.getNomineeFirstName());
        }
        if (request.getNomineeLastName() != null) {
            account.setNomineeLastName(request.getNomineeLastName());
        }
        if (request.getNomineeRelationship() != null) {
            account.setNomineeRelationship(request.getNomineeRelationship());
        }
        if (request.getNomineePhone() != null) {
            account.setNomineePhone(request.getNomineePhone());
        }
        if (request.getStatus() != null) {
            account.setStatus(Account.Status.valueOf(request.getStatus().toUpperCase()));
        }
        if (request.getKycStatus() != null) {
            account.setKycStatus(Account.KycStatus.valueOf(request.getKycStatus().toUpperCase()));
        }

        account = accountRepository.save(account);

        log.info("Account updated successfully: {}", account.getAccountNumber());

        return mapToResponseDTO(account);
    }

    // ============================================
    // DELETE ACCOUNT (Soft Delete - Set Status to CLOSED)
    // ============================================
    @Transactional
    public void deleteAccount(Long id) {
        log.info("Closing account with ID: {}", id);

        Account account = accountRepository.findById(id)
                .orElseThrow(() -> new AccountNotFoundException("Account not found with ID: " + id));

        // Check if account has balance
        if (account.getBalance().compareTo(BigDecimal.ZERO) != 0) {
            throw new InvalidTransactionException("Cannot close account with non-zero balance. Current balance: " + account.getBalance());
        }

        // Soft delete - set status to closed
        account.setStatus(Account.Status.CLOSED);
        accountRepository.save(account);

        log.info("Account closed: {}", account.getAccountNumber());
    }

    // ============================================
    // FREEZE ACCOUNT
    // ============================================
    @Transactional
    public AccountResponseDTO freezeAccount(String accountNumber) {
        log.info("Freezing account: {}", accountNumber);

        Account account = accountRepository.findByAccountNumber(accountNumber)
                .orElseThrow(() -> new AccountNotFoundException("Account not found: " + accountNumber));

        account.setStatus(Account.Status.FROZEN);
        account = accountRepository.save(account);

        log.info("Account frozen successfully");

        return mapToResponseDTO(account);
    }

    // ============================================
    // UNFREEZE ACCOUNT
    // ============================================
    @Transactional
    public AccountResponseDTO unfreezeAccount(String accountNumber) {
        log.info("Unfreezing account: {}", accountNumber);

        Account account = accountRepository.findByAccountNumber(accountNumber)
                .orElseThrow(() -> new AccountNotFoundException("Account not found: " + accountNumber));

        if (account.getStatus() != Account.Status.FROZEN) {
            throw new InvalidTransactionException("Account is not frozen");
        }

        account.setStatus(Account.Status.ACTIVE);
        account = accountRepository.save(account);

        log.info("Account unfrozen successfully");

        return mapToResponseDTO(account);
    }

    // ============================================
    // GET ACCOUNT STATEMENT
    // ============================================
    public AccountStatementDTO getAccountStatement(AccountStatementRequestDTO request) {
        log.info("Generating statement for account: {} from {} to {}",
                request.getAccountNumber(), request.getStartDate(), request.getEndDate());

        Account account = accountRepository.findByAccountNumber(request.getAccountNumber())
                .orElseThrow(() -> new AccountNotFoundException("Account not found: " + request.getAccountNumber()));

        // Get transactions within date range
        List<Transaction> transactions = transactionRepository.findByAccountIdAndDateRange(
                account.getId(),
                request.getStartDate(),
                request.getEndDate()
        );

        // Calculate opening balance (balance before first transaction)
        BigDecimal openingBalance = account.getBalance();
        if (!transactions.isEmpty()) {
            // Work backwards from current balance
            for (Transaction txn : transactions) {
                if (txn.getFromAccount() != null && txn.getFromAccount().getId().equals(account.getId())) {
                    openingBalance = openingBalance.add(txn.getTotalAmount());
                } else if (txn.getToAccount() != null && txn.getToAccount().getId().equals(account.getId())) {
                    openingBalance = openingBalance.subtract(txn.getAmount());
                }
            }
        }

        // Calculate totals
        BigDecimal totalCredits = BigDecimal.ZERO;
        BigDecimal totalDebits = BigDecimal.ZERO;

        for (Transaction txn : transactions) {
            if (txn.getToAccount() != null && txn.getToAccount().getId().equals(account.getId())) {
                totalCredits = totalCredits.add(txn.getAmount());
            }
            if (txn.getFromAccount() != null && txn.getFromAccount().getId().equals(account.getId())) {
                totalDebits = totalDebits.add(txn.getTotalAmount());
            }
        }

        // Map transactions to DTO
        List<TransactionHistoryDTO> transactionDTOs = transactions.stream()
                .map(txn -> mapToTransactionHistoryDTO(txn, account.getAccountNumber()))
                .collect(Collectors.toList());

        // Build statement DTO
        AccountStatementDTO statement = new AccountStatementDTO();
        statement.setAccountNumber(account.getAccountNumber());
        statement.setAccountType(account.getAccountType());
        statement.setCustomerName(account.getCustomer().getFirstName() + " " + account.getCustomer().getLastName());
        statement.setCustomerEmail(account.getCustomer().getEmail());
        statement.setBranch(account.getBranch());
        statement.setStatementStartDate(request.getStartDate());
        statement.setStatementEndDate(request.getEndDate());
        statement.setOpeningBalance(openingBalance);
        statement.setClosingBalance(account.getBalance());
        statement.setTotalCredits(totalCredits);
        statement.setTotalDebits(totalDebits);
        statement.setTransactionCount(transactions.size());
        statement.setTransactions(transactionDTOs);

        return statement;
    }

    // ============================================
    // HELPER METHODS
    // ============================================

    private String generateAccountNumber() {
        String accountNumber;
        do {
            long randomNum = (long) (Math.random() * 10000000000L);
            accountNumber = "ACC0" + randomNum;
        } while (accountRepository.existsByAccountNumber(accountNumber));

        return accountNumber;
    }

    private AccountResponseDTO mapToResponseDTO(Account account) {
        AccountResponseDTO dto = new AccountResponseDTO();
        dto.setId(account.getId());
        dto.setAccountNumber(account.getAccountNumber());
        dto.setCustomerId(account.getCustomerId());
        dto.setAccountType(account.getAccountType());
        dto.setBranch(account.getBranch());
        dto.setBalance(account.getBalance());
        dto.setCurrency(account.getCurrency());
        dto.setInterestRate(account.getInterestRate());
        dto.setNomineeFirstName(account.getNomineeFirstName());
        dto.setNomineeLastName(account.getNomineeLastName());
        dto.setNomineeRelationship(account.getNomineeRelationship());
        dto.setNomineePhone(account.getNomineePhone());
        dto.setStatus(account.getStatus().name().toLowerCase());
        dto.setKycStatus(account.getKycStatus().name().toLowerCase());
        dto.setCreatedDate(account.getCreatedDate());
        dto.setLastUpdated(account.getLastUpdated());
        dto.setCustomerName(account.getCustomer().getFirstName() + " " + account.getCustomer().getLastName());
        dto.setCustomerEmail(account.getCustomer().getEmail());

        // Calculate transaction summary
        int totalTransactions = 0;
        if (account.getOutgoingTransactions() != null) {
            totalTransactions += account.getOutgoingTransactions().size();
        }
        if (account.getIncomingTransactions() != null) {
            totalTransactions += account.getIncomingTransactions().size();
        }
        dto.setTotalTransactions(totalTransactions);

        return dto;
    }

    private AccountListItemDTO mapToListItemDTO(Account account) {
        AccountListItemDTO dto = new AccountListItemDTO();
        dto.setId(account.getId());
        dto.setAccountNumber(account.getAccountNumber());
        dto.setCustomerId(account.getCustomerId());
        dto.setCustomerName(account.getCustomer().getFirstName() + " " + account.getCustomer().getLastName());
        dto.setAccountType(account.getAccountType());
        dto.setBranch(account.getBranch());
        dto.setBalance(account.getBalance());
        dto.setCurrency(account.getCurrency());
        dto.setStatus(account.getStatus().name().toLowerCase());
        dto.setKycStatus(account.getKycStatus().name().toLowerCase());
        dto.setCreatedDate(account.getCreatedDate());

        return dto;
    }

    private TransactionHistoryDTO mapToTransactionHistoryDTO(Transaction txn, String accountNumber) {
        TransactionHistoryDTO dto = new TransactionHistoryDTO();
        dto.setTransactionId(txn.getTransactionId());
        dto.setReferenceNumber(txn.getReferenceNumber());
        dto.setAccountNumber(accountNumber);

        // Determine if this is a debit or credit from the account's perspective
        boolean isDebit = txn.getFromAccountNumber().equals(accountNumber);
        dto.setTransactionType(isDebit ? "DEBIT" : "CREDIT");
        dto.setOtherAccountNumber(isDebit ? txn.getToAccountNumber() : txn.getFromAccountNumber());

        dto.setAmount(txn.getAmount());
        dto.setTransferMode(txn.getTransferMode().name());
        dto.setStatus(txn.getStatus().name().toLowerCase());
        dto.setDescription(txn.getDescription());
        dto.setTimestamp(txn.getTimestamp().toString());
        dto.setBalanceAfter(txn.getBalanceAfter());

        return dto;
    }
}