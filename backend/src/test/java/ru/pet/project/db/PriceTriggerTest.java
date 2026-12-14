package ru.pet.project.db;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import ru.pet.project.support.IntegrationTest;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// Триггеры и уведомления
@DisplayName("Триггер нового замера цены")
class PriceTriggerTest extends IntegrationTest {

    // замеры идут по порядку: каждый следующий на час позже предыдущего
    private final Instant start = Instant.now().minus(Duration.ofHours(10)).truncatedTo(ChronoUnit.SECONDS);

    private Instant hour(int n) {
        return start.plus(Duration.ofHours(n));
    }

    @Test
    @DisplayName("30 000 → 26 900 → 26 500 → 28 000 → 26 000 при пороге 27 000 дают ровно два уведомления")
    void notificationOnlyWhenPriceCrossesThresholdDownwards() {
        long user = data.user("alice@test.ru");
        long link = data.link("ozon", "https://ozon.ru/product/1/");
        data.product(user, "Наушники", "27000", link);

        String[] prices = {"30000", "26900", "26500", "28000", "26000"};
        for (int i = 0; i < prices.length; i++) {
            data.price(link, hour(i), prices[i]);
        }

        // 26500 — цена всё ещё ниже порога, повторного уведомления нет
        List<String> notified = jdbc.queryForList("SELECT price::text FROM notifications ORDER BY id", String.class);
        assertThat(notified).containsExactly("26900.00", "26000.00");
        // текущая цена ссылки — последний замер
        assertThat(data.lastPrice(link)).isEqualByComparingTo("26000");
    }

    @Test
    @DisplayName("Для товара на паузе уведомление не создаётся, но цена ссылки обновляется")
    void pausedProductIsNotNotified() {
        long user = data.user("alice@test.ru");
        long link = data.link("ozon", "https://ozon.ru/product/1/");
        data.product(user, "Наушники", "27000", "paused", link);

        data.price(link, hour(0), "30000");
        data.price(link, hour(1), "20000");

        assertThat(data.count("SELECT count(*) FROM notifications")).isZero();
        assertThat(data.lastPrice(link)).isEqualByComparingTo("20000");
    }
}
