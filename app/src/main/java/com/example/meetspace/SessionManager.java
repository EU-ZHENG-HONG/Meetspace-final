package com.example.meetspace;

import org.json.JSONObject;

public final class SessionManager {

    public static final String ROLE_EMPLOYEE = "Employee";
    public static final String ROLE_MANAGER = "Manager";

    private static final SessionManager INSTANCE =
            new SessionManager();

    private String userId = "";
    private String username = "";
    private String email = "";
    private String role = "";
    private long generation;

    private SessionManager() {
    }

    public static SessionManager getInstance() {
        return INSTANCE;
    }

    // Called after UserRepository verifies the account.
    public synchronized void startSession(JSONObject account) {
        clear();

        if (account == null) {
            return;
        }

        username = account.optString("username", "").trim();
        email = account.optString("email", "").trim();
        role = account.optString("usertype", "").trim();

        String serverId = account.isNull("_id")
                ? ""
                : account.optString("_id", "").trim();

        userId = serverId.isEmpty() ? username : serverId;
    }

    synchronized void startSession(UserRepository.Account account) {
        clear();
        userId = account.id;
        username = account.username;
        email = account.email;
        role = account.role;
    }

    public synchronized long getGeneration() {
        return generation;
    }

    synchronized void updateEmail(long expectedGeneration, String newEmail) {
        if (generation == expectedGeneration) email = newEmail;
    }

    public synchronized boolean isSignedIn() {
        return isEmployee() || isManager();
    }

    public synchronized boolean isEmployee() {
        return !username.isEmpty() && ROLE_EMPLOYEE.equals(role);
    }

    public synchronized boolean isManager() {
        return !username.isEmpty() && ROLE_MANAGER.equals(role);
    }

    public synchronized String getUserId() {
        return userId;
    }

    public synchronized String getUsername() {
        return username;
    }

    public synchronized String getEmail() {
        return email;
    }

    public synchronized String getRole() {
        return role;
    }

    public synchronized void clear() {
        generation++;
        userId = "";
        username = "";
        email = "";
        role = "";
    }
}
