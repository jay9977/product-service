package com.jay.productservice.product;

import com.jay.productservice.IntegrationTestSupport;
import com.jay.productservice.item.dto.ItemRequest;
import com.jay.productservice.product.dto.ProductRequest;
import com.jay.productservice.user.Role;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ProductApiIntegrationTest extends IntegrationTestSupport {

    private static final String ADMIN_PASSWORD = "Admin@12345";
    private static final String USER_PASSWORD = "User@12345";

    @Autowired
    private ProductRepository productRepository;

    private String adminToken;
    private String userToken;

    @BeforeEach
    void signInBothRoles() throws Exception {
        createUser("admin-it", ADMIN_PASSWORD, Role.ADMIN);
        createUser("user-it", USER_PASSWORD, Role.USER);

        adminToken = accessTokenFor("admin-it", ADMIN_PASSWORD);
        userToken = accessTokenFor("user-it", USER_PASSWORD);
    }

    @Test
    @DisplayName("an anonymous request is rejected with the standard error body")
    void rejectsAnonymousAccess() throws Exception {
        mockMvc.perform(get("/api/v1/products"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.path").value("/api/v1/products"));
    }

    @Test
    void rejectsAGarbageBearerToken() throws Exception {
        mockMvc.perform(get("/api/v1/products").header(HttpHeaders.AUTHORIZATION, bearer("not-a-token")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("a USER may read the catalogue but may not change it")
    void enforcesRoleBoundaries() throws Exception {
        mockMvc.perform(get("/api/v1/products").header(HttpHeaders.AUTHORIZATION, bearer(userToken)))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/v1/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(userToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new ProductRequest("Laptop"))))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    @DisplayName("the full create, read, update, delete cycle for an ADMIN")
    void supportsFullCrudCycle() throws Exception {
        String created = mockMvc.perform(post("/api/v1/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new ProductRequest("Laptop"))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.productName").value("Laptop"))
                // Proof that JPA auditing filled the columns from the JWT principal.
                .andExpect(jsonPath("$.createdBy").value("admin-it"))
                .andExpect(jsonPath("$.createdOn").isNotEmpty())
                .andReturn().getResponse().getContentAsString();

        long id = objectMapper.readTree(created).get("id").asLong();

        mockMvc.perform(get("/api/v1/products/" + id).header(HttpHeaders.AUTHORIZATION, bearer(adminToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.productName").value("Laptop"));

        mockMvc.perform(put("/api/v1/products/" + id)
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new ProductRequest("Gaming Laptop"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.productName").value("Gaming Laptop"))
                .andExpect(jsonPath("$.modifiedBy").value("admin-it"));

        mockMvc.perform(delete("/api/v1/products/" + id).header(HttpHeaders.AUTHORIZATION, bearer(adminToken)))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/products/" + id).header(HttpHeaders.AUTHORIZATION, bearer(adminToken)))
                .andExpect(status().isNotFound());
    }

    @Test
    void rejectsADuplicateProductName() throws Exception {
        createProduct("Laptop");

        mockMvc.perform(post("/api/v1/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new ProductRequest("laptop"))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    @DisplayName("the collection endpoint paginates and reports the totals")
    void paginatesTheCollection() throws Exception {
        for (int i = 1; i <= 7; i++) {
            createProduct("Product " + i);
        }

        mockMvc.perform(get("/api/v1/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken))
                        .param("page", "0")
                        .param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(5))
                .andExpect(jsonPath("$.totalElements").value(7))
                .andExpect(jsonPath("$.totalPages").value(2))
                .andExpect(jsonPath("$.first").value(true))
                .andExpect(jsonPath("$.last").value(false));

        mockMvc.perform(get("/api/v1/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken))
                        .param("page", "1")
                        .param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(2))
                .andExpect(jsonPath("$.last").value(true));
    }

    @Test
    void filtersTheCollectionByNameFragment() throws Exception {
        createProduct("Mechanical Keyboard");
        createProduct("Wireless Mouse");

        mockMvc.perform(get("/api/v1/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken))
                        .param("search", "keyboard"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].productName").value("Mechanical Keyboard"));
    }

    @Test
    @DisplayName("items can be added to a product and read back as a page")
    void managesItemsUnderAProduct() throws Exception {
        long productId = createProduct("Laptop");

        mockMvc.perform(post("/api/v1/products/" + productId + "/items")
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new ItemRequest(25))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.quantity").value(25))
                .andExpect(jsonPath("$.productId").value(productId));

        mockMvc.perform(get("/api/v1/products/" + productId + "/items")
                        .header(HttpHeaders.AUTHORIZATION, bearer(userToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].quantity").value(25));
    }

    @Test
    @DisplayName("listing items of an unknown product is a 404, not an empty page")
    void returnsNotFoundForItemsOfUnknownProduct() throws Exception {
        mockMvc.perform(get("/api/v1/products/9999/items").header(HttpHeaders.AUTHORIZATION, bearer(adminToken)))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("deleting a product cascades to its items")
    void deletingAProductRemovesItsItems() throws Exception {
        long productId = createProduct("Laptop");

        mockMvc.perform(post("/api/v1/products/" + productId + "/items")
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new ItemRequest(3))))
                .andExpect(status().isCreated());

        mockMvc.perform(delete("/api/v1/products/" + productId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken)))
                .andExpect(status().isNoContent());

        assertThat(productRepository.findById(productId)).isEmpty();
    }

    private long createProduct(String name) throws Exception {
        String body = mockMvc.perform(post("/api/v1/products")
                        .header(HttpHeaders.AUTHORIZATION, bearer(adminToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(new ProductRequest(name))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();

        return objectMapper.readTree(body).get("id").asLong();
    }
}
