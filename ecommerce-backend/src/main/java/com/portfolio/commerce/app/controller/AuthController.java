package com.portfolio.commerce.app.controller;

import com.portfolio.commerce.app.dto.ApiResponse;
import com.portfolio.commerce.app.dto.CurrentAccountResponse;
import com.portfolio.commerce.app.dto.LoginRequest;
import com.portfolio.commerce.app.dto.RegisterRequest;
import com.portfolio.commerce.app.security.AccountPrincipal;
import com.portfolio.commerce.app.service.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Auth", description = "示例商城账号注册、登录、退出和当前身份")
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthenticationManager authenticationManager;
    private final AuthService authService;

    public AuthController(AuthenticationManager authenticationManager, AuthService authService) {
        this.authenticationManager = authenticationManager;
        this.authService = authService;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Register a customer account")
    public ApiResponse<Void> register(@RequestBody RegisterRequest request) {
        authService.register(request);
        return ApiResponse.success(null);
    }

    @PostMapping("/login")
    @Operation(summary = "Login with username and password")
    public ApiResponse<CurrentAccountResponse> login(@Valid @RequestBody LoginRequest request,
                                                     HttpServletRequest servletRequest) {
        Authentication authentication = authenticationManager.authenticate(
            new UsernamePasswordAuthenticationToken(request.getUsername(), request.getPassword()));
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        // 登录态边界在后端建立：认证结果写入 session，浏览器只拿到 HttpOnly Cookie。
        servletRequest.getSession(true).setAttribute(
            HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, context);
        return ApiResponse.success(authService.toResponse((AccountPrincipal) authentication.getPrincipal()));
    }

    @GetMapping("/me")
    @Operation(summary = "Get current login identity")
    public ApiResponse<CurrentAccountResponse> me(@AuthenticationPrincipal AccountPrincipal principal) {
        return ApiResponse.success(authService.toResponse(principal));
    }
}
