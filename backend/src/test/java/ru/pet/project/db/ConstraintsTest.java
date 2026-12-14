package ru.pet.project.db;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.support.TransactionTemplate;
import ru.pet.project.support.IntegrationTest;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// Ограничения целостности
// неверные данные не попадают в базу, даже если приложение их пропустило
@DisplayName("Ограничения целостности")
class ConstraintsTest extends IntegrationTest {

    @Autowired
    private TransactionTemplate transaction;

    @Test
    @DisplayName("CHECK: отрицательная цена и неизвестный статус отклоняются")
    void checkConstraintsRejectInvalidValues() {
        long user = data.user("alice@test.ru");
        long link = data.link("ozon", "https://ozon.ru/product/1/");

        assertThatThrownBy(() -> data.price(link, Instant.now(), "-1"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("price_history_price_chk");

        assertThatThrownBy(() -> data.product(user, "Товар", "100", "deleted", link))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("products_status_chk");
    }

    @Test
    @DisplayName("Почта уникальна без учёта регистра: индекс по lower(email)")
    void emailIsUniqueIgnoringCase() {
        data.user("Alice@Test.ru");

        assertThatThrownBy(() -> data.user("alice@test.ru"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("users_email_lower_uq");
    }

    @Test
    @DisplayName("Отложенный триггер: товар без ссылок не фиксируется")
    void productWithoutLinksIsRejectedAtCommit() {
        long user = data.user("alice@test.ru");

        // одна команда = одна транзакция: проверка срабатывает при её фиксации
        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO products (user_id, name, target_price) VALUES (?, 'Без ссылок', 100)", user))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("от 1 до 10 ссылок");

        assertThat(data.count("SELECT count(*) FROM products")).isZero();
    }

    @Test
    @DisplayName("Проверка отложена до COMMIT: товар и ссылку можно вставить разными командами одной транзакции")
    void linksCanBeAddedLaterInSameTransaction() {
        long user = data.user("alice@test.ru");
        long link = data.link("ozon", "https://ozon.ru/product/1/");

        transaction.executeWithoutResult(status -> {
            Long product = jdbc.queryForObject(
                    "INSERT INTO products (user_id, name, target_price) VALUES (?, 'Товар', 100) RETURNING id",
                    Long.class, user);
            // здесь у товара ещё 0 ссылок: обычный (не отложенный) триггер уже отклонил бы вставку
            jdbc.update("INSERT INTO product_links (product_id, link_id) VALUES (?, ?)", product, link);
        });

        assertThat(data.count("SELECT count(*) FROM products")).isEqualTo(1);
    }
}
