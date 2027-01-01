package com.portfolio.commerce.app.controller;

import com.portfolio.commerce.app.dto.ApiResponse;
import com.portfolio.commerce.app.dto.CustomerServiceChatRequest;
import com.portfolio.commerce.app.dto.CustomerServiceResponse;
import com.portfolio.commerce.app.dto.CustomerServiceResumeRequest;
import com.portfolio.commerce.app.security.AccountPrincipal;
import com.portfolio.commerce.app.service.CustomerServiceException;
import com.portfolio.commerce.app.service.CustomerServiceGatewayService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Customer Service", description = "示例商城商城客服 Agent 网关")
@RestController
@RequestMapping("/api/customer-service")
public class CustomerServiceController {

    private final com.portfolio.commerce.app.service.CustomerServiceMemoryService memories;
    private final com.portfolio.commerce.app.service.CustomerServiceHistoryService history;
    private final CustomerServiceGatewayService customerServiceGatewayService;

    public CustomerServiceController(CustomerServiceGatewayService customerServiceGatewayService,
        com.portfolio.commerce.app.service.CustomerServiceMemoryService memories,
        com.portfolio.commerce.app.service.CustomerServiceHistoryService history) {
        this.memories=memories; this.history=history;
        this.customerServiceGatewayService = customerServiceGatewayService;
    }

    @PostMapping("/chat")
    @Operation(summary = "Chat with customer service Agent through ecommerce backend")
    public ApiResponse<CustomerServiceResponse> chat(@Valid @RequestBody CustomerServiceChatRequest request,
                                                     @AuthenticationPrincipal AccountPrincipal principal) {
        return ApiResponse.success(customerServiceGatewayService.chat(request, principal));
    }

    @PostMapping("/resume")
    @Operation(summary = "Resume a confirmed customer-service action")
    public ApiResponse<CustomerServiceResponse> resume(@Valid @RequestBody CustomerServiceResumeRequest request,
                                                       @AuthenticationPrincipal AccountPrincipal principal) {
        return ApiResponse.success(customerServiceGatewayService.resume(request, principal));
    }

    public record MemoryInput(String key, String value) {}

    @org.springframework.web.bind.annotation.GetMapping("/sessions")
    public ApiResponse<?> sessions(@AuthenticationPrincipal AccountPrincipal principal) {
        return ApiResponse.success(history.list(principal.getUserId()));
    }
    @org.springframework.web.bind.annotation.GetMapping("/memories")
    public ApiResponse<?> memories(@AuthenticationPrincipal AccountPrincipal principal) {
        return ApiResponse.success(memories.list(principal.getUserId()));
    }
    @org.springframework.web.bind.annotation.PutMapping("/memories")
    public ApiResponse<?> putMemory(@AuthenticationPrincipal AccountPrincipal principal, @RequestBody MemoryInput input) {
        memories.put(principal.getUserId(),input.key(),input.value());
        return ApiResponse.success(memories.list(principal.getUserId()));
    }
    @org.springframework.web.bind.annotation.DeleteMapping("/memories/{id}")
    public ApiResponse<?> deleteMemory(@AuthenticationPrincipal AccountPrincipal principal,
        @org.springframework.web.bind.annotation.PathVariable String id) {
        memories.delete(principal.getUserId(),id);
        return ApiResponse.success(null);
    }

    @ExceptionHandler(CustomerServiceException.class)
    public ResponseEntity<ApiResponse<Void>> handleCustomerServiceException(CustomerServiceException ex) {
        return ResponseEntity.status(ex.getStatus()).body(ApiResponse.error(ex.getCode(), ex.getMessage()));
    }

    @ExceptionHandler(org.springframework.dao.DataAccessException.class)
    public ResponseEntity<ApiResponse<Void>> handleStorageFailure() {
        return ResponseEntity.status(503).body(ApiResponse.error("SESSION_STORAGE_UNAVAILABLE", "客服数据暂时不可用，请稍后重试"));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiResponse<Void>> handleValidation() {
        return ResponseEntity.badRequest().body(ApiResponse.error("BAD_REQUEST", "请求参数不完整"));
    }
}
