package com.example.meetspace;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Patterns;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

/** The app's user-account workflows. Every public operation returns on the main thread. */
public final class UserRepository implements AutoCloseable {
    public interface Callback<T> {
        void onSuccess(T result);
        void onError(String message);
    }

    public static final class Account {
        public final String id;
        public final String username;
        public final String firstName;
        public final String lastName;
        public final String email;
        public final String contact;
        public final String role;

        private Account(JSONObject user) {
            username = field(user, "username");
            String serverId = field(user, "_id");
            id = serverId.isEmpty() ? username : serverId;
            firstName = field(user, "firstname");
            lastName = field(user, "lastname");
            email = field(user, "email");
            contact = field(user, "contact");
            role = normalizeRole(field(user, "usertype"));
        }

        public String displayName() {
            String name = (firstName + " " + lastName).trim();
            return name.isEmpty() ? username : name + " (" + username + ")";
        }
    }

    public static final class Details {
        final String username;
        final String firstName;
        final String lastName;
        final String email;
        final String contact;
        final String role;
        final String password;

        Details(String username, String firstName, String lastName, String email,
                String contact, String role, String password) {
            this.username = username.trim();
            this.firstName = firstName.trim();
            this.lastName = lastName.trim();
            this.email = email.trim();
            this.contact = contact.trim();
            this.role = normalizeRole(role.trim());
            this.password = password;
        }
    }

    interface Backend {
        Object request(String method, String endpoint, JSONObject body);
    }

    private static final class Actor {
        final String username;
        final String id;
        final String role;
        final long generation;

        private Actor(SessionManager session) {
            username = session.getUsername();
            id = session.getUserId();
            role = session.getRole();
            generation = session.getGeneration();
        }

        void requireCurrent() {
            SessionManager session = SessionManager.getInstance();
            synchronized (session) {
                require(session.isSignedIn() && generation == session.getGeneration(),
                        "Your session has ended. Sign in again.");
            }
        }

        boolean isCurrent() {
            return generation == SessionManager.getInstance().getGeneration();
        }

        void requireManager() {
            requireCurrent();
            require(SessionManager.ROLE_MANAGER.equals(role), "Manager access is required.");
        }

        void requireAccess(String target) {
            requireCurrent();
            require(username.equals(target) || SessionManager.ROLE_MANAGER.equals(role),
                    "You can only access your own account.");
        }
    }

    private static final ExecutorService WORKERS = Executors.newFixedThreadPool(2);
    private static final Object ACCOUNT_WRITES = new Object();
    private static final String STUDENT = Uri.encode(ApiConfig.STUDENT_ID);

    private final Backend backend;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private volatile boolean closed;

    public UserRepository() {
        this(new ApiClient()::request);
    }

    UserRepository(Backend backend) {
        this.backend = backend;
    }

    public void signIn(String username, String password, Callback<Account> callback) {
        execute(null, callback, () -> {
            String requested = username.trim();
            require(!requested.isEmpty() && !password.isEmpty(), "Enter your username and password.");
            JSONObject user = readUser(backend, requested);
            require(user != null && password.equals(passwordFrom(user)),
                    "Incorrect username or password.");
            Account account = new Account(user);
            require(isSupportedRole(account.role), "This account does not have Employee or Manager access.");
            return account;
        });
    }

    public void listUsers(Callback<List<Account>> callback) {
        Actor actor = currentActor();
        execute(actor, callback, () -> {
            actor.requireManager();
            Object result = backend.request("GET", "read_all_users/" + STUDENT, null);
            if (result instanceof JSONObject) {
                JSONObject wrapped = (JSONObject) result;
                rejectApiError(wrapped);
                result = wrapped.optJSONArray("users");
                if (result == null) result = wrapped.optJSONArray("data");
            }
            require(result instanceof JSONArray, "The server returned an unreadable account list.");
            JSONArray users = (JSONArray) result;
            List<Account> accounts = new ArrayList<>(users.length());
            for (int index = 0; index < users.length(); index++) {
                JSONObject user = users.optJSONObject(index);
                require(user != null && !field(user, "username").isEmpty(),
                        "The server returned an unreadable account list.");
                accounts.add(new Account(user));
            }
            accounts.sort(Comparator.comparing(account -> account.username, String.CASE_INSENSITIVE_ORDER));
            return accounts;
        });
    }

    public void readAccount(String username, Callback<Account> callback) {
        Actor actor = currentActor();
        execute(actor, callback, () -> {
            actor.requireAccess(username);
            Account account = new Account(requireUser(backend, username));
            require(!actor.username.equals(username) || actor.id.equals(account.id),
                    "This account has changed. Sign in again.");
            return account;
        });
    }

