package com.angkor.beta;

import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

/**
 * Fetches authorized OpenVPN server profiles securely over HTTPS from a configured Server Config API.
 */
public final class ServerConfigApiClient {

    public static final class RemoteServerProfile {
        public final String id;
        public final String name;
        public final String countryCode;
        public final String region;
        public final String ovpnConfig;
        public final String username;
        public final String password;

        public RemoteServerProfile(
                String id,
                String name,
                String countryCode,
                String region,
                String ovpnConfig,
                String username,
                String password) {
            this.id = id;
            this.name = name;
            this.countryCode = countryCode;
            this.region = region;
            this.ovpnConfig = ovpnConfig;
            this.username = username;
            this.password = password;
        }
    }

    private final OkHttpClient client;

    public ServerConfigApiClient() {
        this.client = new OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .build();
    }

    public List<RemoteServerProfile> fetchServers(String apiUrl) throws Exception {
        if (TextUtils.isEmpty(apiUrl) || !apiUrl.startsWith("https://")) {
            throw new IllegalArgumentException("HTTPS Server Config API URL is required.");
        }

        Request request = new Request.Builder()
                .url(apiUrl)
                .header("Accept", "application/json")
                .get()
                .build();

        try (Response response = client.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                throw new IOException("HTTP " + response.code());
            }
            ResponseBody body = response.body();
            if (body == null) {
                throw new IOException("Empty server API response");
            }
            String json = body.string();
            return parseJson(json);
        }
    }

    private List<RemoteServerProfile> parseJson(String rawJson) throws Exception {
        JSONArray array;
        String trimmed = rawJson.trim();
        if (trimmed.startsWith("{")) {
            JSONObject root = new JSONObject(trimmed);
            array = root.getJSONArray("servers");
        } else {
            array = new JSONArray(trimmed);
        }

        List<RemoteServerProfile> result = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject obj = array.getJSONObject(i);
            String id = obj.optString("id", "remote_" + i);
            String name = obj.optString("name", id);
            String countryCode = obj.optString("countryCode", "CUSTOM");
            String region = obj.optString("region", "OpenVPN Gateway");
            String ovpnConfig = obj.optString("ovpnConfig", "");
            String username = obj.optString("username", null);
            String password = obj.optString("password", null);
            if (!TextUtils.isEmpty(ovpnConfig)) {
                result.add(new RemoteServerProfile(
                        id, name, countryCode, region, ovpnConfig, username, password));
            }
        }
        return result;
    }
}
