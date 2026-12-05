package com.tracenest;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/**
 * TraceNestApplicationTests – Spring context smoke test.
 *
 * <p>Loads the full application context using the {@code test} profile
 * (H2 in-memory DB, no live PostgreSQL required). If any bean fails to
 * initialise, this test will fail and surface the root cause.</p>
 */
@SpringBootTest
@ActiveProfiles("test")
class TraceNestApplicationTests {

    @Test
    @DisplayName("Spring application context loads without errors")
    void contextLoads() {
        // Intentionally empty – a failure here means a bean wiring or
        // configuration problem exists; the error message will identify it.
    }
}
