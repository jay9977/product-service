package com.jay.productservice.product;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jay.productservice.common.ResourceNotFoundException;
import com.jay.productservice.item.ItemService;
import com.jay.productservice.item.dto.ItemRequest;
import com.jay.productservice.item.dto.ItemResponse;
import com.jay.productservice.product.dto.ProductRequest;
import com.jay.productservice.product.dto.ProductResponse;
import com.jay.productservice.security.JwtService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Web-layer test: routing, status codes, serialisation and bean validation.
 * The security rules are covered end to end in ProductApiIntegrationTest, so the
 * filter chain is switched off here to keep these cases focused.
 */
@WebMvcTest(ProductController.class)
@AutoConfigureMockMvc(addFilters = false)
class ProductControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private ProductService productService;

    @MockitoBean
    private ItemService itemService;

    /**
     * The slice picks up JwtAuthenticationFilter because it is a servlet filter,
     * so its collaborator has to exist even though the chain is switched off.
     */
    @MockitoBean
    private JwtService jwtService;

    private static ProductResponse sampleProduct() {
        return new ProductResponse(1L, "Keyboard", "alice", Instant.parse("2024-01-01T10:00:00Z"), null, null);
    }

    @Test
    void returnsPagedProducts() throws Exception {
        when(productService.findAll(any(), any()))
                .thenReturn(new PageImpl<>(List.of(sampleProduct()), PageRequest.of(0, 20), 1));

        mockMvc.perform(get("/api/v1/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(1))
                .andExpect(jsonPath("$.content[0].productName").value("Keyboard"))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(20))
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.first").value(true))
                .andExpect(jsonPath("$.last").value(true));
    }

    @Test
    @DisplayName("the search parameter is passed through to the service")
    void forwardsSearchParameter() throws Exception {
        when(productService.findAll(eq("key"), any()))
                .thenReturn(new PageImpl<>(List.of(), PageRequest.of(0, 20), 0));

        mockMvc.perform(get("/api/v1/products").param("search", "key"))
                .andExpect(status().isOk());

        verify(productService).findAll(eq("key"), any());
    }

    @Test
    void returnsSingleProduct() throws Exception {
        when(productService.findById(1L)).thenReturn(sampleProduct());

        mockMvc.perform(get("/api/v1/products/1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.productName").value("Keyboard"))
                .andExpect(jsonPath("$.createdBy").value("alice"));
    }

    @Test
    @DisplayName("an unknown id produces the standard 404 error body")
    void returnsNotFoundForUnknownProduct() throws Exception {
        when(productService.findById(99L)).thenThrow(new ResourceNotFoundException("Product", 99L));

        mockMvc.perform(get("/api/v1/products/99"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.message").value("Product with id 99 was not found"))
                .andExpect(jsonPath("$.path").value("/api/v1/products/99"))
                .andExpect(jsonPath("$.timestamp").exists());
    }

    @Test
    @DisplayName("a non-numeric id is a 400 rather than a 500")
    void rejectsNonNumericId() throws Exception {
        mockMvc.perform(get("/api/v1/products/abc"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    void createsProductAndReturnsLocationHeader() throws Exception {
        when(productService.create(any())).thenReturn(sampleProduct());

        mockMvc.perform(post("/api/v1/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ProductRequest("Keyboard"))))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", "http://localhost/api/v1/products/1"))
                .andExpect(jsonPath("$.id").value(1));
    }

    @Test
    @DisplayName("a blank product name is rejected with per-field detail")
    void rejectsBlankProductName() throws Exception {
        mockMvc.perform(post("/api/v1/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ProductRequest("   "))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Request validation failed"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("productName"));

        verify(productService, never()).create(any());
    }

    @Test
    void rejectsMalformedJson() throws Exception {
        mockMvc.perform(post("/api/v1/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"productName\":"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Malformed JSON request body"));
    }

    @Test
    @DisplayName("an unexpected failure becomes a 500 that leaks nothing about the internals")
    void hidesInternalDetailOnUnexpectedFailure() throws Exception {
        when(productService.findById(1L))
                .thenThrow(new IllegalStateException("connection pool exhausted at com.zaxxer.hikari"));

        mockMvc.perform(get("/api/v1/products/1"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message").value("An unexpected error occurred"))
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("hikari"))));
    }

    @Test
    void updatesProduct() throws Exception {
        when(productService.update(eq(1L), any())).thenReturn(sampleProduct());

        mockMvc.perform(put("/api/v1/products/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ProductRequest("Keyboard"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(1));
    }

    @Test
    void deletesProductWithNoContent() throws Exception {
        mockMvc.perform(delete("/api/v1/products/1"))
                .andExpect(status().isNoContent());

        verify(productService).delete(1L);
    }

    @Test
    void returnsNotFoundWhenDeletingUnknownProduct() throws Exception {
        doThrow(new ResourceNotFoundException("Product", 99L)).when(productService).delete(99L);

        mockMvc.perform(delete("/api/v1/products/99"))
                .andExpect(status().isNotFound());
    }

    @Test
    void returnsPagedItemsForProduct() throws Exception {
        when(itemService.findByProduct(eq(1L), any()))
                .thenReturn(new PageImpl<>(List.of(new ItemResponse(5L, 1L, 12)), PageRequest.of(0, 20), 1));

        mockMvc.perform(get("/api/v1/products/1/items"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].id").value(5))
                .andExpect(jsonPath("$.content[0].productId").value(1))
                .andExpect(jsonPath("$.content[0].quantity").value(12))
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void addsItemToProduct() throws Exception {
        when(itemService.addToProduct(eq(1L), any())).thenReturn(new ItemResponse(5L, 1L, 12));

        mockMvc.perform(post("/api/v1/products/1/items")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ItemRequest(12))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.quantity").value(12));
    }

    @Test
    void rejectsNegativeItemQuantity() throws Exception {
        mockMvc.perform(post("/api/v1/products/1/items")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new ItemRequest(-1))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("quantity"));

        verify(itemService, never()).addToProduct(any(), any());
    }
}
