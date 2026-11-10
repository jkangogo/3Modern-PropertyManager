package com.threemsystems.rentmanager;

public class Config {
    private static final Config INSTANCE = new Config();
    // Public name for the API. HTTPS only; the server redirects plain HTTP.
    private final String SERVER_URL = "https://3modernsystems.co.ke/threepmobileserver/";
    // Equity/Jenga bank-payment module (shared with the web app).
    private final String EQUITY_URL = "https://3modernsystems.co.ke/threepmanager/server/equity/";

    private Config() {}

    public static Config getInstance() {
        return INSTANCE;
    }

    public String getSERVERURL() {
        return SERVER_URL;
    }

    public String getEQUITYURL() {
        return EQUITY_URL;
    }
}
