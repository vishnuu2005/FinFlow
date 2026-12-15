package com.finflow.dto.request;

import com.finflow.enums.AccountType;
import com.finflow.validation.ValidCurrency;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateAccountRequest {

    @NotNull(message = "Account type is required")
    private AccountType accountType;

    @ValidCurrency
    @Builder.Default
    private String currency = "USD";
}
