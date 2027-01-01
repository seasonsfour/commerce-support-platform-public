package com.portfolio.commerce.app.controller;

import com.portfolio.commerce.app.dto.AdminUserBalanceResponse;
import com.portfolio.commerce.app.dto.ApiResponse;
import com.portfolio.commerce.app.service.AdminUserService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/admin/users")
public class AdminUserController {

    private final AdminUserService adminUserService;

    public AdminUserController(AdminUserService adminUserService) {
        this.adminUserService = adminUserService;
    }

    @GetMapping("/{userId}")
    public ApiResponse<AdminUserBalanceResponse> getUser(@PathVariable String userId) {
        return ApiResponse.success(adminUserService.getUserBalance(userId));
    }
}
