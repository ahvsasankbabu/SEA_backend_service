package com.smartnotification.dto;

public class NativeGmailConnectRequest {

    private String serverAuthCode;

    public NativeGmailConnectRequest() {
    }

    public String getServerAuthCode() {
        return serverAuthCode;
    }

    public void setServerAuthCode(String serverAuthCode) {
        this.serverAuthCode = serverAuthCode;
    }
}
