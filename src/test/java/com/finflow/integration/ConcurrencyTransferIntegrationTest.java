package com.finflow.integration;

import com.finflow.dto.request.TransferRequest;
import com.finflow.entity.BankAccount;
import com.finflow.entity.User;
import com.finflow.enums.AccountStatus;
import com.finflow.enums.AccountType;
import com.finflow.enums.Role;
import com.finflow.exception.InsufficientBalanceException;
import com.finflow.repository.BankAccountRepository;
import com.finflow.repository.UserRepository;
import com.finflow.security.CustomUserDetails;
import com.finflow.service.TransactionService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class ConcurrencyTransferIntegrationTest {

    @Autowired
    private TransactionService transactionService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private BankAccountRepository bankAccountRepository;

    @Test
    void concurrentTransfers_PreventDoubleSpendingAndMaintainExactBalances() throws Exception {
        User sender = userRepository.save(User.builder()
                .username("concurrent_sender")
                .email("csender@finflow.local")
                .password("encoded")
                .fullName("Concurrent Sender")
                .role(Role.CUSTOMER)
                .enabled(true)
                .build());

        User receiver = userRepository.save(User.builder()
                .username("concurrent_receiver")
                .email("creceiver@finflow.local")
                .password("encoded")
                .fullName("Concurrent Receiver")
                .role(Role.CUSTOMER)
                .enabled(true)
                .build());

        BankAccount fromAccount = bankAccountRepository.save(BankAccount.builder()
                .accountNumber("40999900000001")
                .user(sender)
                .accountType(AccountType.SAVINGS)
                .status(AccountStatus.ACTIVE)
                .balance(new BigDecimal("600.0000"))
                .currency("USD")
                .build());

        BankAccount toAccount = bankAccountRepository.save(BankAccount.builder()
                .accountNumber("40999900000002")
                .user(receiver)
                .accountType(AccountType.CURRENT)
                .status(AccountStatus.ACTIVE)
                .balance(BigDecimal.ZERO)
                .currency("USD")
                .build());

        int threadCount = 10;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch readyLatch = new CountDownLatch(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);

        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger insufficientCount = new AtomicInteger(0);
        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < threadCount; i++) {
            final int index = i;
            Callable<Void> task = () -> {
                CustomUserDetails principal = new CustomUserDetails(sender);
                SecurityContextHolder.getContext().setAuthentication(
                        new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities())
                );
                try {
                    readyLatch.countDown();
                    startLatch.await();

                    transactionService.transfer(TransferRequest.builder()
                            .fromAccountNumber(fromAccount.getAccountNumber())
                            .toAccountNumber(toAccount.getAccountNumber())
                            .amount(new BigDecimal("100.00"))
                            .idempotencyKey("concurrent-key-" + index)
                            .description("Concurrent transfer #" + index)
                            .build());
                    successCount.incrementAndGet();
                } catch (InsufficientBalanceException ex) {
                    insufficientCount.incrementAndGet();
                } finally {
                    SecurityContextHolder.clearContext();
                }
                return null;
            };
            futures.add(executor.submit(task));
        }

        readyLatch.await();
        startLatch.countDown();

        for (Future<?> future : futures) {
            future.get();
        }
        executor.shutdown();

        BankAccount updatedFrom = bankAccountRepository.findById(fromAccount.getId()).orElseThrow();
        BankAccount updatedTo = bankAccountRepository.findById(toAccount.getId()).orElseThrow();

        assertThat(successCount.get()).isEqualTo(6);
        assertThat(insufficientCount.get()).isEqualTo(4);
        assertThat(updatedFrom.getBalance()).isEqualByComparingTo("0.0000");
        assertThat(updatedTo.getBalance()).isEqualByComparingTo("600.0000");
    }
}
