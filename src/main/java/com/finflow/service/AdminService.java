package com.finflow.service;

import com.finflow.dto.request.AccountStatusUpdateRequest;
import com.finflow.dto.response.AccountResponse;
import com.finflow.dto.response.PagedResponse;
import com.finflow.dto.response.UserSummaryResponse;
import com.finflow.entity.BankAccount;
import com.finflow.entity.User;
import com.finflow.exception.ResourceNotFoundException;
import com.finflow.repository.BankAccountRepository;
import com.finflow.repository.UserRepository;
import com.finflow.security.SecurityUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

@Service
@RequiredArgsConstructor
public class AdminService {

    private final UserRepository userRepository;
    private final BankAccountRepository bankAccountRepository;
    private final AccountService accountService;
    private final AuthService authService;
    private final AccountCacheService accountCacheService;
    private final SecurityUtils securityUtils;
    private final AuditLogService auditLogService;

    @Transactional(readOnly = true)
    public PagedResponse<UserSummaryResponse> getAllUsers(Pageable pageable) {
        Page<User> page = userRepository.findAll(pageable);
        List<UserSummaryResponse> content = page.getContent().stream()
                .map(authService::toUserSummary)
                .toList();
        return PagedResponse.<UserSummaryResponse>builder()
                .content(content)
                .page(page.getNumber())
                .size(page.getSize())
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages())
                .last(page.isLast())
                .build();
    }

    @Transactional(readOnly = true)
    public PagedResponse<AccountResponse> getAllAccounts(Pageable pageable) {
        Page<BankAccount> page = bankAccountRepository.findAll(pageable);
        List<AccountResponse> content = page.getContent().stream()
                .map(accountService::toAccountResponse)
                .toList();
        return PagedResponse.<AccountResponse>builder()
                .content(content)
                .page(page.getNumber())
                .size(page.getSize())
                .totalElements(page.getTotalElements())
                .totalPages(page.getTotalPages())
                .last(page.isLast())
                .build();
    }

    @Transactional
    public AccountResponse updateAccountStatus(Long accountId, AccountStatusUpdateRequest request) {
        BankAccount account = bankAccountRepository.findByIdForUpdate(accountId)
                .orElseThrow(() -> new ResourceNotFoundException("Bank account not found with id: " + accountId));

        account.setStatus(request.getStatus());
        BankAccount saved = bankAccountRepository.save(account);
        accountCacheService.evictAccountAndBalance(accountId);

        auditLogService.logFinancialEvent(
                "ACCOUNT_STATUS_UPDATED_" + request.getStatus().name(),
                securityUtils.getCurrentUser().getUsername(),
                saved.getAccountNumber(),
                saved.getAccountNumber(),
                BigDecimal.ZERO,
                "SUCCESS"
        );
        return accountService.toAccountResponse(saved);
    }
}
