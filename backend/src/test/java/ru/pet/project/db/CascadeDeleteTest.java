package ru.pet.project.db;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import ru.pet.project.support.IntegrationTest;

import static org.assertj.core.api.Assertions.assertThat;

// Каскадное удаление
// Данные — тестовый набор sql/dataset.sql
// ссылка 2001 только у товара Алисы 3001, ссылка 2002 общая у Алисы (3001) и Боба (3003)
@DisplayName("Каскадное удаление")
class CascadeDeleteTest extends IntegrationTest {

    @BeforeEach
    void loadDataset() {
        data.loadDataset();
    }

    @Test
    @DisplayName("Набор загружен: триггер обновил текущие цены ссылок по последнему замеру")
    void datasetIsLoaded() {
        assertThat(data.count("SELECT count(*) FROM users")).isEqualTo(2);
        assertThat(data.count("SELECT count(*) FROM products")).isEqualTo(3);
        assertThat(data.count("SELECT count(*) FROM price_history")).isEqualTo(7);
        assertThat(data.lastPrice(2001)).isEqualByComparingTo("30000");
        assertThat(data.lastPrice(2002)).isEqualByComparingTo("29000");
        // цены выше порогов: новых уведомлений нет, только одно старое из набора
        assertThat(data.count("SELECT count(*) FROM notifications")).isEqualTo(1);
    }

    @Test
    @DisplayName("Удаление пользователя удаляет его товары, подписки и уведомления")
    void deletingUserRemovesEverythingOfTheirs() {
        jdbc.update("DELETE FROM users WHERE id = 1001");

        assertThat(data.count("SELECT count(*) FROM products WHERE user_id = 1001")).isZero();
        assertThat(data.count("SELECT count(*) FROM product_links WHERE product_id IN (3001, 3002)")).isZero();
        assertThat(data.count("SELECT count(*) FROM notifications WHERE product_id IN (3001, 3002)")).isZero();

        // ссылки, которые были только у Алисы, удалены вместе с историей и задачами
        assertThat(data.count("SELECT count(*) FROM links WHERE id IN (2001, 2003)")).isZero();
        assertThat(data.count("SELECT count(*) FROM price_history WHERE link_id IN (2001, 2003)")).isZero();
        assertThat(data.count("SELECT count(*) FROM parse_jobs WHERE link_id IN (2001, 2003)")).isZero();

        // общая ссылка осталась у Боба вместе с историей
        assertThat(data.count("SELECT count(*) FROM links WHERE id = 2002")).isEqualTo(1);
        assertThat(data.count("SELECT count(*) FROM price_history WHERE link_id = 2002")).isEqualTo(3);
        assertThat(data.count("SELECT count(*) FROM products WHERE user_id = 1002")).isEqualTo(1);
    }

    @Test
    @DisplayName("Удаление товара удаляет ссылку, которая была только у него, с историей и задачами")
    void deletingProductRemovesItsOwnLink() {
        jdbc.update("DELETE FROM products WHERE id = 3001");

        assertThat(data.count("SELECT count(*) FROM links WHERE id = 2001")).isZero();
        assertThat(data.count("SELECT count(*) FROM price_history WHERE link_id = 2001")).isZero();
        assertThat(data.count("SELECT count(*) FROM parse_jobs WHERE link_id = 2001")).isZero();
        assertThat(data.count("SELECT count(*) FROM notifications WHERE product_id = 3001")).isZero();
    }

    @Test
    @DisplayName("Удаление товара сохраняет ссылку, которую отслеживает другой пользователь")
    void deletingProductKeepsSharedLink() {
        jdbc.update("DELETE FROM products WHERE id = 3001");

        assertThat(data.count("SELECT count(*) FROM links WHERE id = 2002")).isEqualTo(1);
        assertThat(data.count("SELECT count(*) FROM price_history WHERE link_id = 2002")).isEqualTo(3);
        assertThat(data.count("SELECT count(*) FROM product_links WHERE link_id = 2002")).isEqualTo(1);
    }
}
