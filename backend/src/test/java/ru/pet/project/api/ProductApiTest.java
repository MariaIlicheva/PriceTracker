package ru.pet.project.api;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import ru.pet.project.support.IntegrationTest;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// ТЗ, раздел «API и права доступа»: запросы проходят через всё приложение — Spring Security, контроллер,
// сервис и настоящую базу. MockMvc вызывает приложение без запуска веб-сервера
@DisplayName("REST API товаров")
class ProductApiTest extends IntegrationTest {

    private static final String PRODUCT_JSON = """
            {"name": "Наушники", "targetPrice": 27000,
             "links": ["https://www.ozon.ru/product/naushniki-1/?utm_source=test&id=5"]}
            """;

    @Autowired
    private MockMvc mvc;

    @Test
    @DisplayName("Без входа защищённые адреса отвечают 401, без CSRF-токена изменения запрещены (403)")
    void requestsWithoutLoginOrCsrfAreRejected() throws Exception {
        mvc.perform(get("/api/v1/products"))
                .andExpect(status().isUnauthorized());

        MockHttpSession session = registerAndLogin("alice@test.ru");
        mvc.perform(post("/api/v1/products").session(session)
                        .contentType(MediaType.APPLICATION_JSON).content(PRODUCT_JSON))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Создание товара: 201, ссылка нормализована, товар есть в списке")
    void createProduct() throws Exception {
        MockHttpSession session = registerAndLogin("alice@test.ru");

        mvc.perform(post("/api/v1/products").session(session).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(PRODUCT_JSON))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Наушники"))
                .andExpect(jsonPath("$.status").value("active"))
                // без www и utm-меток, остальные параметры сохранены
                .andExpect(jsonPath("$.links[0].url").value("https://ozon.ru/product/naushniki-1/?id=5"))
                .andExpect(jsonPath("$.links[0].marketplaceCode").value("ozon"));

        mvc.perform(get("/api/v1/products").session(session))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1));
    }

    @Test
    @DisplayName("Ошибки проверки: неподдерживаемый магазин и пустой список ссылок — 400 с ошибками по полям")
    void validationErrors() throws Exception {
        MockHttpSession session = registerAndLogin("alice@test.ru");

        mvc.perform(post("/api/v1/products").session(session).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "Товар", "targetPrice": 100, "links": ["https://example.com/item"]}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors['links[0]']").exists());

        mvc.perform(post("/api/v1/products").session(session).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "Товар", "targetPrice": -5, "links": []}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.targetPrice").exists())
                .andExpect(jsonPath("$.fieldErrors.links").exists());
    }

    @Test
    @DisplayName("Чужой товар не виден: 404, как будто его нет")
    void foreignProductIsNotFound() throws Exception {
        MockHttpSession alice = registerAndLogin("alice@test.ru");
        String created = mvc.perform(post("/api/v1/products").session(alice).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(PRODUCT_JSON))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        Number productId = JsonPath.read(created, "$.id");

        MockHttpSession bob = registerAndLogin("bob@test.ru");
        mvc.perform(get("/api/v1/products/{id}", productId).session(bob))
                .andExpect(status().isNotFound());
    }

    // Регистрация и вход тем же путём, что и на сайте: JSON на /auth/register, форма на /auth/login
    private MockHttpSession registerAndLogin(String email) throws Exception {
        mvc.perform(post("/api/v1/auth/register").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"%s\", \"password\": \"password1\"}".formatted(email)))
                .andExpect(status().isCreated());

        return (MockHttpSession) mvc.perform(post("/api/v1/auth/login").with(csrf())
                        .param("email", email)
                        .param("password", "password1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email))
                .andReturn().getRequest().getSession(false);
    }
}
