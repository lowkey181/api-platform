package com.api.platform;

public class ApiPlatformException extends RuntimeException {
    private final int statusCode;
    private final String responseBody;

    public ApiPlatformException(String message) { this(message, 0, null); }
    public ApiPlatformException(String message, int statusCode, String responseBody) {
        super(message); this.statusCode = statusCode; this.responseBody = responseBody;
    }
    public int getStatusCode() { return statusCode; }
    public String getResponseBody() { return responseBody; }
}
