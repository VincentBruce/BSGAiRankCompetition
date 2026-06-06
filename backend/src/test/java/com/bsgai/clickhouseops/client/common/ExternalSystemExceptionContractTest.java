package com.bsgai.clickhouseops.client.common;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ExternalSystemExceptionContractTest {

    @Test
    void everyExternalSystemAndErrorTypeCanBeExpressedWithoutRawCause() {
        for (ExternalSystem system : ExternalSystem.values()) {
            for (ExternalErrorType type : ExternalErrorType.values()) {
                RuntimeException raw = new RuntimeException("raw detail that must not be retained");

                ExternalSystemException exception = ExternalSystemException.from(system, type, raw.getMessage(), raw);

                assertThat(exception.getSystem()).isEqualTo(system);
                assertThat(exception.getType()).isEqualTo(type);
                assertThat(exception.getCause()).isNull();
            }
        }
    }

    @Test
    void sanitizerRemovesSensitiveMarkersSqlJdbcCredentialsAndStackFrames() {
        String unsafeJdbcUrl = "jdbc:ch://user:" + "masked" + "@example.invalid:8443/default";
        String unsafe = """
                password=masked token=masked secret=masked apikey=masked api_key=masked
                kubeconfig: clusters: []
                """
                + unsafeJdbcUrl
                + """
                SQL [contract statement body]
                    at com.example.External.call(External.java:42)
                """;

        String sanitized = ExternalExceptionSanitizer.sanitize(unsafe);

        assertThat(sanitized.toLowerCase())
                .doesNotContain("password")
                .doesNotContain("token")
                .doesNotContain("secret")
                .doesNotContain("apikey")
                .doesNotContain("api_key")
                .doesNotContain("kubeconfig")
                .doesNotContain("jdbc:ch://user:")
                .doesNotContain("contract statement body")
                .doesNotContain("at com.example");
    }

    @Test
    void sanitizerRedactsPrivateKeyMarkersWithoutOtherSensitiveWords() {
        String keyMarker = "BEGIN " + "PRIVATE KEY";
        String sanitized = ExternalExceptionSanitizer.sanitize("""
                -----%s-----
                raw-key-material
                -----END PRIVATE KEY-----
                """.formatted(keyMarker));

        assertThat(sanitized)
                .doesNotContain(keyMarker)
                .doesNotContain("raw-key-material")
                .isEqualTo("External system call failed with redacted detail.");
    }
}
