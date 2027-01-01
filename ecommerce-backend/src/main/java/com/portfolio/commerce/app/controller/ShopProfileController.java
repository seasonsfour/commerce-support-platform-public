package com.portfolio.commerce.app.controller;

import com.portfolio.commerce.app.service.ProfileEditService;
import com.portfolio.commerce.app.dto.UpdateProfileRequest;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.http.ResponseEntity;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import com.portfolio.commerce.app.dto.ApiResponse;
import com.portfolio.commerce.app.dto.UserProfileResponse;
import com.portfolio.commerce.app.security.AccountPrincipal;
import com.portfolio.commerce.app.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Shop", description = "用户商城登录态验证接口")
@RestController
@RequestMapping("/api/shop")
public class ShopProfileController {

    private final UserService userService;
    private final ProfileEditService profileEditService;

    public ShopProfileController(UserService userService, ProfileEditService profileEditService) {
        this.profileEditService = profileEditService;
        this.userService = userService;
    }

    @PutMapping("/profile")
    public ApiResponse<UserProfileResponse> update(@AuthenticationPrincipal AccountPrincipal principal,
            @RequestBody UpdateProfileRequest request) {
        profileEditService.update(principal.getUserId(), request);
        return ApiResponse.success(userService.getProfile(principal.getUserId()));
    }

    @PostMapping(value = "/profile/avatar", consumes = "multipart/form-data")
    public ApiResponse<UserProfileResponse> upload(@AuthenticationPrincipal AccountPrincipal principal,
            @RequestParam("file") MultipartFile file) {
        profileEditService.upload(principal.getUserId(), file);
        return ApiResponse.success(userService.getProfile(principal.getUserId()));
    }

    @GetMapping(value = "/profile/avatar", produces = "image/png")
    public ResponseEntity<byte[]> avatar(@AuthenticationPrincipal AccountPrincipal principal) {
        return ResponseEntity.ok()
            .cacheControl(CacheControl.noStore())
            .contentType(MediaType.IMAGE_PNG)
            .body(profileEditService.avatar(principal.getUserId()));
    }

    @GetMapping("/profile")
    @Operation(summary = "Get current user's profile")
    public ApiResponse<UserProfileResponse> profile(@AuthenticationPrincipal AccountPrincipal principal) {
        // 用户资料归属由登录态决定，不接收 userId 参数，避免前端伪造其他用户身份。
        return ApiResponse.success(userService.getProfile(principal.getUserId()));
    }
}
