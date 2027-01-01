package com.portfolio.commerce.app.dto;

public class CustomerServiceActionResponse {

    private final String code;

    private final String label;

    @java.beans.ConstructorProperties({"code", "label"})
    public CustomerServiceActionResponse(String code, String label) {
        this.code = code;
        this.label = label;
    }

    public String getCode() {
        return code;
    }

    public String getLabel() {
        return label;
    }
}
