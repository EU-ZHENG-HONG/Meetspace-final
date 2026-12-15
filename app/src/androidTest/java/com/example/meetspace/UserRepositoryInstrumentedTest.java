package com.example.meetspace;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

@RunWith(AndroidJUnit4.class)
public final class UserRepositoryInstrumentedTest {
    private static final String EMPLOYEE = SessionManager.ROLE_EMPLOYEE;
    private static final String MANAGER = SessionManager.ROLE_MANAGER;
    private static final String SAMPLE_PASSWORD = "synthetic password";

    @After
    public void clearSession() {
        SessionManager.getInstance().clear();
    }

    @Test
    public void signsInFromLegacyEnvelopeAndRejectsWrongPasswordOrUnsupportedRole() throws Exception {
        FakeBackend api = new FakeBackend();
        api.seed("employee", "user-1", "employee");
        api.seed("manager", "user-2", "MANAGER");
        api.seed("unknown", "user-3", "guest");
        try (UserRepository repository = new UserRepository(api)) {
            assertEquals(EMPLOYEE, signIn(repository, "employee").role);
            assertEquals(MANAGER, signIn(repository, "manager").role);
            Reply<UserRepository.Account> wrong = new Reply<>();
            repository.signIn("employee", "wrong", wrong);
            assertEquals("Incorrect username or password.", wrong.failure());
            Reply<UserRepository.Account> unsupported = new Reply<>();
            repository.signIn("unknown", SAMPLE_PASSWORD, unsupported);
            assertTrue(unsupported.failure().contains("does not have"));
        }
    }

    @Test
    public void connectionFailureAndTimeoutReturnErrorsAndAllowRetry() throws Exception {
        FakeBackend api = new FakeBackend();
        api.seed("employee", "user-1", EMPLOYEE);
        AtomicInteger attempts = new AtomicInteger();
        try (UserRepository repository = new UserRepository((method, path, body) -> {
            int attempt = attempts.incrementAndGet();
            if (attempt == 1) throw new ApiClient.RequestFailure(0, "Cannot reach the server.");
            if (attempt == 2) throw new ApiClient.RequestFailure(0, "The server request timed out.");
            return api.request(method, path, body);
        })) {
            Reply<UserRepository.Account> disconnected = new Reply<>();
            repository.signIn("employee", SAMPLE_PASSWORD, disconnected);
            assertEquals("Cannot reach the server.", disconnected.failure());
            Reply<UserRepository.Account> timedOut = new Reply<>();
            repository.signIn("employee", SAMPLE_PASSWORD, timedOut);
            assertEquals("The server request timed out.", timedOut.failure());
            assertFalse(SessionManager.getInstance().isSignedIn());
            assertEquals(EMPLOYEE, signIn(repository, "employee").role);
            assertEquals(3, attempts.get());
        }
    }

    @Test
    public void employeeCanEditOwnDetailsButCannotChangeRoleReadOthersOrAdministerAccounts()
            throws Exception {
        FakeBackend api = new FakeBackend();
        api.seed("employee", "owner-id", EMPLOYEE);
        api.seed("another", "other-id", EMPLOYEE);
        try (UserRepository repository = new UserRepository(api)) {
            UserRepository.Account current = signIn(repository, "employee");
            UserRepository.Account other = signIn(repository, "another");
            SessionManager.getInstance().startSession(current);

            Reply<UserRepository.Account> allowed = new Reply<>();
            repository.updateAccount(current, details("employee", EMPLOYEE, ""), allowed);
            assertEquals("owner-id", allowed.success().id);
            assertEquals("ada@example.com", SessionManager.getInstance().getEmail());
            assertEquals(7, api.lastWrite.length());
            assertEquals(SAMPLE_PASSWORD, api.lastWrite.getString("password"));

            Reply<UserRepository.Account> promotion = new Reply<>();
            repository.updateAccount(current, details("employee", MANAGER, ""), promotion);
            assertTrue(promotion.failure().contains("own role"));
            Reply<UserRepository.Account> rename = new Reply<>();
            repository.updateAccount(current, details("someone-else", EMPLOYEE, ""), rename);
            assertTrue(rename.failure().contains("username"));
            Reply<UserRepository.Account> readOther = new Reply<>();
            repository.readAccount("another", readOther);
            assertTrue(readOther.failure().contains("own account"));
            Reply<UserRepository.Account> updateOther = new Reply<>();
            repository.updateAccount(other, details("another", EMPLOYEE, ""), updateOther);
            assertTrue(updateOther.failure().contains("own account"));
            Reply<List<UserRepository.Account>> list = new Reply<>();
            repository.listUsers(list);
            assertTrue(list.failure().contains("Manager"));
            Reply<UserRepository.Account> create = new Reply<>();
            repository.createAccount(context(), details("new-user", EMPLOYEE, SAMPLE_PASSWORD), create);
            assertTrue(create.failure().contains("Manager"));
            Reply<Void> delete = new Reply<>();
            repository.deleteAccount(context(), other, delete);
            assertTrue(delete.failure().contains("Manager"));
            assertEquals(1, api.writes.size());
        }
    }

