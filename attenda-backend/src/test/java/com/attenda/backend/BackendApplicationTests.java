package com.attenda.backend;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest
class BackendApplicationTests {
    @DynamicPropertySource
    static void requireDedicatedDatabase(DynamicPropertyRegistry registry) {
        AttendanceIntegrationTests.requireDedicatedDatabase(registry);
    }

	@Test
	void contextLoads() {
	}

}
