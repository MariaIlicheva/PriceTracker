package ru.pet.project.marketplace;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// Модульный тест: без Spring и без базы, проверяет один класс
// Парсинг и отправка писем
@DisplayName("Нормализация ссылок")
class UrlNormalizerTest {

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "https://www.ozon.ru/product/123/,                      https://ozon.ru/product/123/",
            "HTTPS://WWW.OZON.RU/product/123/,                      https://ozon.ru/product/123/",
            "http://ozon.ru/product/123/,                           https://ozon.ru/product/123/",
            "ozon.ru/product/123/,                                  https://ozon.ru/product/123/",
            "https://ozon.ru/product/123/?utm_source=vk&utm_medium=cpc, https://ozon.ru/product/123/",
            "https://ozon.ru/product/123/?sku=5&utm_campaign=sale,  https://ozon.ru/product/123/?sku=5",
            "https://market.yandex.ru,                              https://market.yandex.ru/"
    })
    @DisplayName("Одна и та же страница приводится к одному адресу")
    void normalizesToSingleForm(String raw, String expected) {
        assertThat(UrlNormalizer.normalize(raw).url()).isEqualTo(expected);
    }

    @Test
    @DisplayName("Хост возвращается без www и в нижнем регистре: по нему определяется магазин")
    void returnsHost() {
        assertThat(UrlNormalizer.normalize("https://WWW.Wildberries.ru/catalog/1/detail.aspx").host())
                .isEqualTo("wildberries.ru");
    }

    @ParameterizedTest(name = "«{0}»")
    @CsvSource(delimiter = '|', value = {
            "'   '               | Ссылка не заполнена",
            "ftp://ozon.ru/file  | начинаться с https://",
            "https://            | Это не похоже на ссылку"
    })
    @DisplayName("Неверные ссылки отклоняются с понятным текстом")
    void rejectsInvalid(String raw, String message) {
        assertThatThrownBy(() -> UrlNormalizer.normalize(raw))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(message);
    }
}
