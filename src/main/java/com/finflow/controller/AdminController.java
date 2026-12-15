package com.finflow.controller;

import com.finflow.dto.request.AccountStatusUpdateRequest;
import com.finflow.dto.response.AccountResponse;
import com.finflow.dto.response.PagedResponse;
import com.finflow.dto.response.UserSummaryResponse;
import com.finflow.service.AdminService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
@Tag(name = "Administration", description = "Admin-only user, account, and status management endpoints")
public class AdminController {

    private final AdminService adminService;

    @GetMapping("/users")
    @Operation(summary = "List all registered users (ADMIN only)")
    public ResponseEntity<PagedResponse<UserSummaryResponse>> getAllUsers(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100), Sort.by("id").descending());
        return ResponseEntity.ok(adminService.getAllUsers(pageable));
    }

    @GetMapping("/accounts")
    @Operation(summary = "List all bank accounts (ADMIN only)")
    public ResponseEntity<PagedResponse<AccountResponse>> getAllAccounts(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100), Sort.by("id").descending());
        return ResponseEntity.ok(adminService.getAllAccounts(pageable));
    }

    @PatchMapping("/accounts/{accountId}/status")
    @Operation(summary = "Update bank account status (ACTIVE, BLOCKED, CLOSED) (ADMIN only)")
    public ResponseEntity<AccountResponse> updateAccountStatus(
            @PathVariable Long accountId,
            @Valid @RequestBody AccountStatusUpdateRequest request
    ) {
        return ResponseEntity.ok(adminService.updateAccountStatus(accountId, request));
    }
}
