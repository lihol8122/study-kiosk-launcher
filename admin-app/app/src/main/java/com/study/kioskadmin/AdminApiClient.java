package com.study.kioskadmin;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * HTTPS JSON API client for admin-app with explicit timeouts and fail-closed URL enforcement (FR-06, FR-08).
 */
public class AdminApiClient {

    private static final int CONNECT_TIMEOUT_MS = 8_000;
    private static final int READ_TIMEOUT_MS = 10_000;

    public JSONObject postJson(String serverUrl, String path, JSONObject body) throws Exception {
        if (!AdminInputValidator.isValidHttpsUrl(serverUrl)) {
            throw new IOException("보안 정책상 https:// 서버 주소만 허용됩니다.");
        }
        URL url = new URL(serverUrl + path);
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        try {
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.toString().getBytes(StandardCharsets.UTF_8));
            }
            int code = conn.getResponseCode();
            InputStream stream = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            StringBuilder sb = new StringBuilder();
            if (stream != null) {
                try (BufferedReader br = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) sb.append(line);
                }
            }
            try {
                return new JSONObject(sb.toString());
            } catch (Exception parseError) {
                throw new IOException("서버 응답을 해석할 수 없습니다 (HTTP " + code + ")");
            }
        } finally {
            conn.disconnect();
        }
    }
}
