package com.portfolio.commerce.app;

import com.aliyuncs.*;
import com.aliyuncs.http.ProtocolType;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.portfolio.commerce.app.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class AliyunSmsGatewayTests {
    private AliyunSmsGateway gateway(DefaultAcsClient client) {
        return new AliyunSmsGateway(new MockEnvironment().withProperty("commerce.sms.enabled", "true")
            .withProperty("commerce.sms.access-key-id", "test-id").withProperty("commerce.sms.access-key-secret", "test-secret"), new ObjectMapper()) {
                @Override protected DefaultAcsClient createClient() { return client; }
            };
    }
    @Test void sendsManagedCodeAndUsesPurposeSpecificTemplateOverHttps() throws Exception {
        var client = mock(DefaultAcsClient.class);
        var response = new CommonResponse(); response.setData("{\"Code\":\"OK\",\"Success\":true}");
        when(client.getCommonResponse(any(CommonRequest.class))).thenReturn(response);
        gateway(client).send("13900000000", "login", "challenge-id");
        var request = org.mockito.ArgumentCaptor.forClass(CommonRequest.class);
        verify(client).getCommonResponse(request.capture());
        assertEquals(ProtocolType.HTTPS, request.getValue().getSysProtocol());
        assertEquals("dypnsapi.aliyuncs.com", request.getValue().getSysDomain());
        assertEquals("100001", request.getValue().getSysQueryParameters().get("TemplateCode"));
        assertEquals("false", request.getValue().getSysQueryParameters().get("ReturnVerifyCode"));
        assertEquals("{\"code\":\"##code##\",\"min\":\"5\"}", request.getValue().getSysQueryParameters().get("TemplateParam"));
        assertEquals("challenge-id", request.getValue().getSysQueryParameters().get("OutId"));
        verify(client).shutdown();
    }
    @Test void successStatusAloneIsNotProofOfVerification() throws Exception {
        for (String result : new String[]{"UNKNOWN", "PASS"}) {
            var client = mock(DefaultAcsClient.class);
            var response = new CommonResponse();
            response.setData("{\"Code\":\"OK\",\"Success\":true,\"Model\":{\"VerifyResult\":\"" + result + "\"}}");
            when(client.getCommonResponse(any(CommonRequest.class))).thenReturn(response);
            assertEquals(result.equals("PASS"), gateway(client).verify("13900000000", "bind", "challenge-id", "123456"));
        }
    }
    @Test void missingCredentialsAndProviderErrorsFailClosedWithoutLeakingDetails() throws Exception {
        assertFalse(new AliyunSmsGateway(new MockEnvironment(), new ObjectMapper()).available());
        var client = mock(DefaultAcsClient.class);
        when(client.getCommonResponse(any(CommonRequest.class))).thenThrow(new RuntimeException("sensitive signed request"));
        var error = assertThrows(BusinessException.class, () -> gateway(client).verify("13900000000", "login", "id", "123456"));
        assertEquals("SMS_PROVIDER_FAILED", error.getCode());
        assertFalse(error.getMessage().contains("sensitive"));
    }
}
