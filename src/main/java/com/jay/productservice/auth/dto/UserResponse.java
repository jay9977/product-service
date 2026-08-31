package com.jay.productservice.auth.dto;

import com.jay.productservice.user.Role;
import com.jay.productservice.user.User;

public record UserResponse(Long id, String username, Role role) {

    public static UserResponse from(User user) {
        return new UserResponse(user.getId(), user.getUsername(), user.getRole());
    }
}
