package com.portfolio.commerce.app.controller;

import com.portfolio.commerce.app.dto.*;
import com.portfolio.commerce.app.security.AccountPrincipal;
import com.portfolio.commerce.app.service.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.web.bind.annotation.*;
import java.util.Map;
import java.util.UUID;

@RestController
public class SmsAuthController {
    private final SmsLoginService sms;
    private final AliyunSmsGateway gateway;
    private final AuthService auth;
    private final UserService users;
    public SmsAuthController(SmsLoginService sms, AliyunSmsGateway gateway, AuthService auth, UserService users) {
        this.sms = sms; this.gateway = gateway; this.auth = auth; this.users = users;
    }
    public record Send(String mobile, String purpose) {}
    public record Bind(SmsLoginService.Proof proof, SmsLoginService.Proof oldProof) {}
    private String owner(HttpServletRequest request) {
        var session = request.getSession(true);
        synchronized (session) {
            if (session.getAttribute("smsOwner") == null) session.setAttribute("smsOwner", UUID.randomUUID().toString());
            return (String) session.getAttribute("smsOwner");
        }
    }
    @GetMapping("/api/auth/sms/status")
    public ApiResponse<Map<String, Boolean>> status() { return ApiResponse.success(Map.of("enabled", gateway.available())); }
    @PostMapping("/api/auth/sms/send")
    public ApiResponse<SmsLoginService.Sent> sendLogin(@RequestBody Send body, HttpServletRequest request) {
        return ApiResponse.success(sms.send(body.mobile(), "login", owner(request), null, request.getRemoteAddr()));
    }
    @PostMapping("/api/auth/sms/login")
    public ApiResponse<CurrentAccountResponse> login(@RequestBody SmsLoginService.Proof body, HttpServletRequest request) {
        AccountPrincipal principal = sms.login(body, owner(request));
        request.changeSessionId();
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal, null, principal.getAuthorities()));
        SecurityContextHolder.setContext(context);
        request.getSession().setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, context);
        return ApiResponse.success(auth.toResponse(principal));
    }
    @PostMapping("/api/shop/profile/mobile/send")
    public ApiResponse<SmsLoginService.Sent> sendBind(@RequestBody Send body, @AuthenticationPrincipal AccountPrincipal principal, HttpServletRequest request) {
        String purpose = "old".equals(body.purpose()) ? "old" : "bind";
        return ApiResponse.success(sms.send(body.mobile(), purpose, owner(request) + ":" + principal.getUserId(), principal.getUserId(), request.getRemoteAddr()));
    }
    @PostMapping("/api/shop/profile/mobile/bind")
    public ApiResponse<UserProfileResponse> bind(@RequestBody Bind body, @AuthenticationPrincipal AccountPrincipal principal, HttpServletRequest request) {
        sms.bind(body.proof(), body.oldProof(), owner(request) + ":" + principal.getUserId(), principal.getUserId());
        return ApiResponse.success(users.getProfile(principal.getUserId()));
    }
}
