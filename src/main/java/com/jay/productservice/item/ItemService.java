package com.jay.productservice.item;

import com.jay.productservice.common.ResourceNotFoundException;
import com.jay.productservice.item.dto.ItemRequest;
import com.jay.productservice.item.dto.ItemResponse;
import com.jay.productservice.product.Product;
import com.jay.productservice.product.ProductRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class ItemService {

    private final ItemRepository itemRepository;
    private final ProductRepository productRepository;

    public ItemService(ItemRepository itemRepository, ProductRepository productRepository) {
        this.itemRepository = itemRepository;
        this.productRepository = productRepository;
    }

    public Page<ItemResponse> findByProduct(Long productId, Pageable pageable) {
        // Checked explicitly so an unknown product is a 404 rather than an empty page.
        requireProduct(productId);
        return itemRepository.findByProductId(productId, pageable).map(ItemResponse::from);
    }

    @Transactional
    public ItemResponse addToProduct(Long productId, ItemRequest request) {
        Product product = requireProduct(productId);

        Item item = new Item(request.quantity());
        product.addItem(item);

        return ItemResponse.from(itemRepository.save(item));
    }

    private Product requireProduct(Long productId) {
        return productRepository.findById(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Product", productId));
    }
}
