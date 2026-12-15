package com.finflow.dto.response;

import com.finflow.enums.Role;
import lombok.Builder;
import lombok.Getter;

import java.time.Instant;

@Getter
@Builder
public class UserSummaryResponse {
    private final Long id;
    private final String username;
    private final String email;
    private final String fullName;
    private final Role role;
    private final boolean enabled;
    private final Instant createdAt;
}