    @Test
    public void managerCreatesReadsUpdatesAndDeletesDisposableAccountOnFakeBackend() throws Exception {
        FakeBackend api = new FakeBackend();
        api.seed("manager", "manager-id", MANAGER);
        String username = "account-test-" + UUID.randomUUID();
        try (UserRepository repository = new UserRepository(api)) {
            UserRepository.Account manager = signIn(repository, "manager");
            SessionManager.getInstance().startSession(manager);

            Reply<UserRepository.Account> create = new Reply<>();
            repository.createAccount(context(), details(username, EMPLOYEE, SAMPLE_PASSWORD), create);
            UserRepository.Account created = create.success();
            assertEquals(username, created.username);
            assertEquals("Ada", created.firstName);
            assertEquals(7, api.lastWrite.length());
            assertEquals(username, api.lastWrite.getString("username"));
            assertEquals(SAMPLE_PASSWORD, api.lastWrite.getString("password"));

            Reply<List<UserRepository.Account>> list = new Reply<>();
            repository.listUsers(list);
            List<UserRepository.Account> accounts = list.success();
            assertEquals(2, accounts.size());
            assertEquals(username, accounts.get(0).username);
            assertFalse(accounts.get(0).displayName().contains(SAMPLE_PASSWORD));
            for (java.lang.reflect.Field field : UserRepository.Account.class.getDeclaredFields()) {
                assertFalse(field.getName().toLowerCase(java.util.Locale.ROOT).contains("password"));
            }

            Reply<UserRepository.Account> read = new Reply<>();
            repository.readAccount(username, read);
            assertEquals(created.id, read.success().id);

            Reply<UserRepository.Account> update = new Reply<>();
            repository.updateAccount(created, details(username, MANAGER, "changed fixture password"), update);
            UserRepository.Account updated = update.success();
            assertEquals(created.id, updated.id);
            assertEquals(MANAGER, updated.role);
            assertEquals("changed fixture password", api.lastWrite.getString("password"));

            Reply<Void> selfDelete = new Reply<>();
            repository.deleteAccount(context(), manager, selfDelete);
            assertTrue(selfDelete.failure().contains("signed-in account"));
            Reply<Void> delete = new Reply<>();
            repository.deleteAccount(context(), updated, delete);
            assertNull(delete.success());
            Reply<UserRepository.Account> missing = new Reply<>();
            repository.readAccount(username, missing);
            assertTrue(missing.failure().contains("could not be found"));
            assertEquals(Arrays.asList("POST", "PUT", "DELETE"), api.writes);
        }
    }

    private static UserRepository.Account signIn(UserRepository repository, String username) throws Exception {
        Reply<UserRepository.Account> reply = new Reply<>();
        repository.signIn(username, SAMPLE_PASSWORD, reply);
        return reply.success();
    }

    private static Context context() {
        return InstrumentationRegistry.getInstrumentation().getTargetContext();
    }

    private static UserRepository.Details details(String username, String role, String password) {
        return new UserRepository.Details(username, "Ada", "Lovelace",
                "ada@example.com", "0123456789", role, password);
    }

    private static final class Reply<T> implements UserRepository.Callback<T> {
        private final CountDownLatch finished = new CountDownLatch(1);
        private T result;
        private String error;

        @Override
        public void onSuccess(T value) {
            result = value;
            finished.countDown();
        }

        @Override
        public void onError(String message) {
            error = message;
            finished.countDown();
        }

        T success() throws InterruptedException {
            assertTrue("Account callback timed out", finished.await(5, TimeUnit.SECONDS));
            assertNull(error, error);
            return result;
        }

        String failure() throws InterruptedException {
            assertTrue("Account callback timed out", finished.await(5, TimeUnit.SECONDS));
            assertNotNull("Expected request to be rejected", error);
            return error;
        }
    }

    private static final class FakeBackend implements UserRepository.Backend {
        private final Map<String, JSONObject> records = new HashMap<>();
        final List<String> writes = new ArrayList<>();
        JSONObject lastWrite;

        void seed(String name, String id, String role) throws JSONException {
            records.put(name, new JSONObject().put("username", name).put("_id", id)
                    .put("password", SAMPLE_PASSWORD).put("usertype", role));
        }

        @Override
        public Object request(String method, String endpoint, JSONObject body) {
            String[] path = endpoint.split("/");
            assertEquals(ApiConfig.STUDENT_ID, path[1]);
            try {
                if ("read_all_users".equals(path[0])) {
                    assertEquals("GET", method);
                    return new JSONObject().put("users", new JSONArray(records.values()));
                }
                if ("read_user".equals(path[0])) {
                    assertEquals("GET", method);
                    JSONObject record = records.get(path[2]);
                    if (record == null) throw new ApiClient.RequestFailure(404, "Missing fixture account.");
                    return new JSONObject().put("user", record);
                }
                writes.add(method);
                switch (path[0]) {
                    case "create_user":
                        assertEquals("POST", method);
                        lastWrite = body;
                        records.put(body.getString("username"),
                                new JSONObject(body.toString()).put("_id", "new-id"));
                        break;
                    case "update_user":
                        assertEquals("PUT", method);
                        lastWrite = body;
                        records.put(path[2], new JSONObject(body.toString())
                                .put("_id", records.get(path[2]).getString("_id")));
                        break;
                    case "delete_user":
                        assertEquals("DELETE", method);
                        records.remove(path[2]);
                        break;
                    default:
                        throw new AssertionError("Unexpected route");
                }
                return new JSONObject().put("message", "Fixture operation completed");
            } catch (JSONException exception) {
                throw new AssertionError(exception);
            }
        }
    }
}
