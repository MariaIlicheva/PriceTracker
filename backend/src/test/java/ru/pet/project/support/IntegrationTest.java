package ru.pet.project.support;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

// Базовый класс интеграционных тестов
// (поднимает приложение целиком и подключает его к настоящему PostgreSQL 16)

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class IntegrationTest {

    private static final String EXTERNAL_DB_URL = System.getenv("TEST_DB_URL");

    // Один контейнер на все тестовые классы
    // останавливать его не нужно: после прогона Testcontainers удалит его сам
    private static final PostgreSQLContainer<?> POSTGRES = startPostgres();

    @Autowired
    protected JdbcTemplate jdbc;

    @Autowired
    protected TestData data;

    private static PostgreSQLContainer<?> startPostgres() {
        if (EXTERNAL_DB_URL != null) {
            return null;
        }
        PostgreSQLContainer<?> container = new PostgreSQLContainer<>(DockerImageName.parse("postgres:16"));
        container.start();
        return container;
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        if (POSTGRES != null) {
            registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
            registry.add("spring.datasource.username", POSTGRES::getUsername);
            registry.add("spring.datasource.password", POSTGRES::getPassword);
        } else {
            registry.add("spring.datasource.url", () -> EXTERNAL_DB_URL);
            registry.add("spring.datasource.username", () -> envOrDefault("TEST_DB_USER", "postgres"));
            registry.add("spring.datasource.password", () -> envOrDefault("TEST_DB_PASSWORD", ""));
        }
    }

    @BeforeEach
    void cleanDatabase() {
        data.clean();
    }

    private static String envOrDefault(String name, String defaultValue) {
        String value = System.getenv(name);
        return value == null ? defaultValue : value;
    }
}
