package com.izak.demoBankManagement.controller;
//package com.izak.demoBankManagement.controller;

import com.izak.demoBankManagement.dto.*;
import com.izak.demoBankManagement.service.TransactionService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/transactions")
@RequiredArgsConstructor
@Validated
@Slf4j
@CrossOrigin(origins = "http://localhost:4200") // Allow Angular app
public class TransactionController {

    private final TransactionService transactionService;


    @PostMapping("/transfer")
    public ResponseEntity<ApiResponse<TransactionResponseDTO>> transferFunds(
            @Valid @RequestBody TransferRequestDTO request) {

        log.info("Transfer request received: {} -> {}, Amount: {}",
                request.getFromAccountNumber(),
                request.getToAccountNumber(),
                request.getAmount());

        try {
            TransactionResponseDTO response = transactionService.transferFunds(request);
            return ResponseEntity
                    .status(HttpStatus.CREATED)
                    .body(ApiResponse.success("Fund transfer completed successfully", response));
        } catch (Exception ex) {
            log.error("Transfer failed: {}", ex.getMessage());
            throw ex; // Let GlobalExceptionHandler handle it
        }
    }


    @PostMapping("/deposit")
    public ResponseEntity<ApiResponse<TransactionResponseDTO>> depositMoney(
            @Valid @RequestBody DepositRequestDTO request) {

        log.info("Deposit request received: Account {}, Amount: {}",
                request.getAccountNumber(),
                request.getAmount());

        try {
            TransactionResponseDTO response = transactionService.depositMoney(request);
            return ResponseEntity
                    .status(HttpStatus.CREATED)
                    .body(ApiResponse.success("Deposit completed successfully", response));
        } catch (Exception ex) {
            log.error("Deposit failed: {}", ex.getMessage());
            throw ex;
        }
    }


    @PostMapping("/withdraw")
    public ResponseEntity<ApiResponse<TransactionResponseDTO>> withdrawMoney(
            @Valid @RequestBody WithdrawRequestDTO request) {

        log.info("Withdrawal request received: Account {}, Amount: {}",
                request.getAccountNumber(),
                request.getAmount());

        try {
            TransactionResponseDTO response = transactionService.withdrawMoney(request);
            return ResponseEntity
                    .status(HttpStatus.CREATED)
                    .body(ApiResponse.success("Withdrawal completed successfully", response));
        } catch (Exception ex) {
            log.error("Withdrawal failed: {}", ex.getMessage());
            throw ex;
        }
    }


    @GetMapping("/balance/{accountNumber}")
    public ResponseEntity<ApiResponse<AccountBalanceDTO>> getAccountBalance(
            @PathVariable String accountNumber) {

        log.info("Balance inquiry for account: {}", accountNumber);

        AccountBalanceDTO balance = transactionService.getAccountBalance(accountNumber);
        return ResponseEntity
                .ok(ApiResponse.success("Balance retrieved successfully", balance));
    }


    @GetMapping("/health")
    public ResponseEntity<ApiResponse<String>> healthCheck() {
        return ResponseEntity.ok(ApiResponse.success("Transaction service is running", "OK"));
    }
}
