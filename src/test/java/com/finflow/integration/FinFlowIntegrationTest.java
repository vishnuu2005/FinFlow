package com.finflow.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.finflow.dto.request.AccountStatusUpdateRequest;
import com.finflow.dto.request.CreateAccountRequest;
import com.finflow.dto.request.DepositRequest;
import com.finflow.dto.request.LoginRequest;
import com.finflow.dto.request.RefreshTokenRequest;
import com.finflow.dto.request.RegisterRequest;
import com.finflow.dto.request.TransferRequest;
import com.finflow.dto.request.WithdrawRequest;
import com.finflow.enums.AccountStatus;
import com.finflow.enums.AccountType;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class FinFlowIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void fullBankingLifecycle_EndToEnd() throws Exception {
        // 1. Unauthenticated request is rejected with 401
        mockMvc.perform(get("/api/accounts"))
                .andExpect(status().isUnauthorized());

        // 2. Register Alice & Bob
        String aliceToken = registerAndGetAccessToken("alice_it", "alice_it@finflow.local", "Alice IT");
        String bobToken = registerAndGetAccessToken("bob_it", "bob_it@finflow.local", "Bob IT");

        // 3. Customer cannot access admin endpoints (403)
        mockMvc.perform(get("/api/admin/users")
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isForbidden());

        // 4. Create accounts for Alice and Bob
        JsonNode aliceAccount = createAccount(aliceToken, AccountType.SAVINGS);
        JsonNode bobAccount = createAccount(bobToken, AccountType.CURRENT);

        long aliceAccId = aliceAccount.get("id").asLong();
        String aliceAccNum = aliceAccount.get("accountNumber").asText();
        long bobAccId = bobAccount.get("id").asLong();
        String bobAccNum = bobAccount.get("accountNumber").asText();

        // 5. Ownership check: Alice cannot view Bob's account (403)
        mockMvc.perform(get("/api/accounts/" + bobAccId)
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isForbidden());

        // 6. Negative deposit rejected (400)
        mockMvc.perform(post("/api/transactions/deposit")
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                DepositRequest.builder().accountId(aliceAccId).amount(new BigDecimal("-50.00")).build()
                        )))
                .andExpect(status().isBadRequest());

        // 7. Deposit $1000 into Alice's account
        mockMvc.perform(post("/api/transactions/deposit")
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                DepositRequest.builder()
                                        .accountId(aliceAccId)
                                        .amount(new BigDecimal("1000.00"))
                                        .description("Initial funding")
                                        .build()
                        )))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balanceAfter").value(1000.0));

        // 8. Withdraw $200 from Alice's account
        mockMvc.perform(post("/api/transactions/withdraw")
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                WithdrawRequest.builder()
                                        .accountId(aliceAccId)
                                        .amount(new BigDecimal("200.00"))
                                        .description("ATM")
                                        .build()
                        )))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balanceAfter").value(800.0));

        // 9. Withdraw exceeding balance fails (422)
        mockMvc.perform(post("/api/transactions/withdraw")
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                WithdrawRequest.builder()
                                        .accountId(aliceAccId)
                                        .amount(new BigDecimal("5000.00"))
                                        .build()
                        )))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("INSUFFICIENT_BALANCE"));

        // 10. Transfer $350 from Alice to Bob
        TransferRequest transferReq = TransferRequest.builder()
                .fromAccountNumber(aliceAccNum)
                .toAccountNumber(bobAccNum)
                .amount(new BigDecimal("350.00"))
                .idempotencyKey("it-transfer-001")
                .description("Invoice payment")
                .build();

        mockMvc.perform(post("/api/transactions/transfer")
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(transferReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"))
                .andExpect(jsonPath("$.senderBalanceAfter").value(450.0))
                .andExpect(jsonPath("$.idempotentReplay").value(false));

        // 11. Idempotent replay with same key & payload returns existing receipt without double debit
        mockMvc.perform(post("/api/transactions/transfer")
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(transferReq)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.idempotentReplay").value(true));

        // 12. Conflicting idempotency key returns 409 Conflict
        TransferRequest conflictReq = TransferRequest.builder()
                .fromAccountNumber(aliceAccNum)
                .toAccountNumber(bobAccNum)
                .amount(new BigDecimal("999.00"))
                .idempotencyKey("it-transfer-001")
                .build();

        mockMvc.perform(post("/api/transactions/transfer")
                        .header("Authorization", "Bearer " + aliceToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(conflictReq)))
                .andExpect(status().isConflict());

        // 13. Verify Bob's balance is 350.00
        mockMvc.perform(get("/api/accounts/" + bobAccId + "/balance")
                        .header("Authorization", "Bearer " + bobToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(350.0));

        // 14. Verify Alice's transaction history
        MvcResult historyRes = mockMvc.perform(get("/api/transactions/history?accountId=" + aliceAccId)
                        .header("Authorization", "Bearer " + aliceToken))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode historyJson = objectMapper.readTree(historyRes.getResponse().getContentAsString());
        assertThat(historyJson.get("totalElements").asInt()).isEqualTo(3);

        // 15. Admin login, list users, and block Bob's account
        String adminToken = loginAndGetAccessToken("admin", "Admin@12345");
        mockMvc.perform(get("/api/admin/users")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isOk());

        mockMvc.perform(patch("/api/admin/accounts/" + bobAccId + "/status")
                        .header("Authorization", "Bearer " + adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                AccountStatusUpdateRequest.builder().status(AccountStatus.BLOCKED).build()
                        )))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("BLOCKED"));

        // 16. Deposit to blocked account is rejected
        mockMvc.perform(post("/api/transactions/deposit")
                        .header("Authorization", "Bearer " + bobToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                DepositRequest.builder().accountId(bobAccId).amount(new BigDecimal("10.00")).build()
                        )))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("INVALID_ACCOUNT_STATE"));
    }

    @Test
    void refreshToken_RotatesAndRevokesOldToken() throws Exception {
        RegisterRequest reg = RegisterRequest.builder()
                .username("refresh_user")
                .email("refresh@finflow.local")
                .password("StrongPass123!")
                .fullName("Refresh User")
                .build();

        MvcResult regRes = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(reg)))
                .andExpect(status().isCreated())
                .andReturn();

        String refreshToken = objectMapper.readTree(regRes.getResponse().getContentAsString())
                .get("refreshToken").asText();

        mockMvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RefreshTokenRequest(refreshToken))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty());

        // Reusing old rotated refresh token must fail
        mockMvc.perform(post("/api/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RefreshTokenRequest(refreshToken))))
                .andExpect(status().isUnauthorized());
    }

    private String registerAndGetAccessToken(String username, String email, String fullName) throws Exception {
        RegisterRequest req = RegisterRequest.builder()
                .username(username)
                .email(email)
                .password("StrongPass123!")
                .fullName(fullName)
                .build();

        MvcResult result = mockMvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andReturn();

        return objectMapper.readTree(result.getResponse().getContentAsString()).get("accessToken").asText();
    }

    private String loginAndGetAccessToken(String username, String password) throws Exception {
        LoginRequest req = new LoginRequest(username, password);
        MvcResult result = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isOk())
                .andReturn();

        return objectMapper.readTree(result.getResponse().getContentAsString()).get("accessToken").asText();
    }

    private JsonNode createAccount(String token, AccountType type) throws Exception {
        CreateAccountRequest req = CreateAccountRequest.builder()
                .accountType(type)
                .currency("USD")
                .build();

        MvcResult result = mockMvc.perform(post("/api/accounts")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(req)))
                .andExpect(status().isCreated())
                .andReturn();

        return objectMapper.readTree(result.getResponse().getContentAsString());
    }
}
