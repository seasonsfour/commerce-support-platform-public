package com.portfolio.commerce.app.service;

import com.aliyuncs.CommonRequest;
import com.aliyuncs.DefaultAcsClient;
import com.aliyuncs.http.MethodType;
import com.aliyuncs.http.ProtocolType;
import com.aliyuncs.profile.DefaultProfile;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import java.util.Map;

@Service
public class AliyunSmsGateway {
    private final Environment env;
    private final ObjectMapper json;
    public AliyunSmsGateway(Environment env, ObjectMapper json) { this.env = env; this.json = json; }
    public boolean available() {
        return env.getProperty("commerce.sms.enabled", Boolean.class, false)
            && !env.getProperty("commerce.sms.access-key-id", "").isBlank()
            && !env.getProperty("commerce.sms.access-key-secret", "").isBlank();
    }
    public void send(String phone, String purpose, String id) {
        String template = switch (purpose) {
            case "login" -> env.getProperty("commerce.sms.login-template", "100001");
            case "old" -> env.getProperty("commerce.sms.old-template", "100005");
            default -> env.getProperty("commerce.sms.bind-template", "100004");
        };
        call("SendSmsVerifyCode", phone, purpose, id, Map.of(
            "SignName", env.getProperty("commerce.sms.sign-name", "恒创联众"),
            "TemplateCode", template, "TemplateParam", "{\"code\":\"##code##\",\"min\":\"5\"}",
            "CodeType", "1", "CodeLength", "6", "ValidTime", "300", "Interval", "60",
            "DuplicatePolicy", "1", "ReturnVerifyCode", "false"));
    }
    public boolean verify(String phone, String purpose, String id, String code) {
        return "PASS".equals(call("CheckSmsVerifyCode", phone, purpose, id, Map.of("VerifyCode", code))
            .path("Model").path("VerifyResult").asText());
    }
    protected DefaultAcsClient createClient() {
        return new DefaultAcsClient(DefaultProfile.getProfile("cn-hangzhou",
            env.getProperty("commerce.sms.access-key-id"), env.getProperty("commerce.sms.access-key-secret")));
    }
    private JsonNode call(String action, String phone, String purpose, String id, Map<String, String> params) {
        if (!available()) throw new BusinessException(HttpStatus.SERVICE_UNAVAILABLE, "SMS_NOT_CONFIGURED", "短信登录暂未开通，请使用账号密码登录");
        var client = createClient();
        try {
            var request = new CommonRequest();
            request.setSysDomain("dypnsapi.aliyuncs.com");
            request.setSysVersion("2017-05-25"); request.setSysAction(action);
            request.setSysMethod(MethodType.POST); request.setSysProtocol(ProtocolType.HTTPS);
            request.setSysConnectTimeout(3000); request.setSysReadTimeout(7000);
            request.putQueryParameter("PhoneNumber", phone);
            request.putQueryParameter("CountryCode", "86");
            request.putQueryParameter("SchemeName", "shiguang-" + purpose);
            request.putQueryParameter("OutId", id);
            params.forEach(request::putQueryParameter);
            JsonNode body = json.readTree(client.getCommonResponse(request).getData());
            if (!"OK".equals(body.path("Code").asText()) || !body.path("Success").asBoolean()) {
                throw new BusinessException(HttpStatus.BAD_GATEWAY, "SMS_PROVIDER_FAILED", "短信服务请求失败，请稍后再试或检查阿里云服务配置");
            }
            return body;
        } catch (BusinessException ex) { throw ex; }
        catch (Exception ex) {
            // Provider exceptions can contain signed requests: never return or log them.
            throw new BusinessException(HttpStatus.BAD_GATEWAY, "SMS_PROVIDER_FAILED", "短信服务暂不可用，请稍后重试");
        } finally { client.shutdown(); }
    }
}
