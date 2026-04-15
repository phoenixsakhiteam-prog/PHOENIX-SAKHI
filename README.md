# SafeSphere Android App

> Native Android app for SafeSphere AI Guardian — detects SOS via Bluetooth HC-05, fetches GPS, and posts alerts directly to Supabase.

## Setup Steps

### Step 1 — Configure Supabase in MainActivity.java
Open `app/src/main/java/com/safesphere/guardian/MainActivity.java` and edit:

```java
private static final String SUPABASE_URL = "https://vadpyotingfkwlmocnsr.supabase.co";
private static final String SUPABASE_ANON_KEY = "YOUR_ANON_PUBLIC_KEY_HERE";
private static final String USER_ID           = "user001";
```

Get URL and ANON_KEY from: **Supabase → Your Project → Settings → API**

Make sure `USER_ID` exists in your Supabase `users` table (run the seed SQL or register manually).

### Step 2 — Open in Android Studio
1. Open Android Studio → **Open** → select the `SafeSphere-Android/` folder
2. Let Gradle sync complete

### Step 3 — Pair HC-05
1. Power on your Arduino + HC-05 circuit
2. On Android: **Settings → Bluetooth → Pair new device**
3. Select `HC-05` (default PIN: `1234` or `0000`)

### Step 4 — Run the App
1. Connect your Android phone via USB (or use emulator for partial testing)
2. Click ▶ **Run** in Android Studio
3. Grant all permissions when prompted (Bluetooth + Location)
4. Tap **Connect to HC-05**
5. You should see ✅ Connected

## How It Works
```
HC-05 sends "SOS_BUTTON" or "SOS_FALL"
     ↓
Android reads via Bluetooth SPP (RFCOMM)
     ↓
Fetches GPS coordinates
     ↓
POST to Supabase REST API → /rest/v1/alerts
     ↓
Admin Dashboard sees it instantly (Supabase Realtime)
```

## Permissions Required
| Permission | Reason |
|---|---|
| BLUETOOTH / BLUETOOTH_CONNECT | Connect to HC-05 |
| ACCESS_FINE_LOCATION | GPS coordinates |
| INTERNET | Supabase API calls |

## Minimum Requirements
- Android 7.0+ (API 24)
- Bluetooth-enabled device
- GPS enabled
