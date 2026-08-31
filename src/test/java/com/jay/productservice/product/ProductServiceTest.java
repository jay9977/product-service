package com.jay.productservice.product;

import com.jay.productservice.common.DuplicateResourceException;
import com.jay.productservice.common.ResourceNotFoundException;
import com.jay.productservice.product.dto.ProductRequest;
import com.jay.productservice.product.dto.ProductResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProductServiceTest {

    @Mock
    private ProductRepository productRepository;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @InjectMocks
    private ProductService productService;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("listing without a search term reads the unfiltered page")
    void listsAllProductsWhenNoSearchTermGiven() {
        Pageable pageable = PageRequest.of(0, 20);
        Page<Product> page = new PageImpl<>(List.of(new Product("Keyboard")));
        when(productRepository.findAll(pageable)).thenReturn(page);

        Page<ProductResponse> result = productService.findAll(null, pageable);

        assertThat(result.getContent()).singleElement()
                .extracting(ProductResponse::productName).isEqualTo("Keyboard");
        verify(productRepository, never()).findByProductNameContainingIgnoreCase(anyString(), any());
    }

    @Test
    @DisplayName("a blank search term is treated as no search term")
    void ignoresBlankSearchTerm() {
        Pageable pageable = PageRequest.of(0, 20);
        when(productRepository.findAll(pageable)).thenReturn(Page.empty(pageable));

        productService.findAll("   ", pageable);

        verify(productRepository).findAll(pageable);
        verify(productRepository, never()).findByProductNameContainingIgnoreCase(anyString(), any());
    }

    @Test
    @DisplayName("a search term is trimmed before it reaches the repository")
    void trimsSearchTerm() {
        Pageable pageable = PageRequest.of(0, 20);
        when(productRepository.findByProductNameContainingIgnoreCase("mouse", pageable))
                .thenReturn(Page.empty(pageable));

        productService.findAll("  mouse  ", pageable);

        verify(productRepository).findByProductNameContainingIgnoreCase("mouse", pageable);
    }

    @Test
    void returnsProductById() {
        when(productRepository.findById(7L)).thenReturn(Optional.of(new Product("Monitor")));

        ProductResponse result = productService.findById(7L);

        assertThat(result.productName()).isEqualTo("Monitor");
    }

    @Test
    void throwsWhenProductIdIsUnknown() {
        when(productRepository.findById(99L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> productService.findById(99L))
                .isInstanceOf(ResourceNotFoundException.class)
                .hasMessageContaining("99");
    }

    @Test
    @DisplayName("creating a product trims the name and publishes a CREATED event")
    void createsProductAndPublishesEvent() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("alice", null, List.of()));
        when(productRepository.existsByProductNameIgnoreCase("Webcam")).thenReturn(false);
        when(productRepository.save(any(Product.class))).thenAnswer(call -> call.getArgument(0));

        ProductResponse result = productService.create(new ProductRequest("  Webcam  "));

        assertThat(result.productName()).isEqualTo("Webcam");

        ArgumentCaptor<ProductChangedEvent> captor = ArgumentCaptor.forClass(ProductChangedEvent.class);
        verify(eventPublisher).publishEvent(captor.capture());
        assertThat(captor.getValue().action()).isEqualTo(ProductChangedEvent.Action.CREATED);
        assertThat(captor.getValue().actor()).isEqualTo("alice");
    }

    @Test
    void rejectsDuplicateProductNameOnCreate() {
        when(productRepository.existsByProductNameIgnoreCase("Webcam")).thenReturn(true);

        assertThatThrownBy(() -> productService.create(new ProductRequest("Webcam")))
                .isInstanceOf(DuplicateResourceException.class);

        verify(productRepository, never()).save(any());
        verify(eventPublisher, never()).publishEvent(any(ProductChangedEvent.class));
    }

    @Test
    @DisplayName("renaming a product to a different casing of its own name is allowed")
    void allowsRenameToOwnNameInDifferentCase() {
        when(productRepository.findById(1L)).thenReturn(Optional.of(new Product("Webcam")));

        ProductResponse result = productService.update(1L, new ProductRequest("WEBCAM"));

        assertThat(result.productName()).isEqualTo("WEBCAM");
        verify(productRepository, never()).existsByProductNameIgnoreCase(anyString());
    }

    @Test
    void rejectsRenameOntoAnExistingProductName() {
        when(productRepository.findById(1L)).thenReturn(Optional.of(new Product("Webcam")));
        when(productRepository.existsByProductNameIgnoreCase("Monitor")).thenReturn(true);

        assertThatThrownBy(() -> productService.update(1L, new ProductRequest("Monitor")))
                .isInstanceOf(DuplicateResourceException.class);
    }

    @Test
    void deletesProductAndPublishesEvent() {
        Product product = new Product("Webcam");
        when(productRepository.findById(4L)).thenReturn(Optional.of(product));

        productService.delete(4L);

        verify(productRepository).delete(product);
        verify(eventPublisher, times(1)).publishEvent(any(ProductChangedEvent.class));
    }

    @Test
    void doesNotDeleteWhenProductIsMissing() {
        when(productRepository.findById(4L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> productService.delete(4L))
                .isInstanceOf(ResourceNotFoundException.class);

        verify(productRepository, never()).delete(any());
    }
}
