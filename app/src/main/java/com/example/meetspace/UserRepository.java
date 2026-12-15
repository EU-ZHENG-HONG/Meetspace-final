package com.example.meetspace;

import android.net.Uri;

import org.json.JSONException;
import org.json.JSONObject;

public final class UserRepository implements AutoCloseable {

    public interface LoginCallback {
        void onSuccess(JSONObject account);

        void onError(String message);
    }

    private final ApiClient apiClient = new ApiClient();

    public void signIn(
            String username,
            String password,
            LoginCallback callback
    ) {
        String requestedUsername = username.trim();

        if (requestedUsername.isEmpty() || password.isEmpty()) {
            callback.onError("Enter your username and password.");
            return;
        }

        String endpoint = "read_user/"
                + Uri.encode(ApiConfig.STUDENT_ID)
                + "/"
                + Uri.encode(requestedUsername);

        apiClient.request(
                "GET",
                endpoint,
                null,
                new ApiClient.Callback() {
                    @Override
                    public void onSuccess(JSONObject response) {
                        JSONObject user = response.optJSONObject("user");

                        if (user == null
                                || !requestedUsername.equals(
                                user.optString("username", "")
                        )
                                || !user.has("password")
                                || user.isNull("password")
                                || !password.equals(
                                user.optString("password", "")
                        )) {
                            callback.onError(
                                    "Incorrect username or password."
                            );
                            return;
                        }

                        String returnedRole =
                                user.optString("usertype", "").trim();

                        String role;

                        if ("Employee".equalsIgnoreCase(returnedRole)) {
                            role = "Employee";
                        } else if ("Manager".equalsIgnoreCase(returnedRole)) {
                            role = "Manager";
                        } else {
                            callback.onError(
                                    "This account does not have Employee or Manager access."
                            );
                            return;
                        }

                        try {
                            // Return profile details without the password.
                            JSONObject account = new JSONObject();

                            String[] fields = {
                                    "_id",
                                    "username",
                                    "firstname",
                                    "lastname",
                                    "email",
                                    "contact"
                            };

                            for (String field : fields) {
                                account.put(
                                        field,
                                        user.optString(field, "")
                                );
                            }

                            account.put("usertype", role);
                            callback.onSuccess(account);

                        } catch (JSONException exception) {
                            callback.onError(
                                    "Unable to read the account details."
                            );
                        }
                    }

                    @Override
                    public void onError(String message) {
                        callback.onError(message);
                    }
                }
        );
    }

    @Override
    public void close() {
        apiClient.close();
    }
}