    public void createAccount(Context context, Details details, Callback<Account> callback) {
        Context applicationContext = context.getApplicationContext();
        Actor actor = currentActor();
        execute(actor, callback, () -> {
            actor.requireManager();
            validate(details);
            require(!details.password.isEmpty(), "Enter a password for the new account.");
            synchronized (ACCOUNT_WRITES) {
                require(readUser(backend, details.username) == null, "That username already exists.");
                try (BookingRepository bookings = new BookingRepository(applicationContext)) {
                    return bookings.withUnbookedAccount(details.username, details.username, () -> {
                        actor.requireManager();
                        write("POST", "create_user/" + STUDENT, body(details, details.password));
                        return verifySaved(details, details.password, null);
                    });
                }
            }
        });
    }

    public void updateAccount(Account target, Details details, Callback<Account> callback) {
        Actor actor = currentActor();
        execute(actor, callback, () -> {
            actor.requireAccess(target.username);
            validate(details);
            require(target.username.equals(details.username), "A username cannot be changed.");
            synchronized (ACCOUNT_WRITES) {
                JSONObject user = requireUser(backend, target.username);
                Account current = new Account(user);
                require(current.id.equals(target.id), "This username now belongs to a different account.");
                actor.requireAccess(target.username);
                if (target.username.equals(actor.username)) {
                    require(current.id.equals(actor.id) && current.role.equals(actor.role),
                            "Your account has changed. Sign in again.");
                    require(actor.role.equals(details.role), "You cannot change your own role.");
                } else {
                    actor.requireManager();
                }
                String password = details.password.isEmpty() ? passwordFrom(user) : details.password;
                require(password != null && !password.isEmpty(),
                        "Enter a new password. The server did not return the current password.");
                write("PUT", endpoint("update_user", target.username), body(details, password));
                Account updated = verifySaved(details, password, current.id);
                if (target.username.equals(actor.username)) {
                    SessionManager.getInstance().updateEmail(actor.generation, updated.email);
                }
                return updated;
            }
        });
    }

    public void deleteAccount(Context context, Account target, Callback<Void> callback) {
        Context applicationContext = context.getApplicationContext();
        Actor actor = currentActor();
        execute(actor, callback, () -> {
            actor.requireManager();
            require(!target.username.equals(actor.username), "You cannot delete your signed-in account.");
            synchronized (ACCOUNT_WRITES) {
                Account current = new Account(requireUser(backend, target.username));
                require(current.id.equals(target.id), "This username now belongs to a different account.");
                try (BookingRepository bookings = new BookingRepository(applicationContext)) {
                    return bookings.withUnbookedAccount(current.id, current.username, () -> {
                        actor.requireManager();
                        write("DELETE", endpoint("delete_user", current.username), null);
                        require(readUser(backend, current.username) == null,
                                "Deletion could not be confirmed. Refresh the account list before retrying.");
                        return null;
                    });
                }
            }
        });
    }

    /** Invoked by the booking worker while it holds the account/booking mutation lock. */
    static Account resolveBookingOwner(String username) {
        Actor actor = currentActor();
        actor.requireManager();
        Account account = new Account(requireUser(new ApiClient()::request, username));
        actor.requireManager();
        require(isSupportedRole(account.role), "The selected account cannot access MeetSpace.");
        return account;
    }

    private Account verifySaved(Details details, String password, String existingId) {
        JSONObject user = requireUser(backend, details.username);
        Account saved = new Account(user);
        require(existingId == null || existingId.equals(saved.id),
                "The server returned a different account ID. Review the account before retrying.");
        require(saved.firstName.equals(details.firstName) && saved.lastName.equals(details.lastName)
                        && saved.email.equals(details.email) && saved.contact.equals(details.contact)
                        && saved.role.equals(details.role) && password.equals(passwordFrom(user)),
                "The server did not return the saved details. Refresh the account before retrying.");
        return saved;
    }

    private void write(String method, String endpoint, JSONObject body) {
        try {
            Object result = backend.request(method, endpoint, body);
            if (result instanceof JSONObject) rejectApiError((JSONObject) result, false);
            require(!Boolean.FALSE.equals(result), "The server could not complete the account request.");
        } catch (ApiClient.RequestFailure failure) {
            if (failure.statusCode == 0) {
                throw new IllegalArgumentException(failure.getMessage()
                        + " Refresh the account before retrying.");
            }
            throw failure;
        }
    }

