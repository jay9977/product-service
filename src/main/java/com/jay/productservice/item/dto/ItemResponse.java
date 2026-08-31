package com.jay.productservice.item.dto;

import com.jay.productservice.item.Item;

public record ItemResponse(Long id, Long productId, Integer quantity) {

    public static ItemResponse from(Item item) {
        return new ItemResponse(item.getId(), item.getProduct().getId(), item.getQuantity());
    }
}
