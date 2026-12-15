package com.finflow.service;

import com.finflow.dto.request.DepositRequest;
import com.finflow.dto.request.TransferRequest;
import com.finflow.dto.request.WithdrawRequest;
import com.finflow.dto.response.PagedResponse;
import com.finflow.dto.response.TransactionResponse;
import com.finflow.dto.response.TransferReceiptResponse;
import com.finflow.entity.BankAccount;
import com.finflow.entity.Transaction;
import com.finflow.entity.Transfer;
import com.finflow.enums.AccountStatus;
import com.finflow.enums.TransactionStatus;
import com.finflow.enums.TransactionType;
import com.finflow.enums.TransferStatus;
import com.finflow.exception.BadRequestException;
import com.finflow.exception.DuplicateTransactionException;
import com.finflow.exception.InsufficientBalanceException;
import com.finflow.exception.InvalidAccountStateException;
import com.finflow.exception.ResourceNotFoundException;
import com.finflow.exception.UnauthorizedAccountAccessException;
import com.finflow.repository.BankAccountRepository;
import com.finflow.repository.TransactionRepository;
import com.finflow.repository.TransferRepository;
import com.finflow.security.SecurityUtils;
import com.finflow.util.ReferenceIdGenerator;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class TransactionService {

    private final BankAccountRepository bankAccountRepository;
    private final TransactionRepository transactionRepository;
    private final TransferRepository transferRepository;
    private final AccountCacheService accountCacheService;
    private final ReferenceIdGenerator referenceIdGenerator;
    private final SecurityUtils securityUtils;
    private final AuditLogService auditLogService;

    @Transactional
    public TransactionResponse deposit(DepositRequest request) {
        Long currentUserId = securityUtils.getCurrentUserId();
        boolean isAdmin = securityUtils.isAdmin();

        BankAccount account = bankAccountRepository.findByIdForUpdate(request.getAccountId())
                .orElseThrow(() -> new ResourceNotFoundException("Bank account not found with id: " + request.getAccountId()));

        enforceOwnership(account, currentUserId, isAdmin);
        ensureAccountActive(account);

        if (request.getIdempotencyKey() != null && !request.getIdempotencyKey().isBlank()) {
            Optional<Transaction> existing = transactionRepository
                    .findByIdempotencyKeyAndAccountId(request.getIdempotencyKey().trim(), account.getId());
            if (existing.isPresent()) {
                Transaction tx = existing.get();
                if (tx.getType() == TransactionType.DEPOSIT && tx.getAmount().compareTo(request.getAmount()) == 0) {
                    return toTransactionResponse(tx);
                }
                throw new DuplicateTransactionException("Idempotency key already used for a different transaction");
            }
        }

        BigDecimal newBalance = account.getBalance().add(request.getAmount());
        account.setBalance(newBalance);
        bankAccountRepository.save(account);

        Transaction transaction = Transaction.builder()
                .referenceId(referenceIdGenerator.generateTransactionReference())
                .account(account)
                .type(TransactionType.DEPOSIT)
                .amount(request.getAmount())
                .balanceAfter(newBalance)
                .status(TransactionStatus.COMPLETED)
                .description(request.getDescription() != null ? request.getDescription().trim() : "Cash deposit")
                .idempotencyKey(normalizeIdempotencyKey(request.getIdempotencyKey()))
                .build();

        Transaction saved = transactionRepository.save(transaction);
        evictCacheAfterCommit(account.getId());

        auditLogService.logFinancialEvent(
                "DEPOSIT",
                securityUtils.getCurrentUser().getUsername(),
                saved.getReferenceId(),
                account.getAccountNumber(),
                request.getAmount(),
                "COMPLETED"
        );
        return toTransactionResponse(saved);
    }

    @Transactional
    public TransactionResponse withdraw(WithdrawRequest request) {
        Long currentUserId = securityUtils.getCurrentUserId();
        boolean isAdmin = securityUtils.isAdmin();

        BankAccount account = bankAccountRepository.findByIdForUpdate(request.getAccountId())
                .orElseThrow(() -> new ResourceNotFoundException("Bank account not found with id: " + request.getAccountId()));

        enforceOwnership(account, currentUserId, isAdmin);
        ensureAccountActive(account);

        if (request.getIdempotencyKey() != null && !request.getIdempotencyKey().isBlank()) {
            Optional<Transaction> existing = transactionRepository
                    .findByIdempotencyKeyAndAccountId(request.getIdempotencyKey().trim(), account.getId());
            if (existing.isPresent()) {
                Transaction tx = existing.get();
                if (tx.getType() == TransactionType.WITHDRAWAL && tx.getAmount().compareTo(request.getAmount()) == 0) {
                    return toTransactionResponse(tx);
                }
                throw new DuplicateTransactionException("Idempotency key already used for a different transaction");
            }
        }

        if (account.getBalance().compareTo(request.getAmount()) < 0) {
            throw new InsufficientBalanceException("Insufficient balance for withdrawal");
        }

        BigDecimal newBalance = account.getBalance().subtract(request.getAmount());
        account.setBalance(newBalance);
        bankAccountRepository.save(account);

        Transaction transaction = Transaction.builder()
                .referenceId(referenceIdGenerator.generateTransactionReference())
                .account(account)
                .type(TransactionType.WITHDRAWAL)
                .amount(request.getAmount())
                .balanceAfter(newBalance)
                .status(TransactionStatus.COMPLETED)
                .description(request.getDescription() != null ? request.getDescription().trim() : "Cash withdrawal")
                .idempotencyKey(normalizeIdempotencyKey(request.getIdempotencyKey()))
                .build();

        Transaction saved = transactionRepository.save(transaction);
        evictCacheAfterCommit(account.getId());

        auditLogService.logFinancialEvent(
                "WITHDRAWAL",
                securityUtils.getCurrentUser().getUsername(),
                saved.getReferenceId(),
                account.getAccountNumber(),
                request.getAmount(),
                "COMPLETED"
        );
        return toTransactionResponse(saved);
    }

    @Transactional
    public TransferReceiptResponse transfer(TransferRequest request) {
        String fromAccNum = request.getFromAccountNumber().trim();
        String toAccNum = request.getToAccountNumber().trim();
        String idempotencyKey = request.getIdempotencyKey().trim();

        if (fromAccNum.equals(toAccNum)) {
            throw new BadRequestException("Source and destination accounts must be different");
        }

        Long currentUserId = securityUtils.getCurrentUserId();
        boolean isAdmin = securityUtils.isAdmin();

        Optional<Transfer> existingTransfer = transferRepository.findByIdempotencyKey(idempotencyKey);
        if (existingTransfer.isPresent()) {
            Transfer existing = existingTransfer.get();
            enforceOwnership(existing.getFromAccount(), currentUserId, isAdmin);
            boolean samePayload = existing.getFromAccount().getAccountNumber().equals(fromAccNum)
                    && existing.getToAccount().getAccountNumber().equals(toAccNum)
                    && existing.getAmount().compareTo(request.getAmount()) == 0;
            if (!samePayload || existing.getStatus() != TransferStatus.COMPLETED) {
                throw new DuplicateTransactionException("Duplicate transfer request with conflicting or non-completed idempotency key");
            }
            return TransferReceiptResponse.builder()
                    .transferReference(existing.getTransferReference())
                    .idempotencyKey(existing.getIdempotencyKey())
                    .fromAccountNumber(existing.getFromAccount().getAccountNumber())
                    .toAccountNumber(existing.getToAccount().getAccountNumber())
                    .amount(existing.getAmount())
                    .currency(existing.getFromAccount().getCurrency())
                    .senderBalanceAfter(existing.getFromAccount().getBalance())
                    .status(existing.getStatus())
                    .description(existing.getDescription())
                    .idempotentReplay(true)
                    .timestamp(existing.getCreatedAt())
                    .build();
        }

        // Acquire pessimistic locks in deterministic lexicographical order to prevent deadlocks
        String firstLockNumber = fromAccNum.compareTo(toAccNum) < 0 ? fromAccNum : toAccNum;
        String secondLockNumber = fromAccNum.compareTo(toAccNum) < 0 ? toAccNum : fromAccNum;

        BankAccount firstLocked = bankAccountRepository.findByAccountNumberForUpdate(firstLockNumber)
                .orElseThrow(() -> new ResourceNotFoundException("Bank account not found: " + firstLockNumber));
        BankAccount secondLocked = bankAccountRepository.findByAccountNumberForUpdate(secondLockNumber)
                .orElseThrow(() -> new ResourceNotFoundException("Bank account not found: " + secondLockNumber));

        BankAccount fromAccount = firstLocked.getAccountNumber().equals(fromAccNum) ? firstLocked : secondLocked;
        BankAccount toAccount = firstLocked.getAccountNumber().equals(toAccNum) ? firstLocked : secondLocked;

        enforceOwnership(fromAccount, currentUserId, isAdmin);
        ensureAccountActive(fromAccount);
        ensureAccountActive(toAccount);

        if (!fromAccount.getCurrency().equalsIgnoreCase(toAccount.getCurrency())) {
            throw new BadRequestException("Cross-currency transfers are not supported");
        }
        if (fromAccount.getBalance().compareTo(request.getAmount()) < 0) {
            throw new InsufficientBalanceException("Insufficient balance in source account");
        }

        BigDecimal senderNewBalance = fromAccount.getBalance().subtract(request.getAmount());
        BigDecimal receiverNewBalance = toAccount.getBalance().add(request.getAmount());

        fromAccount.setBalance(senderNewBalance);
        toAccount.setBalance(receiverNewBalance);
        bankAccountRepository.save(fromAccount);
        bankAccountRepository.save(toAccount);

        String transferRef = referenceIdGenerator.generateTransferReference();
        String description = request.getDescription() != null
                ? request.getDescription().trim()
                : "Transfer to " + toAccNum;

        Transfer transfer = Transfer.builder()
                .transferReference(transferRef)
                .idempotencyKey(idempotencyKey)
                .fromAccount(fromAccount)
                .toAccount(toAccount)
                .amount(request.getAmount())
                .status(TransferStatus.COMPLETED)
                .description(description)
                .build();
        Transfer savedTransfer = transferRepository.save(transfer);

        Transaction debitTx = Transaction.builder()
                .referenceId(referenceIdGenerator.generateTransactionReference())
                .account(fromAccount)
                .type(TransactionType.TRANSFER_DEBIT)
                .amount(request.getAmount())
                .balanceAfter(senderNewBalance)
                .status(TransactionStatus.COMPLETED)
                .description(description)
                .transfer(savedTransfer)
                .build();

        Transaction creditTx = Transaction.builder()
                .referenceId(referenceIdGenerator.generateTransactionReference())
                .account(toAccount)
                .type(TransactionType.TRANSFER_CREDIT)
                .amount(request.getAmount())
                .balanceAfter(receiverNewBalance)
                .status(TransactionStatus.COMPLETED)
                .description("Transfer from " + fromAccNum)
                .transfer(savedTransfer)
                .build();

        transactionRepository.save(debitTx);
        transactionRepository.save(creditTx);

        evictCacheAfterCommit(fromAccount.getId());
        evictCacheAfterCommit(toAccount.getId());

        auditLogService.logTransferEvent(
                securityUtils.getCurrentUser().getUsername(),
                savedTransfer.getTransferReference(),
                fromAccNum,
                toAccNum,
                request.getAmount(),
                "COMPLETED"
        );

        return TransferReceiptResponse.builder()
                .transferReference(savedTransfer.getTransferReference())
                .idempotencyKey(savedTransfer.getIdempotencyKey())
                .fromAccountNumber(fromAccNum)
                .toAccountNumber(toAccNum)
                .amount(savedTransfer.getAmount())
                .currency(fromAccount.getCurrency())
                .senderBalanceAfter(senderNewBalance)
                .status(savedTransfer.getStatus())
                .description(savedTransfer.getDescription())
                .idempotentReplay(false)
                .timestamp(savedTransfer.getCreatedAt())
                .build();
    }

    @Transactional(readOnly = true)
    public PagedResponse<TransactionResponse> getTransactionHistory(
            Long accountId,
            TransactionType type,
            TransactionStatus status,
            Pageable pageable
    ) {
        Long currentUserId = securityUtils.getCurrentUserId();
        boolean isAdmin = securityUtils.isAdmin();

        if (accountId != null && !isAdmin) {
            BankAccount account = bankAccountRepository.findById(accountId)
                    .orElseThrow(() -> new ResourceNotFoundException("Bank account not found with id: " + accountId));
            enforceOwnership(account, currentUserId, false);
        }

        Long scopedUserId = isAdmin ? null : currentUserId;
        Page<Transaction> page = transactionRepository.findHistory(scopedUserId, accountId, type, status, pageable);

        List<TransactionResponse> content = page.getContent().stream()
                .map(this::toTransactionResponse)
                .toList();

        return PagedResponse.<TransactionResponse>builder()
                .content(content)
                .page(page.getNumber())
                .size(page.getSize())
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages())
                .last(page.isLast())
                .build();
    }

    @Transactional(readOnly = true)
    public TransactionResponse getTransactionById(Long transactionId) {
        Long currentUserId = securityUtils.getCurrentUserId();
        boolean isAdmin = securityUtils.isAdmin();

        Transaction tx = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new ResourceNotFoundException("Transaction not found with id: " + transactionId));
        enforceOwnership(tx.getAccount(), currentUserId, isAdmin);
        return toTransactionResponse(tx);
    }

    private void enforceOwnership(BankAccount account, Long currentUserId, boolean isAdmin) {
        if (!isAdmin && !account.getUser().getId().equals(currentUserId)) {
            throw new UnauthorizedAccountAccessException("You are not authorized to access this bank account");
        }
    }

    private void ensureAccountActive(BankAccount account) {
        if (account.getStatus() != AccountStatus.ACTIVE) {
            throw new InvalidAccountStateException(
                    "Operation rejected: account " + account.getAccountNumber() + " is " + account.getStatus()
            );
        }
    }

    private String normalizeIdempotencyKey(String key) {
        return (key == null || key.isBlank()) ? null : key.trim();
    }

    private void evictCacheAfterCommit(Long accountId) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    accountCacheService.evictAccountAndBalance(accountId);
                }
            });
        } else {
            accountCacheService.evictAccountAndBalance(accountId);
        }
    }

    private TransactionResponse toTransactionResponse(Transaction tx) {
        return TransactionResponse.builder()
                .id(tx.getId())
                .referenceId(tx.getReferenceId())
                .accountId(tx.getAccount().getId())
                .accountNumber(tx.getAccount().getAccountNumber())
                .type(tx.getType())
                .amount(tx.getAmount())
                .balanceAfter(tx.getBalanceAfter())
                .status(tx.getStatus())
                .description(tx.getDescription())
                .transferReference(tx.getTransfer() != null ? tx.getTransfer().getTransferReference() : null)
                .createdAt(tx.getCreatedAt())
                .build();
    }
}
