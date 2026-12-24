package com.shubh.uber.backend.project.uber;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

// Runs against a PostGIS Testcontainer, so CI needs Docker but no local database.
// It no longer sends a real email: a test that mails someone on every build is a side effect, not a check.
@SpringBootTest
@Import(TestContainerConfiguration.class)
class UberApplicationTests {

	@Test
	void contextLoads() {
	}

}
