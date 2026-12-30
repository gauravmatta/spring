package com.springimplant;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

// the context must load without a running database, so skip the Flyway migrations here
@SpringBootTest
@TestPropertySource(properties = "spring.flyway.enabled=false")
class RadioJockeyApplicationTests {

    @Test
    void contextLoads() {
    }
}
