package com.portfolio.commerce.app.controller;

import com.portfolio.commerce.app.dto.ApiResponse;
import com.portfolio.commerce.app.security.AccountPrincipal;
import com.portfolio.commerce.app.service.MembershipService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/shop/membership")
public class ShopMembershipController {
    private final MembershipService memberships;
    public ShopMembershipController(MembershipService memberships) { this.memberships = memberships; }

    @GetMapping
    public ApiResponse<MembershipService.Status> status(@AuthenticationPrincipal AccountPrincipal principal) {
        return ApiResponse.success(memberships.status(principal.getUserId()));
    }

    @PostMapping("/upgrade")
    public ApiResponse<MembershipService.Status> upgrade(@AuthenticationPrincipal AccountPrincipal principal,
            @RequestBody MembershipService.UpgradeRequest request) {
        return ApiResponse.success(memberships.upgrade(principal.getUserId(), request));
    }
}
