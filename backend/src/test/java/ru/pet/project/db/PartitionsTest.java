package ru.pet.project.db;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import ru.pet.project.support.IntegrationTest;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

// Секционирование и производительность
@DisplayName("Секции истории цен")
class PartitionsTest extends IntegrationTest {

    private static final DateTimeFormatter SUFFIX = DateTimeFormatter.ofPattern("yyyyMMdd");

    @Test
    @DisplayName("Обслуживание создаёт секции на неделю вперёд и удаляет секции старше 30 дней, свежие данные остаются")
    void maintenanceCreatesFutureAndDropsOldPartitions() {
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        long link = data.link("ozon", "https://ozon.ru/product/1/");

        // старые секции за 45–40 дней назад и замер в одной из них
        jdbc.queryForObject("SELECT create_price_history_partitions(?, ?)", Integer.class,
                today.minusDays(45), today.minusDays(40));
        data.price(link, Instant.now().minus(Duration.ofDays(42)), "100");
        // замер 10 дней назад должен пережить обслуживание
        data.price(link, Instant.now().minus(Duration.ofDays(10)), "200");

        Map<String, Object> result = jdbc.queryForMap("SELECT * FROM maintain_price_history_partitions()");

        assertThat((Integer) result.get("partitions_dropped")).isGreaterThanOrEqualTo(6);
        assertThat(partitionExists(today.minusDays(42))).isFalse();
        assertThat(partitionExists(today.plusDays(7))).isTrue();
        List<String> prices = jdbc.queryForList(
                "SELECT price::text FROM price_history WHERE link_id = ?", String.class, link);
        assertThat(prices).containsExactly("200.00");
    }

    @Test
    @DisplayName("Запрос графика за неделю читает только секции этой недели (partition pruning)")
    void weekQueryReadsOnlyWeekPartitions() {
        Instant to = Instant.now();
        Instant from = to.minus(Duration.ofDays(7));

        // тот же запрос, что строит PriceHistoryRepository для графика
        List<String> plan = jdbc.queryForList("""
                EXPLAIN SELECT * FROM price_history
                WHERE link_id IN (1) AND captured_at BETWEEN '%s' AND '%s'
                ORDER BY captured_at
                """.formatted(from, to), String.class);

        long scanned = Pattern.compile("price_history_p\\d{8}").matcher(String.join("\n", plan))
                .results().map(m -> m.group()).distinct().count();
        int total = data.count("SELECT count(*) FROM pg_inherits WHERE inhparent = 'price_history'::regclass");

        assertThat(total).isGreaterThan(30);
        assertThat(scanned).as("секций в плане из %d", total).isBetween(1L, 8L);
    }

    private boolean partitionExists(LocalDate day) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT to_regclass(?) IS NOT NULL", Boolean.class, "price_history_p" + day.format(SUFFIX)));
    }
}
