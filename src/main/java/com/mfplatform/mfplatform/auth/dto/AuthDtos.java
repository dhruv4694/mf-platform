package com.mfplatform.mfplatform.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public class AuthDtos {

    public record LoginRequest(
            @NotBlank String username,
            @NotBlank String password
    ) {}

    public record RefreshRequest(
            @NotBlank String refreshToken
    ) {}

    public record LoginResponse(
            String accessToken,
            String refreshToken
    ) {}

    public record InvestorSignupRequest(
            @NotBlank String name,
            @Email @NotBlank String email,
            @NotBlank
            @Pattern(regexp = "[A-Za-z]{5}[0-9]{4}[A-Za-z]",
                     message = "PAN must be 10 characters in the format AAAAA9999A")
            String panNumber,
            Long distributorId,
            @NotBlank String username,
            @NotBlank @Size(min = 8, message = "Password must be at least 8 characters") String password
    ) {}
}
