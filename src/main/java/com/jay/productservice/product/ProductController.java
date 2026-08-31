package com.jay.productservice.product;

import com.jay.productservice.common.PageResponse;
import com.jay.productservice.item.ItemService;
import com.jay.productservice.item.dto.ItemRequest;
import com.jay.productservice.item.dto.ItemResponse;
import com.jay.productservice.product.dto.ProductRequest;
import com.jay.productservice.product.dto.ProductResponse;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;

@RestController
@RequestMapping("/api/v1/products")
public class ProductController {

    private final ProductService productService;
    private final ItemService itemService;

    public ProductController(ProductService productService, ItemService itemService) {
        this.productService = productService;
        this.itemService = itemService;
    }

    @GetMapping
    @Operation(summary = "List products", description = "Paginated. Optionally filtered by a name fragment.")
    public PageResponse<ProductResponse> list(
            @RequestParam(required = false) String search,
            @PageableDefault(size = 20, sort = "id", direction = Sort.Direction.DESC) Pageable pageable) {

        return PageResponse.from(productService.findAll(search, pageable));
    }

    @GetMapping("/{id}")
    @Operation(summary = "Fetch a single product by id")
    public ProductResponse getById(@PathVariable Long id) {
        return productService.findById(id);
    }

    @PostMapping
    @Operation(summary = "Create a product", description = "Requires the ADMIN role.")
    public ResponseEntity<ProductResponse> create(@Valid @RequestBody ProductRequest request,
                                                  UriComponentsBuilder uriBuilder) {

        ProductResponse created = productService.create(request);
        URI location = uriBuilder.path("/api/v1/products/{id}").buildAndExpand(created.id()).toUri();

        return ResponseEntity.created(location).body(created);
    }

    @PutMapping("/{id}")
    @Operation(summary = "Replace a product", description = "Requires the ADMIN role.")
    public ProductResponse update(@PathVariable Long id, @Valid @RequestBody ProductRequest request) {
        return productService.update(id, request);
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete a product and its items", description = "Requires the ADMIN role.")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        productService.delete(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{id}/items")
    @Operation(summary = "List the stock items belonging to a product")
    public PageResponse<ItemResponse> listItems(
            @PathVariable Long id,
            @PageableDefault(size = 20, sort = "id") Pageable pageable) {

        return PageResponse.from(itemService.findByProduct(id, pageable));
    }

    @PostMapping("/{id}/items")
    @Operation(summary = "Add a stock item to a product", description = "Requires the ADMIN role.")
    public ResponseEntity<ItemResponse> addItem(@PathVariable Long id,
                                                @Valid @RequestBody ItemRequest request,
                                                UriComponentsBuilder uriBuilder) {

        ItemResponse created = itemService.addToProduct(id, request);
        URI location = uriBuilder.path("/api/v1/products/{productId}/items")
                .buildAndExpand(id).toUri();

        return ResponseEntity.created(location).body(created);
    }
}
