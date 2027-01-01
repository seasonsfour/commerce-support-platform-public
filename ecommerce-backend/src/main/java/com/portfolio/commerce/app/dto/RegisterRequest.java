package com.portfolio.commerce.app.dto;

import io.swagger.v3.oas.annotations.media.Schema;

public class RegisterRequest {

    private String username;
    private String nickname;
    @Schema(accessMode = Schema.AccessMode.WRITE_ONLY, format = "password")
    private String password;

    public String getUsername() {
        return username;
    }

    public String getNickname() {
        return nickname;
    }

    public String getPassword() {
        return password;
    }
}
