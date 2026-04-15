// ============================================================
//  SafeSphere AI Guardian — Android App
//  File  : MainActivity.java
//  Stack : Java · Bluetooth HC-05 · GPS · Supabase REST API
//  ⚙ CONFIGURE: Set SUPABASE_URL, SUPABASE_ANON_KEY, USER_ID
// ============================================================
package com.safesphere.guardian;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.content.pm.PackageManager;
import android.location.Location;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.google.android.gms.location.FusedLocationProviderClient;
import com.google.android.gms.location.LocationServices;

import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.UUID;

public class MainActivity extends AppCompatActivity {

    // ══════════════════════════════════════════════════════════
    //  ⚙ CONFIGURATION — EDIT THESE VALUES
    // ══════════════════════════════════════════════════════════
    private static final String SUPABASE_URL      = "https://YOUR_PROJECT_ID.supabase.co"; // ← CHANGE
    private static final String SUPABASE_ANON_KEY = "YOUR_ANON_PUBLIC_KEY_HERE";            // ← CHANGE
    private static final String USER_ID           = "user001";  // must exist in Supabase users table
    // ══════════════════════════════════════════════════════════

    private static final String TAG         = "SafeSphere";
    private static final String HC05_NAME   = "HC-05";
    private static final UUID   SPP_UUID    = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");
    private static final int    PERM_REQ    = 101;
    private static final int    BT_INTERVAL = 500;

    // Bluetooth
    private BluetoothAdapter btAdapter;
    private BluetoothSocket  btSocket;
    private InputStream      btIn;
    private boolean          btConnected = false;

    // GPS
    private FusedLocationProviderClient fusedClient;
    private double lastLat = 22.5726, lastLng = 88.3639; // default: Kolkata

    // UI
    private TextView tvStatus, tvLocation, tvLastAlert, tvUser;
    private Button   btnConnect, btnSOS;

    // BT polling handler
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable btPoll = new Runnable() {
        @Override public void run() {
            if (btConnected) {
                readBluetooth();
                handler.postDelayed(this, BT_INTERVAL);
            }
        }
    };

    // ── onCreate ─────────────────────────────────────────────
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        bindViews();
        requestAllPermissions();

