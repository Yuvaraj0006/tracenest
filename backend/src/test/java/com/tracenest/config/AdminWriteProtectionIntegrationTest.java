package com.tracenest.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AdminWriteProtectionIntegrationTest {

    private static final String MINIMAL_OTLP_JSON = """
            {
              "resourceSpans": []
            }
            """;

    private static String serviceJson(String name) {
        return """
                {
                  "serviceName": "%s",
                  "serviceDescription": "Admin key filter verification",
                  "serviceStatus": "ACTIVE"
                }
                """.formatted(name);
    }

    @Nested
    @SpringBootTest
    @AutoConfigureMockMvc
    @ActiveProfiles("local")
    @TestPropertySource(properties = "tracenest.security.admin-api-key=")
    class WhenAdminKeyDisabled {

        @Autowired
        private MockMvc mockMvc;

        @Test
        @DisplayName("POST /v1/services succeeds without header when TRACENEST_ADMIN_API_KEY is blank")
        void allowsWritesWithoutHeaderWhenDisabled() throws Exception {
            mockMvc.perform(post("/v1/services")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(serviceJson("admin-disabled-svc")))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.serviceName").value("admin-disabled-svc"));
        }
    }

    @Nested
    @SpringBootTest
    @AutoConfigureMockMvc
    @ActiveProfiles("local")
    @TestPropertySource(properties = {
            "tracenest.security.admin-api-key=super-secret-admin-key",
            "tracenest.otlp.api-key="
    })
    class WhenAdminKeyEnabled {

        @Autowired
        private MockMvc mockMvc;

        @Test
        @DisplayName("GET endpoints remain accessible without admin key")
        void allowsReadEndpointsWithoutAdminKey() throws Exception {
            mockMvc.perform(get("/v1/services"))
                    .andExpect(status().isOk());
        }

        @Test
        @DisplayName("POST /v1/services rejects missing or wrong key with 401 and accepts valid key")
        void protectsWriteOperationsWithAdminKey() throws Exception {
            mockMvc.perform(post("/v1/services")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(serviceJson("admin-enabled-svc")))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.status").value(401));

            mockMvc.perform(post("/v1/services")
                            .header(AdminWriteApiKeyFilter.ADMIN_API_KEY_HEADER, "wrong-key")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(serviceJson("admin-enabled-svc")))
                    .andExpect(status().isUnauthorized());

            mockMvc.perform(post("/v1/services")
                            .header(AdminWriteApiKeyFilter.ADMIN_API_KEY_HEADER, "super-secret-admin-key")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(serviceJson("admin-enabled-svc")))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.serviceName").value("admin-enabled-svc"));
        }

        @Test
        @DisplayName("POST /v1/traces (OTLP) stays excluded from admin key guard")
        void excludesOtlpIngestionFromAdminKey() throws Exception {
            mockMvc.perform(post("/v1/traces")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(MINIMAL_OTLP_JSON))
                    .andExpect(status().isBadRequest()); // validated by OTLP controller (empty payload), NOT 401
        }

        @Test
        @DisplayName("POST /v1/traces/compare rejects missing admin key with 401 and proceeds with valid key")
        void protectsPostCompareWithAdminKey() throws Exception {
            String compareBody = "{\"traceA\":\"missing-a\",\"traceB\":\"missing-b\"}";

            mockMvc.perform(post("/v1/traces/compare")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(compareBody))
                    .andExpect(status().isUnauthorized());

            mockMvc.perform(post("/v1/traces/compare")
                            .header(AdminWriteApiKeyFilter.ADMIN_API_KEY_HEADER, "super-secret-admin-key")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(compareBody))
                    .andExpect(status().isNotFound()); // past auth filter into comparison lookup
        }
    }
}
