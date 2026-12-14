package ru.pet.project.support;

import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.stream.Collectors;

// Создание тестовых данных прямо в базе
@Component
public class TestData {

    // bcrypt-хеш пароля "password1" (тот же, что в sql/dataset.sql)
    public static final String PASSWORD = "password1";
    public static final String PASSWORD_HASH = "$2a$10$UwAYQiM7q5w.x1aIIEPDGuCWdSqJNDHv2.rUmkh9820P8D0czXFUO";

    private final JdbcTemplate jdbc;
    private final DataSource dataSource;
    private final TransactionTemplate transaction;

    public TestData(JdbcTemplate jdbc, DataSource dataSource, TransactionTemplate transaction) {
        this.jdbc = jdbc;
        this.dataSource = dataSource;
        this.transaction = transaction;
    }

    // Загружает тестовый набор из src/test/resources/sql/dataset.sql одной транзакцией
    public void loadDataset() {
        transaction.executeWithoutResult(status ->
                new ResourceDatabasePopulator(new ClassPathResource("sql/dataset.sql")).execute(dataSource));
    }

    // Удаляет все данные пользователей. Справочник магазинов (миграция V4) остаётся
    public void clean() {
        jdbc.execute("""
                TRUNCATE users, products, links, product_links, price_history, parse_jobs, notifications
                RESTART IDENTITY CASCADE
                """);
    }

    public long user(String email) {
        return jdbc.queryForObject(
                "INSERT INTO users (email, password_hash) VALUES (?, ?) RETURNING id",
                Long.class, email, PASSWORD_HASH);
    }

    public long link(String marketplaceCode, String url) {
        return jdbc.queryForObject("""
                INSERT INTO links (marketplace_id, url)
                VALUES ((SELECT id FROM marketplaces WHERE code = ?), ?)
                RETURNING id
                """, Long.class, marketplaceCode, url);
    }

    // Товар и его ссылки вставляются одной командой
    // Отложенный триггер «от 1 до 10 ссылок» проверяет их при фиксации этой команды
    public long product(long userId, String name, String targetPrice, String status, long... linkIds) {
        String ids = Arrays.stream(linkIds).mapToObj(Long::toString).collect(Collectors.joining(","));
        return jdbc.queryForObject("""
                WITH p AS (
                    INSERT INTO products (user_id, name, target_price, status)
                    VALUES (?, ?, ?, ?)
                    RETURNING id
                ),
                pl AS (
                    INSERT INTO product_links (product_id, link_id)
                    SELECT p.id, l::bigint FROM p, unnest(string_to_array(?, ',')) AS l
                )
                SELECT id FROM p
                """, Long.class, userId, name, new BigDecimal(targetPrice), status, ids);
    }

    public long product(long userId, String name, String targetPrice, long... linkIds) {
        return product(userId, name, targetPrice, "active", linkIds);
    }

    // Замер цены. Триггер price_history_after_insert срабатывает так же, как при настоящем сборе
    public void price(long linkId, Instant capturedAt, String price) {
        jdbc.update("INSERT INTO price_history (link_id, captured_at, price) VALUES (?, ?, ?)",
                linkId, utc(capturedAt), new BigDecimal(price));
    }

    public long pendingJob(long linkId, Instant scheduledAt) {
        return jdbc.queryForObject("""
                INSERT INTO parse_jobs (link_id, scheduled_at, status, attempts)
                VALUES (?, ?, 'pending', 0)
                RETURNING id
                """, Long.class, linkId, utc(scheduledAt));
    }

    public int count(String sql, Object... args) {
        Integer value = jdbc.queryForObject(sql, Integer.class, args);
        return value == null ? 0 : value;
    }

    public BigDecimal lastPrice(long linkId) {
        return jdbc.queryForObject("SELECT last_price FROM links WHERE id = ?", BigDecimal.class, linkId);
    }

    // Instant драйвер PostgreSQL не принимает напрямую, а OffsetDateTime передаёт как timestamptz
    public static OffsetDateTime utc(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
