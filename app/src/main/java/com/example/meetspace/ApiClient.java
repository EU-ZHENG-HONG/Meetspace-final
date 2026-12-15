package com.example.meetspace;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.SocketTimeoutException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public final class ApiClient implements AutoCloseable {

    public interface Callback {
        void onSuccess(JSONObject response);

        void onError(String message);
    }

    // Shared background threads for API requests.
    private static final ExecutorService WORKERS =
            Executors.newFixedThreadPool(2);

    private final Handler mainHandler =
            new Handler(Looper.getMainLooper());

    private final List<Future<?>> pendingRequests = new ArrayList<>();

    private volatile boolean closed = false;

    public synchronized void request(
            String method,
            String endpoint,
            JSONObject body,
            Callback callback
    ) {
        if (closed) {
            return;
        }

        pendingRequests.removeIf(Future::isDone);

        // Copy the body before passing it to a background thread.
        String payload = body == null ? null : body.toString();

        Future<?> task = WORKERS.submit(() -> {
            HttpURLConnection connection = null;

            try {
                if (closed || Thread.currentThread().isInterrupted()) {
                    return;
                }

                URL url = new URL(ApiConfig.BASE_URL + endpoint);
                connection = (HttpURLConnection) url.openConnection();

                connection.setRequestMethod(method);
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(15000);
                connection.setUseCaches(false);
                connection.setInstanceFollowRedirects(false);
                connection.setRequestProperty("Accept", "application/json");

                if (payload != null) {
                    byte[] data = payload.getBytes(StandardCharsets.UTF_8);

                    connection.setDoOutput(true);
                    connection.setRequestProperty(
                            "Content-Type",
                            "application/json; charset=UTF-8"
                    );
                    connection.setFixedLengthStreamingMode(data.length);

                    try (OutputStream output = connection.getOutputStream()) {
                        output.write(data);
                    }
                }

                int status = connection.getResponseCode();

                if (status < 200 || status >= 300) {
                    sendError(
                            callback,
                            "Server request failed (HTTP " + status + ")."
                    );
                    return;
                }

                StringBuilder responseText = new StringBuilder();

                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(
                                connection.getInputStream(),
                                StandardCharsets.UTF_8
                        )
                )) {
                    String line;

                    while ((line = reader.readLine()) != null) {
                        if (closed || Thread.currentThread().isInterrupted()) {
                            return;
                        }

                        responseText.append(line).append('\n');
                    }
                }

                String text = responseText.toString().trim();
                JSONObject response = text.isEmpty()
                        ? new JSONObject()
                        : new JSONObject(text);

                // Return the result to the screen's main thread.
                mainHandler.post(() -> {
                    if (!closed) {
                        callback.onSuccess(response);
                    }
                });

            } catch (SocketTimeoutException exception) {
                sendError(callback, "The request timed out. Please try again.");

            } catch (JSONException exception) {
                sendError(callback, "The server returned an unreadable response.");

            } catch (IOException exception) {
                sendError(
                        callback,
                        "Cannot reach the server. Check your connection and university VPN."
                );

            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
        });

        pendingRequests.add(task);
    }

    private void sendError(Callback callback, String message) {
        mainHandler.post(() -> {
            if (!closed) {
                callback.onError(message);
            }
        });
    }

    @Override
    public synchronized void close() {
        closed = true;

        for (Future<?> task : pendingRequests) {
            task.cancel(true);
        }

        pendingRequests.clear();
        mainHandler.removeCallbacksAndMessages(null);
    }
}