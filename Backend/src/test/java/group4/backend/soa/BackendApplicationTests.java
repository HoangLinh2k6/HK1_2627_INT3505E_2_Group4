package group4.backend.soa;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(properties = {
		"spring.jpa.hibernate.ddl-auto=none",
		"app.booking.expiry-interval-ms=3600000"
})
class BackendApplicationTests {

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		String url = System.getenv("BOOKING_TEST_MYSQL_URL");
		if (url != null && !url.isBlank()) {
			registry.add("spring.datasource.url", () -> url);
			registry.add("spring.datasource.username", () -> System.getenv("BOOKING_TEST_MYSQL_USER"));
			registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("BOOKING_TEST_MYSQL_PASSWORD", ""));
		}
	}

	@Test
	void contextLoads() {
	}

}
