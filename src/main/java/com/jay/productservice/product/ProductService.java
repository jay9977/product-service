package com.jay.productservice.product;

import com.jay.productservice.common.DuplicateResourceException;
import com.jay.productservice.common.ResourceNotFoundException;
import com.jay.productservice.product.dto.ProductRequest;
import com.jay.productservice.product.dto.ProductResponse;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

@Service
@Transactional(readOnly = true)
public class ProductService {

    private final ProductRepository productRepository;
    private final ApplicationEventPublisher eventPublisher;

    public ProductService(ProductRepository productRepository, ApplicationEventPublisher eventPublisher) {
        this.productRepository = productRepository;
        this.eventPublisher = eventPublisher;
    }

    public Page<ProductResponse> findAll(String search, Pageable pageable) {
        Page<Product> products = StringUtils.hasText(search)
                ? productRepository.findByProductNameContainingIgnoreCase(search.trim(), pageable)
                : productRepository.findAll(pageable);

        return products.map(ProductResponse::from);
    }

    public ProductResponse findById(Long id) {
        return ProductResponse.from(getOrThrow(id));
    }

    @Transactional
    public ProductResponse create(ProductRequest request) {
        String name = request.productName().trim();
        if (productRepository.existsByProductNameIgnoreCase(name)) {
            throw new DuplicateResourceException("A product named '%s' already exists".formatted(name));
        }

        Product saved = productRepository.save(new Product(name));
        publish(saved.getId(), ProductChangedEvent.Action.CREATED);
        return ProductResponse.from(saved);
    }

    @Transactional
    public ProductResponse update(Long id, ProductRequest request) {
        Product product = getOrThrow(id);
        String name = request.productName().trim();

        if (!product.getProductName().equalsIgnoreCase(name)
                && productRepository.existsByProductNameIgnoreCase(name)) {
            throw new DuplicateResourceException("A product named '%s' already exists".formatted(name));
        }

        product.setProductName(name);
        publish(product.getId(), ProductChangedEvent.Action.UPDATED);
        // No explicit save: the entity is managed, so the change is flushed on commit.
        return ProductResponse.from(product);
    }

    @Transactional
    public void delete(Long id) {
        Product product = getOrThrow(id);
        productRepository.delete(product);
        publish(id, ProductChangedEvent.Action.DELETED);
    }

    Product getOrThrow(Long id) {
        return productRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Product", id));
    }

    private void publish(Long productId, ProductChangedEvent.Action action) {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        String actor = authentication != null ? authentication.getName() : "system";
        eventPublisher.publishEvent(ProductChangedEvent.of(productId, action, actor));
    }
}
