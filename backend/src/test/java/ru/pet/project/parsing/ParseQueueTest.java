package ru.pet.project.parsing;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import ru.pet.project.support.IntegrationTest;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

// Конкурентная очередь и транзакции
// очередь задач сбора цен parse_jobs
@DisplayName("Очередь задач сбора цен")
class ParseQueueTest extends IntegrationTest {

    @Autowired
    private ParseQueue queue;

    @Test
    @DisplayName("Общая ссылка даёт одну задачу на сбор, ссылки только приостановленных товаров пропускаются")
    void enqueueCreatesOneJobPerActiveLink() {
        long shared = data.link("ym", "https://market.yandex.ru/product/1");
        long pausedOnly = data.link("ozon", "https://ozon.ru/product/2/");
        for (int i = 1; i <= 3; i++) {
            long user = data.user("user" + i + "@test.ru");
            data.product(user, "Наушники", "1000", shared);
        }
        data.product(data.user("paused@test.ru"), "Чайник", "1000", "paused", pausedOnly);
        Instant slot = Instant.now().truncatedTo(ChronoUnit.MINUTES);

        int created = queue.enqueue(slot);
        int again = queue.enqueue(slot);   // повторный запуск за тот же слот (ON CONFLICT DO NOTHING)

        assertThat(created).isEqualTo(1);
        assertThat(again).isZero();
        assertThat(data.count("SELECT count(*) FROM parse_jobs WHERE link_id = ?", shared)).isEqualTo(1);
    }

    @Test
    @DisplayName("4 параллельных обработчика: каждая из 200 задач выполнена ровно один раз (FOR UPDATE SKIP LOCKED)")
    void parallelWorkersNeverTakeTheSameJob() throws Exception {
        int jobs = 200;
        jdbc.update("""
                INSERT INTO links (marketplace_id, url)
                SELECT (SELECT id FROM marketplaces WHERE code = 'ozon'), 'https://ozon.ru/product/' || g || '/'
                FROM generate_series(1, ?) AS g
                """, jobs);
        jdbc.update("""
                INSERT INTO parse_jobs (link_id, scheduled_at, status, attempts)
                SELECT id, now() - INTERVAL '1 minute', 'pending', 0 FROM links
                """);

        Set<Long> processed = ConcurrentHashMap.newKeySet();
        AtomicInteger duplicates = new AtomicInteger();
        ExecutorService workers = Executors.newFixedThreadPool(4);
        List<Future<?>> results = new ArrayList<>();
        for (int w = 0; w < 4; w++) {
            results.add(workers.submit(() -> {
                Optional<ClaimedJob> job;
                while ((job = queue.claimNext()).isPresent()) {
                    if (!processed.add(job.get().jobId())) {
                        duplicates.incrementAndGet();
                    }
                    queue.complete(job.get().jobId(), job.get().linkId(), new BigDecimal("100"));
                }
            }));
        }
        for (Future<?> result : results) {
            result.get(60, TimeUnit.SECONDS);   // пробросит исключение из потока, если оно было
        }
        workers.shutdown();

        assertThat(duplicates.get()).isZero();
        assertThat(processed).hasSize(jobs);
        assertThat(data.count("SELECT count(*) FROM parse_jobs WHERE status = 'done'")).isEqualTo(jobs);
        assertThat(data.count("SELECT count(*) FROM price_history")).isEqualTo(jobs);
    }

    @Test
    @DisplayName("Задача, упавшая 3 раза, получает статус failed и текст ошибки")
    void jobFailsAfterThreeAttempts() {
        long link = data.link("ozon", "https://ozon.ru/product/1/");
        long job = data.pendingJob(link, Instant.now().minusSeconds(60));

        queue.fail(job, "Сайт ответил кодом 403");
        queue.fail(job, "Сайт ответил кодом 403");
        assertThat(status(job)).isEqualTo("pending");   // после двух попыток ещё повторяется

        queue.fail(job, "Сайт ответил кодом 403");
        assertThat(status(job)).isEqualTo("failed");
        assertThat(jdbc.queryForObject("SELECT error FROM parse_jobs WHERE id = ?", String.class, job))
                .isEqualTo("Сайт ответил кодом 403");
    }

    private String status(long jobId) {
        return jdbc.queryForObject("SELECT status FROM parse_jobs WHERE id = ?", String.class, jobId);
    }
}
