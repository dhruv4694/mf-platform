package com.mfplatform.mfplatform.investor;

import com.mfplatform.mfplatform.auth.dto.AuthDtos.InvestorSignupRequest;
import com.mfplatform.mfplatform.investor.dto.InvestorDtos.AddInvestorRequest;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/** Format validation of PAN on both investor-creation request DTOs. */
class PanValidationTest {

    private final Validator validator =
            Validation.buildDefaultValidatorFactory().getValidator();

    private boolean signupHasPanError(String pan) {
        var req = new InvestorSignupRequest("Name", "a@b.com", pan, null, "user1", "password1");
        return validator.validateProperty(req, "panNumber").size() > 0;
    }

    private boolean addHasPanError(String pan) {
        var req = new AddInvestorRequest("Name", "a@b.com", pan, null, "user1", "password1");
        return validator.validateProperty(req, "panNumber").size() > 0;
    }

    @ParameterizedTest
    @ValueSource(strings = {"ABCPS1234F", "abcps1234f", "AbCpS1234f"})
    @DisplayName("valid PAN formats are accepted")
    void validPans(String pan) {
        assertThat(signupHasPanError(pan)).isFalse();
        assertThat(addHasPanError(pan)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "abc", "!!!!!!!!!!", "ABCPS1234", "ABCPS12345", "ABCPS1234FF",
            "1BCPS1234F", "ABCPSX234F", " ABCPS1234F", "ABCPS1234F "})
    @DisplayName("malformed PANs are rejected")
    void invalidPans(String pan) {
        assertThat(signupHasPanError(pan)).isTrue();
        assertThat(addHasPanError(pan)).isTrue();
    }
}
