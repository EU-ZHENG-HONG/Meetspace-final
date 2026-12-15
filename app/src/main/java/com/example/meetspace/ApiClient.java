package com.example.meetspace;

import org.json.JSONException;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** HTTP transport for use on a repository worker. Errors never expose response bodies. */
final class ApiClient {
    private static final int TIMEOUT_MS = 10_000;
    private static final int MAX_RESPONSE_BYTES = 2 * 1024 * 1024;

    static final class RequestFailure extends IllegalArgumentException {
        final int statusCode;

        RequestFailure(int statusCode, String safeMessage) {
            super(safeMessage);
            this.statusCode = statusCode;
        }
    }

    Object request(String method, String endpoint, JSONObject body) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(ApiConfig.BASE_URL + endpoint).openConnection();
            connection.setRequestMethod(method);
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setUseCaches(false);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("Accept", "application/json");
            if (body != null) {
                byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                connection.setFixedLengthStreamingMode(payload.length);
                try (OutputStream output = connection.getOutputStream()) {
                    output.write(payload);
                }
            }

            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) {
                throw new RequestFailure(status, "Server request failed (HTTP " + status + ").");
            }
            try (InputStream input = connection.getInputStream()) {
                ByteArrayOutputStream response = new ByteArrayOutputStream();
                byte[] buffer = new byte[4096];
                int count;
                while ((count = input.read(buffer)) != -1) {
                    if (response.size() + count > MAX_RESPONSE_BYTES) {
                        throw new RequestFailure(status, "The server response was too large.");
                    }
                    response.write(buffer, 0, count);
                }
                String json = new String(response.toByteArray(), StandardCharsets.UTF_8).trim();
                return json.isEmpty() ? JSONObject.NULL : new JSONTokener(json).nextValue();
            }
        } catch (SocketTimeoutException exception) {
            throw new RequestFailure(0, "The server request timed out.");
        } catch (JSONException exception) {
            throw new RequestFailure(0, "The server returned an unreadable response.");
        } catch (IOException exception) {
            throw new RequestFailure(0, "Cannot reach the server. Check your connection and university VPN.");
        } finally {
            if (connection != null) connection.disconnect();
        }
    }
}
