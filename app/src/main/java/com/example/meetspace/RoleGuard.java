package com.example.meetspace;

import android.app.Activity;
import android.content.Intent;

public final class RoleGuard {

    private RoleGuard() {
    }

    public static boolean requireEmployee(Activity activity) {
        return requireRole(
                activity,
                SessionManager.ROLE_EMPLOYEE
        );
    }

    public static boolean requireManager(Activity activity) {
        return requireRole(
                activity,
                SessionManager.ROLE_MANAGER
        );
    }

    private static boolean requireRole(
            Activity activity,
            String requiredRole
    ) {
        if (activity.isFinishing() || activity.isDestroyed()) {
            return false;
        }

        SessionManager session = SessionManager.getInstance();

        if (session.isSignedIn()
                && requiredRole.equals(session.getRole())) {
            return true;
        }

        session.clear();

        Intent intent = new Intent(activity, MainActivity.class);
        intent.addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK
                        | Intent.FLAG_ACTIVITY_CLEAR_TASK
        );

        activity.startActivity(intent);
        activity.finish();

        return false;
    }
}