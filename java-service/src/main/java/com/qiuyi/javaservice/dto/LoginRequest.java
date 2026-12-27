package com.qiuyi.javaservice.dto;

import jakarta.validation.constraints.NotBlank;

public record LoginRequest(
        @NotBlank String tenantName,
        @NotBlank String username,
        @NotBlank String password
) {
}