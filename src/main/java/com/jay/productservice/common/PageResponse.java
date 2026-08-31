package com.jay.productservice.common;

import org.springframework.data.domain.Page;

import java.util.List;

/**
 * Stable pagination envelope. Serialising Spring's {@code Page} directly would
 * expose internal fields (pageable, sort descriptors) that we do not want to
 * commit to as part of the public API contract.
 */
public record PageResponse<T>(
        List<T> content,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean first,
        boolean last) {

    public static <T> PageResponse<T> from(Page<T> page) {
        return new PageResponse<>(
                page.getContent(),
                page.getNumber(),
                page.getSize(),
                page.getTotalElements(),
                page.getTotalPages(),
                page.isFirst(),
                page.isLast());
    }
}