        fusedClient = LocationServices.getFusedLocationProviderClient(this);
        fetchLocation();
    }

    // ── UI Binding ───────────────────────────────────────────
    private void bindViews() {
        tvStatus    = findViewById(R.id.tvStatus);
        tvLocation  = findViewById(R.id.tvLocation);
        tvLastAlert = findViewById(R.id.tvLastAlert);
        tvUser      = findViewById(R.id.tvUser);

        tvUser.setText("👤 User ID: " + USER_ID);

        btnConnect = findViewById(R.id.btnConnect);
        btnSOS     = findViewById(R.id.btnManualSOS);

        btnConnect.setOnClickListener(v -> connectBluetooth());
        btnSOS.setOnClickListener(v -> {
            Toast.makeText(this, "🆘 Manual SOS triggered!", Toast.LENGTH_SHORT).show();
            triggerAlert("SOS_BUTTON");
        });
    }

    // ── Permissions ──────────────────────────────────────────
    private void requestAllPermissions() {
        String[] perms;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            perms = new String[]{
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.ACCESS_FINE_LOCATION
            };
        } else {
            perms = new String[]{
                Manifest.permission.BLUETOOTH,
                Manifest.permission.BLUETOOTH_ADMIN,
                Manifest.permission.ACCESS_FINE_LOCATION
            };
        }
        boolean ok = true;
        for (String p : perms)
            if (ContextCompat.checkSelfPermission(this, p) != PackageManager.PERMISSION_GRANTED)
            { ok = false; break; }

        if (!ok) ActivityCompat.requestPermissions(this, perms, PERM_REQ);
        else     tvStatus.setText("✅ Permissions OK — tap Connect");
    }

    @Override
    public void onRequestPermissionsResult(int code, @NonNull String[] perms,
                                           @NonNull int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        for (int r : results)
            if (r != PackageManager.PERMISSION_GRANTED)
            { tvStatus.setText("⚠ Some permissions denied."); return; }
        tvStatus.setText("✅ Permissions OK — tap Connect");
        fetchLocation();
    }

    // ── GPS Location ─────────────────────────────────────────
    private void fetchLocation() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) return;

        fusedClient.getLastLocation().addOnSuccessListener(this, loc -> {
            if (loc != null) {
                lastLat = loc.getLatitude();
                lastLng = loc.getLongitude();
                tvLocation.setText(String.format("📍 %.5f, %.5f", lastLat, lastLng));
            } else {
                tvLocation.setText("📍 Getting GPS fix…");
            }
        });
    }

    // ── Bluetooth Connect ────────────────────────────────────
    private void connectBluetooth() {
        btAdapter = BluetoothAdapter.getDefaultAdapter();
        if (btAdapter == null)     { setStatus("❌ No Bluetooth hardware"); return; }
        if (!btAdapter.isEnabled()){ setStatus("⚠ Enable Bluetooth first"); return; }

        setStatus("🔍 Searching for HC-05…");
        btConnected = false;

        // Permission check
        String btPerm = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            ? Manifest.permission.BLUETOOTH_CONNECT
            : Manifest.permission.BLUETOOTH;
        if (ActivityCompat.checkSelfPermission(this, btPerm) != PackageManager.PERMISSION_GRANTED) {
            setStatus("❌ Bluetooth permission missing."); return;
        }

        // Find HC-05 in paired devices
        BluetoothDevice target = null;
        Set<BluetoothDevice> paired = btAdapter.getBondedDevices();
        for (BluetoothDevice d : paired)
            if (HC05_NAME.equalsIgnoreCase(d.getName())) { target = d; break; }

        if (target == null) { setStatus("❌ HC-05 not paired. Pair it in Settings first."); return; }

        final BluetoothDevice device = target;
        setStatus("🔗 Connecting to " + device.getName() + "…");

        new Thread(() -> {
            try {
                btSocket = device.createRfcommSocketToServiceRecord(SPP_UUID);
                btAdapter.cancelDiscovery();
                btSocket.connect();
                btIn = btSocket.getInputStream();
                btConnected = true;

                runOnUiThread(() -> {
                    setStatus("✅ Connected to HC-05");
                    btnConnect.setText("Reconnect");
                });
                handler.post(btPoll);

            } catch (IOException e) {
                btConnected = false;
                Log.e(TAG, "BT connect failed", e);
                runOnUiThread(() -> setStatus("❌ BT failed: " + e.getMessage()));
            }
        }).start();
    }

    // ── Read Bluetooth Data ───────────────────────────────────
    private void readBluetooth() {
        if (btIn == null) return;
        try {
            if (btIn.available() > 0) {
                byte[] buf = new byte[256];
                int n = btIn.read(buf);
                String msg = new String(buf, 0, n).trim();
                Log.d(TAG, "BT: " + msg);

                if (msg.contains("SOS_BUTTON")) {
                    runOnUiThread(() -> tvLastAlert.setText("📡 Signal: SOS_BUTTON"));
                    triggerAlert("SOS_BUTTON");
                } else if (msg.contains("SOS_FALL")) {
                    runOnUiThread(() -> tvLastAlert.setText("📡 Signal: SOS_FALL"));
                    triggerAlert("SOS_FALL");
                }
            }
        } catch (IOException e) {
            btConnected = false;
            Log.e(TAG, "BT read error", e);
            runOnUiThread(() -> setStatus("⚠ BT disconnected — tap Reconnect"));
        }
    }

    // ── Trigger Alert: fetch GPS → POST to Supabase ──────────
    private void triggerAlert(String alertType) {
        // Always refresh location before sending
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED) {
            fusedClient.getLastLocation().addOnSuccessListener(this, loc -> {
                if (loc != null) {
                    lastLat = loc.getLatitude();
                    lastLng = loc.getLongitude();
                    tvLocation.setText(String.format("📍 %.5f, %.5f", lastLat, lastLng));
                }
                postAlertToSupabase(alertType, lastLat, lastLng);
            });
        } else {
            postAlertToSupabase(alertType, lastLat, lastLng);
        }
    }

    // ── POST directly to Supabase REST API ───────────────────
    private void postAlertToSupabase(String alertType, double lat, double lng) {
        new Thread(() -> {
            try {
                // Supabase REST endpoint for inserting into "alerts" table
                URL url = new URL(SUPABASE_URL + "/rest/v1/alerts");
                HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("POST");
                conn.setRequestProperty("Content-Type",  "application/json");
                conn.setRequestProperty("apikey",        SUPABASE_ANON_KEY);
                conn.setRequestProperty("Authorization", "Bearer " + SUPABASE_ANON_KEY);
                conn.setRequestProperty("Prefer",        "return=representation");
                conn.setDoOutput(true);
                conn.setConnectTimeout(7000);
                conn.setReadTimeout(7000);

                // Build JSON body
                JSONObject body = new JSONObject();
                body.put("user_id",    USER_ID);
                body.put("alert_type", alertType);
                body.put("latitude",   lat);
                body.put("longitude",  lng);
                body.put("status",     "active");
                // Supabase auto-generates id (uuid) and timestamp (default now())

                byte[] data = body.toString().getBytes(StandardCharsets.UTF_8);
                OutputStream os = conn.getOutputStream();
                os.write(data);
                os.flush();

                int code = conn.getResponseCode();
                conn.disconnect();

                runOnUiThread(() -> {
                    if (code == 201 || code == 200) {
                        tvLastAlert.setText("✅ Alert sent: " + alertType);
                        Toast.makeText(this, "🚨 SOS Sent!", Toast.LENGTH_LONG).show();
                    } else {
                        tvLastAlert.setText("⚠ Server error: HTTP " + code);
                    }
                });

            } catch (Exception e) {
                Log.e(TAG, "API error", e);
                runOnUiThread(() -> tvLastAlert.setText("❌ Network error: " + e.getMessage()));
            }
        }).start();
    }

    // ── Helpers ──────────────────────────────────────────────
    private void setStatus(String msg) { tvStatus.setText(msg); }

    @Override
    protected void onResume() { super.onResume(); fetchLocation(); }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        handler.removeCallbacks(btPoll);
        try { if (btSocket != null) btSocket.close(); } catch (IOException ignored) {}
    }
}
