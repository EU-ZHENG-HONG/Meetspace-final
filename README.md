# MeetSpace

MeetSpace is an Android room-booking app for MAL2017 Assessment 2. Employees can request a room, track their bookings, and request cancellation. Managers can review requests and confirm reservations for themselves or another user. The app includes five meeting rooms and two seminar rooms.

## Requirements

- Android Studio with the Android SDK Platform for API 37 installed. The project uses the Gradle 9.6.0 wrapper and requests JDK 25 for the Gradle daemon.
- An Android emulator or physical device running API 24 or higher. API 37 is the verified emulator version.
- Access to the University of Plymouth network or VPN and a Manager or Employee account for the configured coursework database. The device running the app must be able to reach the course API.

## Run in Android Studio

1. Clone the `meetspace-assessment-2` branch. If you downloaded a ZIP of this branch, extract it and continue at step 2.

   ```sh
   git clone --branch meetspace-assessment-2 --single-branch https://github.com/EU-ZHENG-HONG/Meetspace-final.git
   ```

2. Open the folder containing `settings.gradle.kts` in Android Studio and sync Gradle. Allow the first sync to download dependencies. If the API 37 platform is missing, install it from **SDK Manager**, then sync again.
3. Connect to the university VPN. Start an emulator in **Device Manager** or connect a physical device with USB debugging enabled.
4. Select the **app** run configuration and your device, then click **Run**. Sign in with a coursework account's username and password. The app opens the Employee or Manager screen according to the account's role.

The app is already configured for the submitted coursework database. If sign-in times out, check the VPN and confirm that the device or emulator can reach the configured API host. [API configuration](app/src/main/java/com/example/meetspace/ApiConfig.java) · [Course API documentation](http://10.240.72.28/comp2000/coursework/docs)

## Try the booking workflow

1. Sign in as an Employee. In **Room reservation**, choose a future date, start time, and end time. Review and submit a request for an available room, then check its status in **My bookings**.
2. Sign out and sign in as a Manager on the same installation. Open **Requests** and review the oldest pending request. If you reject it, enter a reason for the Employee.
3. In **New booking**, select yourself or another user, choose a time, and select **Check room availability**. Review an available room and confirm the booking. If you booked for another user, sign in as that user on the same installation and check **My bookings**.

Accounts come from the course API. Room and booking records are stored in SQLite on the device. Keep the same device and installation when switching roles so both accounts use the same booking records.

## Build and test

Run these commands from the project root.

| Task | Windows PowerShell | macOS or Linux |
| --- | --- | --- |
| Build, run unit tests, and run lint | `.\gradlew.bat assembleDebug testDebugUnitTest lintDebug` | `sh ./gradlew assembleDebug testDebugUnitTest lintDebug` |
| Run instrumented tests on a connected test device | `.\gradlew.bat connectedDebugAndroidTest` | `sh ./gradlew connectedDebugAndroidTest` |

Use a test emulator or test device for the instrumented suite. The automated tests use local SQLite and simulated API responses.

- The debug APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.
- The HTML lint report is generated at `app/build/reports/lint-results-debug.html`.