    private static JSONObject requireUser(Backend backend, String username) {
        JSONObject user = readUser(backend, username);
        require(user != null, "The account could not be found.");
        return user;
    }

    private static JSONObject readUser(Backend backend, String username) {
        Object response;
        try {
            response = backend.request("GET", endpoint("read_user", username), null);
        } catch (ApiClient.RequestFailure failure) {
            if (failure.statusCode == 404) return null;
            throw failure;
        }
        require(response instanceof JSONObject, "The server returned unreadable account details.");
        JSONObject result = (JSONObject) response;
        if ((result.has("user") && result.isNull("user")) || reportsMissingUser(result)) return null;
        rejectApiError(result);
        JSONObject user = result.has("user") ? result.optJSONObject("user") : result;
        require(user != null && username.equals(field(user, "username")),
                "The server returned unreadable account details.");
        return user;
    }

    private static boolean reportsMissingUser(JSONObject response) {
        for (String key : new String[]{"error", "message", "detail"}) {
            String text = field(response, key).toLowerCase(Locale.ROOT);
            if (text.contains("no user found") || (text.contains("user")
                    && (text.contains("not found") || text.contains("does not exist")))) return true;
        }
        return false;
    }

    private static void rejectApiError(JSONObject response) {
        rejectApiError(response, true);
    }

    private static void rejectApiError(JSONObject response, boolean rejectDetail) {
        Object error = response.opt("error");
        boolean hasError = error != null && error != JSONObject.NULL
                && !Boolean.FALSE.equals(error) && !"".equals(error);
        require(!hasError && !Boolean.FALSE.equals(response.opt("success"))
                        && !(rejectDetail && response.has("detail") && !response.isNull("detail")),
                "The server could not complete the account request.");
    }

    private static JSONObject body(Details details, String password) {
        try {
            return new JSONObject()
                    .put("username", details.username)
                    .put("password", password)
                    .put("firstname", details.firstName)
                    .put("lastname", details.lastName)
                    .put("email", details.email)
                    .put("contact", details.contact)
                    .put("usertype", details.role);
        } catch (JSONException exception) {
            throw new IllegalArgumentException("The account details could not be prepared.");
        }
    }

    private static String endpoint(String operation, String username) {
        require(!username.trim().isEmpty() && !".".equals(username) && !"..".equals(username),
                "Enter a valid username.");
        return operation + "/" + STUDENT + "/" + Uri.encode(username);
    }

    private static String field(JSONObject user, String key) {
        return user.isNull(key) ? "" : user.optString(key, "").trim();
    }

    private static String passwordFrom(JSONObject user) {
        Object value = user.opt("password");
        return value instanceof String ? (String) value : null;
    }

    private static String normalizeRole(String role) {
        if (SessionManager.ROLE_EMPLOYEE.equalsIgnoreCase(role)) return SessionManager.ROLE_EMPLOYEE;
        if (SessionManager.ROLE_MANAGER.equalsIgnoreCase(role)) return SessionManager.ROLE_MANAGER;
        return role;
    }

    static boolean isSupportedRole(String role) {
        return SessionManager.ROLE_EMPLOYEE.equals(role) || SessionManager.ROLE_MANAGER.equals(role);
    }

    private static void validate(Details details) {
        require(!details.username.isEmpty() && !details.username.contains("/")
                        && !details.username.contains("\\") && !".".equals(details.username)
                        && !"..".equals(details.username), "Enter a valid username.");
        require(details.email.isEmpty() || Patterns.EMAIL_ADDRESS.matcher(details.email).matches(),
                "Enter a valid email address.");
        require(isSupportedRole(details.role), "Choose Employee or Manager.");
    }

    private static Actor currentActor() {
        SessionManager session = SessionManager.getInstance();
        synchronized (session) {
            return new Actor(session);
        }
    }

    private <T> void execute(Actor actor, Callback<T> callback, Supplier<T> work) {
        if (closed) return;
        WORKERS.execute(() -> {
            if (closed || (actor != null && !actor.isCurrent())) return;
            try {
                T result = work.get();
                mainHandler.post(() -> {
                    if (!closed && (actor == null || actor.isCurrent())) callback.onSuccess(result);
                });
            } catch (IllegalArgumentException exception) {
                String message = exception.getMessage();
                mainHandler.post(() -> {
                    if (!closed && (actor == null || actor.isCurrent())) callback.onError(message);
                });
            }
        });
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalArgumentException(message);
    }

    @Override
    public void close() {
        closed = true;
        mainHandler.removeCallbacksAndMessages(null);
    }
}
