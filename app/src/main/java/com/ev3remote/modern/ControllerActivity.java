package com.ev3remote.modern;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Display;
import android.view.View;
import android.view.WindowInsets;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Set;

/**
 * Layar utama: joystick + 2 slider, sama seperti RemotEV3 lama,
 * tapi memakai izin dan API Bluetooth Android modern (Android 12–16+).
 */
public class ControllerActivity extends Activity implements
        ControllerView.PowerChangeListener,
        SliderView.ChangeListener,
        Ev3Connection.Listener {

    private static final String PREFS = "ControllerSettings";   // sama dengan aplikasi lama
    private static final int REQ_PERMISSION = 1;
    private static final int REQ_ENABLE_BT = 2;
    private static final int NEXT_NONE = 0;
    private static final int NEXT_CONNECT = 1;
    private static final int NEXT_SETTINGS = 2;

    private final Ev3Connection connection = Ev3Connection.get();

    private ControllerView controllerView;
    private SliderView slider1View, slider2View;
    private TextView statusView, leftChannelView, rightChannelView, leftPowerView, rightPowerView;
    private Button connectButton;

    private String btAddress, btName;
    private String leftMotor, rightMotor, slider1, slider2;
    private boolean leftReverse, rightReverse, useOrientation, slider1Sticky, slider2Sticky;

    private boolean stopped = true;
    private boolean userDisconnected;
    private int pendingNext = NEXT_NONE;

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_controller);
        applyEdgeToEdgeInsets();

        statusView = findViewById(R.id.status);
        connectButton = findViewById(R.id.btn_connect);
        leftChannelView = findViewById(R.id.left_channel);
        rightChannelView = findViewById(R.id.right_channel);
        leftPowerView = findViewById(R.id.left_power);
        rightPowerView = findViewById(R.id.right_power);
        controllerView = findViewById(R.id.controller);
        slider1View = findViewById(R.id.slider1);
        slider2View = findViewById(R.id.slider2);

        loadSettings();
        if (savedInstanceState != null) {
            userDisconnected = savedInstanceState.getBoolean("userDisconnected", false);
        }

        controllerView.setPowerChangeListener(this);
        slider1View.setChangeListener(this);
        slider2View.setChangeListener(this);
        applySettingsToViews();

        connectButton.setOnClickListener(v -> {
            Ev3Connection.State s = connection.getState();
            if (s == Ev3Connection.State.CONNECTED || s == Ev3Connection.State.CONNECTING) {
                userDisconnected = true;
                connection.disconnect();
            } else {
                userDisconnected = false;
                ensureBluetooth(NEXT_CONNECT);
            }
        });
        findViewById(R.id.btn_settings).setOnClickListener(v -> ensureBluetooth(NEXT_SETTINGS));

        if (savedInstanceState == null
                && getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("NotConfigured", true)) {
            ensureBluetooth(NEXT_SETTINGS);
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("userDisconnected", userDisconnected);
    }

    @Override
    protected void onResume() {
        super.onResume();
        connection.setListener(this);
        controllerView.setDisplayRotation(currentRotation());
        controllerView.setUseOrientation(this, useOrientation);
        stopped = false;
        if (btAddress != null && !userDisconnected && hasConnectPermission() && isBluetoothOn()) {
            connection.connect(btAddress, btName);
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        controllerView.setUseOrientation(this, false);
        stopControl();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        connection.setListener(null);
        if (isFinishing()) connection.disconnect();
    }

    /** Android 15+ memaksa tampilan edge-to-edge; beri padding agar tidak tertutup status/nav bar. */
    private void applyEdgeToEdgeInsets() {
        if (Build.VERSION.SDK_INT < 35) return;
        View root = findViewById(R.id.root);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            android.graphics.Insets i = insets.getInsets(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            v.setPadding(i.left, i.top, i.right, i.bottom);
            return WindowInsets.CONSUMED;
        });
    }

    @SuppressWarnings("deprecation")
    private int currentRotation() {
        Display d = Build.VERSION.SDK_INT >= 30 ? getDisplay() : getWindowManager().getDefaultDisplay();
        return d != null ? d.getRotation() : 0;
    }

    // ------------------------------------------------------------------ Bluetooth readiness

    private boolean hasConnectPermission() {
        return Build.VERSION.SDK_INT < 31
                || checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                == PackageManager.PERMISSION_GRANTED;
    }

    private boolean isBluetoothOn() {
        BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
        return a != null && a.isEnabled();
    }

    /** Pastikan ada Bluetooth, izin sudah diberi, dan Bluetooth menyala; lalu lanjut. */
    @SuppressWarnings("deprecation")
    private void ensureBluetooth(int next) {
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null) {
            toast(R.string.bluetooth_not_supported);
            return;
        }
        pendingNext = next;
        if (!hasConnectPermission()) {
            requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, REQ_PERMISSION);
            return;
        }
        if (!adapter.isEnabled()) {
            try {
                startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), REQ_ENABLE_BT);
            } catch (ActivityNotFoundException | SecurityException e) {
                toast(R.string.bluetooth_off);
            }
            return;
        }
        runPending();
    }

    private void runPending() {
        int next = pendingNext;
        pendingNext = NEXT_NONE;
        if (next == NEXT_CONNECT) {
            if (btAddress == null) settingsDialog();
            else connection.connect(btAddress, btName);
        } else if (next == NEXT_SETTINGS) {
            settingsDialog();
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode != REQ_PERMISSION) return;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
            ensureBluetooth(pendingNext);
        } else {
            pendingNext = NEXT_NONE;
            new AlertDialog.Builder(this)
                    .setMessage(R.string.bluetooth_permission_needed)
                    .setPositiveButton(R.string.settings, (d, w) -> {
                        Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", getPackageName(), null));
                        startActivity(i);
                    })
                    .setNegativeButton(R.string.settings_cancel, null)
                    .show();
        }
    }

    @Override
    @SuppressWarnings("deprecation")
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_ENABLE_BT) {
            if (resultCode == RESULT_OK) runPending();
            else {
                pendingNext = NEXT_NONE;
                toast(R.string.bluetooth_off);
            }
        }
    }

    // ------------------------------------------------------------------ connection state

    @Override
    public void onStateChanged(Ev3Connection.State state, String deviceName) {
        String name = deviceName != null ? deviceName : (btName != null ? btName : "EV3");
        switch (state) {
            case CONNECTING:
                statusView.setText(getString(R.string.status_connecting, name));
                connectButton.setText(R.string.disconnect);
                break;
            case CONNECTED:
                statusView.setText(getString(R.string.status_connected, name));
                connectButton.setText(R.string.disconnect);
                break;
            case FAILED:
                statusView.setText(R.string.status_failed);
                connectButton.setText(R.string.connect);
                break;
            default:
                statusView.setText(btAddress == null
                        ? R.string.status_not_configured : R.string.status_disconnected);
                connectButton.setText(R.string.connect);
                break;
        }
    }

    // ------------------------------------------------------------------ driving

    private void stopControl() {
        stopped = true;
        leftPowerView.setText("0");
        rightPowerView.setText("0");
        if (connection.isConnected()) {
            connection.sendNow(new Ev3Command().stop(Ev3Command.PORT_ALL, false).toBytes());
        }
    }

    private static int toPercent(float v) {
        return Math.round(Math.max(-1f, Math.min(1f, v)) * 100f);
    }

    @Override
    public void onPowerChanged(float left, float right) {
        if (stopped) return;
        leftPowerView.setText(String.valueOf(toPercent(left)));
        rightPowerView.setText(String.valueOf(toPercent(right)));
        if (!connection.isConnected()) return;

        int lp = Ev3Command.portFromLetter(leftMotor);
        int rp = Ev3Command.portFromLetter(rightMotor);
        if (lp == 0 && rp == 0) return;
        int l = toPercent(leftReverse ? -left : left);
        int r = toPercent(rightReverse ? -right : right);

        Ev3Command cmd = new Ev3Command();
        if (l == 0 && r == 0) {
            cmd.stop(lp | rp, false);
        } else if (l == r || lp == 0 || rp == 0 || lp == rp) {
            int ports = lp | rp;
            cmd.speed(ports, lp != 0 ? l : r).start(ports);
        } else {
            cmd.speed(lp, l).speed(rp, r).start(lp | rp);
        }
        connection.sendLatest("drive", cmd.toBytes());
    }

    @Override
    public void onSliderPositionChanged(SliderView slider) {
        if (stopped || !connection.isConnected()) return;
        String key;
        int port;
        if (slider == slider1View) {
            key = "slider1";
            port = Ev3Command.portFromLetter(slider1);
        } else if (slider == slider2View) {
            key = "slider2";
            port = Ev3Command.portFromLetter(slider2);
        } else {
            return;
        }
        if (port == 0) return;
        int p = toPercent(slider.getPosition());
        connection.sendLatest(key, new Ev3Command().power(port, p).start(port).toBytes());
    }

    // ------------------------------------------------------------------ settings

    private void loadSettings() {
        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        btAddress = sp.getString("BluetoothAddress", null);
        btName = sp.getString("BluetoothName", null);
        leftMotor = sp.getString("LeftMotor", null);
        rightMotor = sp.getString("RightMotor", null);
        leftReverse = sp.getBoolean("LeftReverse", false);
        rightReverse = sp.getBoolean("RightReverse", false);
        useOrientation = sp.getBoolean("UseOrientation", false);
        slider1 = sp.getString("Slider1", null);
        slider2 = sp.getString("Slider2", null);
        slider1Sticky = sp.getBoolean("Slider1Sticky", false);
        slider2Sticky = sp.getBoolean("Slider2Sticky", false);
    }

    private void applySettingsToViews() {
        leftChannelView.setText(leftMotor != null ? leftMotor : getString(R.string.none));
        rightChannelView.setText(rightMotor != null ? rightMotor : getString(R.string.none));
        slider1View.setEnabled(slider1 != null);
        slider2View.setEnabled(slider2 != null);
        slider1View.setSticky(slider1Sticky);
        slider2View.setSticky(slider2Sticky);
        setRequestedOrientation(useOrientation
                ? ActivityInfo.SCREEN_ORIENTATION_LOCKED
                : ActivityInfo.SCREEN_ORIENTATION_FULL_USER);
        onStateChanged(connection.getState(), null);
    }

    /** Satu item di daftar perangkat Bluetooth. */
    private static final class DeviceItem {
        final String name, address;
        DeviceItem(String name, String address) { this.name = name; this.address = address; }
        @Override public String toString() {
            if (address == null) return name;
            return (name != null ? name : "?") + "  (" + address + ")";
        }
    }

    private static int portIndex(String letter) {
        return letter == null ? 0 : (letter.charAt(0) - 'A') + 1;
    }

    private static String portLetter(Spinner s) {
        Object o = s.getSelectedItem();
        String v = o != null ? o.toString() : null;
        return (v != null && v.length() == 1 && v.charAt(0) >= 'A' && v.charAt(0) <= 'D') ? v : null;
    }

    @SuppressLint("MissingPermission")
    private void settingsDialog() {
        stopControl();
        View v = getLayoutInflater().inflate(R.layout.settings, null);

        ArrayList<DeviceItem> devices = new ArrayList<>();
        devices.add(new DeviceItem(getString(R.string.select_device), null));
        int selected = 0;
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter != null && hasConnectPermission()) {
            try {
                Set<BluetoothDevice> bonded = adapter.getBondedDevices();
                if (bonded != null) {
                    for (BluetoothDevice d : bonded) {
                        devices.add(new DeviceItem(d.getName(), d.getAddress()));
                        if (d.getAddress().equals(btAddress)) selected = devices.size() - 1;
                    }
                }
            } catch (SecurityException ignored) { }
        }

        final Spinner btSpinner = v.findViewById(R.id.bt_spinner);
        ArrayAdapter<DeviceItem> ad = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, devices);
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        btSpinner.setAdapter(ad);
        btSpinner.setSelection(selected);

        final Spinner leftSp = v.findViewById(R.id.left_motor);
        final Spinner rightSp = v.findViewById(R.id.right_motor);
        final Spinner s1Sp = v.findViewById(R.id.slider1_motor);
        final Spinner s2Sp = v.findViewById(R.id.slider2_motor);
        final CheckBox leftRev = v.findViewById(R.id.left_reverse);
        final CheckBox rightRev = v.findViewById(R.id.right_reverse);
        final CheckBox orient = v.findViewById(R.id.use_orientation);
        final CheckBox s1Sticky = v.findViewById(R.id.slider1_sticky);
        final CheckBox s2Sticky = v.findViewById(R.id.slider2_sticky);

        leftSp.setSelection(portIndex(leftMotor));
        rightSp.setSelection(portIndex(rightMotor));
        s1Sp.setSelection(portIndex(slider1));
        s2Sp.setSelection(portIndex(slider2));
        leftRev.setChecked(leftReverse);
        rightRev.setChecked(rightReverse);
        s1Sticky.setChecked(slider1Sticky);
        s2Sticky.setChecked(slider2Sticky);
        if (controllerView.hasOrientationSensor()) {
            orient.setChecked(useOrientation);
        } else {
            useOrientation = false;
            orient.setVisibility(View.GONE);
        }

        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle(R.string.settings_title)
                .setView(v)
                .setPositiveButton(R.string.settings_ok, (dlg, which) -> {
                    DeviceItem dev = (DeviceItem) btSpinner.getSelectedItem();
                    String oldAddress = btAddress;
                    btAddress = dev != null ? dev.address : null;
                    btName = dev != null && dev.address != null ? dev.name : null;
                    leftMotor = portLetter(leftSp);
                    rightMotor = portLetter(rightSp);
                    slider1 = portLetter(s1Sp);
                    slider2 = portLetter(s2Sp);
                    leftReverse = leftRev.isChecked();
                    rightReverse = rightRev.isChecked();
                    useOrientation = orient.getVisibility() == View.VISIBLE && orient.isChecked();
                    slider1Sticky = s1Sticky.isChecked();
                    slider2Sticky = s2Sticky.isChecked();
                    saveSettings();
                    applySettingsToViews();
                    controllerView.setUseOrientation(this, useOrientation);
                    stopped = false;

                    if (btAddress == null) {
                        connection.disconnect();
                    } else if (!btAddress.equals(oldAddress) || !connection.isConnected()) {
                        userDisconnected = false;
                        connection.connect(btAddress, btName);
                    }
                })
                .setNegativeButton(R.string.settings_cancel, (dlg, which) -> stopped = false);

        if (devices.size() == 1) {
            b.setMessage(R.string.no_paired_devices);
            b.setNeutralButton(R.string.open_bt_settings, (dlg, which) -> {
                try {
                    startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));
                } catch (ActivityNotFoundException ignored) { }
            });
        }
        b.setOnCancelListener(dlg -> stopped = false);
        b.show();
    }

    private void saveSettings() {
        SharedPreferences.Editor e = getSharedPreferences(PREFS, MODE_PRIVATE).edit();
        putOrRemove(e, "BluetoothAddress", btAddress);
        putOrRemove(e, "BluetoothName", btName);
        putOrRemove(e, "LeftMotor", leftMotor);
        putOrRemove(e, "RightMotor", rightMotor);
        putOrRemove(e, "Slider1", slider1);
        putOrRemove(e, "Slider2", slider2);
        e.putBoolean("LeftReverse", leftReverse);
        e.putBoolean("RightReverse", rightReverse);
        e.putBoolean("UseOrientation", useOrientation);
        e.putBoolean("Slider1Sticky", slider1Sticky);
        e.putBoolean("Slider2Sticky", slider2Sticky);
        e.putBoolean("NotConfigured", false);
        e.apply();
    }

    private static void putOrRemove(SharedPreferences.Editor e, String key, String value) {
        if (value == null) e.remove(key);
        else e.putString(key, value);
    }

    private void toast(int res) {
        Toast.makeText(this, res, Toast.LENGTH_LONG).show();
    }
}
