package com.ev3remote.modern;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Koneksi Bluetooth Classic (SPP/RFCOMM) ke EV3.
 *
 * Bedanya dengan versi lama:
 *  - connect() dan semua penulisan jalan di thread latar, bukan di thread UI;
 *  - satu objek dipakai bersama, jadi koneksi tidak putus saat layar diputar;
 *  - perintah gerak yang datang beruntun digabung (hanya nilai terakhir dikirim),
 *    supaya EV3 tidak kebanjiran paket saat joystick digeser cepat.
 */
public final class Ev3Connection {

    public enum State { DISCONNECTED, CONNECTING, CONNECTED, FAILED }

    public interface Listener {
        void onStateChanged(State state, String deviceName);
    }

    private static final String TAG = "Ev3";
    private static final UUID SPP_UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");

    private static Ev3Connection instance;

    public static synchronized Ev3Connection get() {
        if (instance == null) instance = new Ev3Connection();
        return instance;
    }

    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    private final Object pendingLock = new Object();
    private final LinkedHashMap<String, byte[]> pending = new LinkedHashMap<>();
    private boolean flushScheduled;

    private volatile BluetoothSocket socket;
    private volatile OutputStream output;
    private volatile State state = State.DISCONNECTED;
    private volatile String address;
    private volatile String deviceName;
    private Listener listener;

    private Ev3Connection() { }

    public State getState() { return state; }
    public String getAddress() { return address; }
    public boolean isConnected() { return state == State.CONNECTED; }

    public void setListener(Listener l) {
        listener = l;
        if (l != null) l.onStateChanged(state, deviceName);
    }

    private void setState(State s) {
        state = s;
        final String name = deviceName;
        main.post(() -> {
            if (listener != null) listener.onStateChanged(s, name);
        });
    }

    /** Hubungkan ke alamat MAC. Izin BLUETOOTH_CONNECT harus sudah diberikan. */
    public void connect(final String mac, final String name) {
        if (mac == null) return;
        if (mac.equals(address) && (state == State.CONNECTED || state == State.CONNECTING)) return;
        address = mac;
        deviceName = name != null ? name : mac;
        setState(State.CONNECTING);
        io.execute(() -> doConnect(mac));
    }

    @SuppressLint("MissingPermission")
    private void doConnect(String mac) {
        closeQuietly();
        BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
        if (adapter == null || !adapter.isEnabled()) {
            setState(State.FAILED);
            return;
        }
        BluetoothDevice device;
        try {
            device = adapter.getRemoteDevice(mac);
            if (device.getName() != null) deviceName = device.getName();
        } catch (IllegalArgumentException | SecurityException e) {
            Log.e(TAG, "Device", e);
            setState(State.FAILED);
            return;
        }
        try {
            adapter.cancelDiscovery();   // butuh BLUETOOTH_SCAN di Android 12+, boleh gagal
        } catch (SecurityException ignored) { }

        BluetoothSocket s = tryOpen(device);
        if (s == null) {
            setState(State.FAILED);
            return;
        }
        try {
            socket = s;
            output = s.getOutputStream();
            startReader(s, s.getInputStream());
        } catch (IOException e) {
            Log.e(TAG, "Streams", e);
            closeQuietly();
            setState(State.FAILED);
            return;
        }
        setState(State.CONNECTED);
        // Sama seperti aplikasi lama: hentikan semua motor lalu bunyi "beep".
        writeNow(new Ev3Command().stop(Ev3Command.PORT_ALL, false).toBytes());
        writeNow(new Ev3Command().led(Ev3Command.LED_GREEN).tone(50, 1000, 200).toBytes());
    }

    /** Coba beberapa cara membuka soket; sebagian HP butuh cara alternatif. */
    @SuppressLint("MissingPermission")
    private BluetoothSocket tryOpen(BluetoothDevice device) {
        List<String> attempts = new ArrayList<>();
        attempts.add("secure");
        attempts.add("insecure");
        attempts.add("channel1");
        for (String how : attempts) {
            BluetoothSocket s = null;
            try {
                switch (how) {
                    case "secure":
                        s = device.createRfcommSocketToServiceRecord(SPP_UUID);
                        break;
                    case "insecure":
                        s = device.createInsecureRfcommSocketToServiceRecord(SPP_UUID);
                        break;
                    default:
                        Method m = device.getClass().getMethod("createRfcommSocket", int.class);
                        s = (BluetoothSocket) m.invoke(device, 1);
                        break;
                }
                s.connect();
                return s;
            } catch (Exception e) {
                Log.w(TAG, "Connect (" + how + ") gagal: " + e);
                if (s != null) {
                    try { s.close(); } catch (IOException ignored) { }
                }
            }
        }
        return null;
    }

    private void startReader(final BluetoothSocket s, final InputStream in) {
        Thread t = new Thread(() -> {
            byte[] buf = new byte[256];
            try {
                // EV3 tidak membalas perintah "no reply"; ini hanya untuk
                // membuang data yang masuk dan mendeteksi koneksi putus.
                while (in.read(buf) >= 0) { /* buang */ }
            } catch (IOException ignored) { }
            if (socket == s) {
                closeQuietly();
                setState(State.DISCONNECTED);
            }
        }, "ev3-reader");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Kirim paket, tapi kalau ada paket lain dengan kunci yang sama yang
     * belum terkirim, paket lama dibuang dan diganti yang terbaru.
     */
    public void sendLatest(String key, byte[] packet) {
        if (!isConnected()) return;
        synchronized (pendingLock) {
            pending.put(key, packet);
            if (flushScheduled) return;
            flushScheduled = true;
        }
        io.execute(this::flush);
    }

    /** Kirim segera (berurutan). Paket gerak yang tertunda dibuang dulu. */
    public void sendNow(final byte[] packet) {
        synchronized (pendingLock) {
            pending.clear();
        }
        io.execute(() -> writeNow(packet));
    }

    private void flush() {
        List<byte[]> toSend;
        synchronized (pendingLock) {
            toSend = new ArrayList<>(pending.size());
            for (Map.Entry<String, byte[]> e : pending.entrySet()) toSend.add(e.getValue());
            pending.clear();
            flushScheduled = false;
        }
        for (byte[] b : toSend) writeNow(b);
    }

    private void writeNow(byte[] b) {
        OutputStream o = output;
        if (o == null) return;
        try {
            o.write(b);
            o.flush();
        } catch (IOException e) {
            Log.e(TAG, "Write", e);
            closeQuietly();
            setState(State.DISCONNECTED);
        }
    }

    /** Hentikan semua motor lalu tutup koneksi. */
    public void disconnect() {
        synchronized (pendingLock) {
            pending.clear();
        }
        io.execute(() -> {
            if (output != null) {
                writeNow(new Ev3Command().stop(Ev3Command.PORT_ALL, false)
                        .led(Ev3Command.LED_GREEN).toBytes());
            }
            closeQuietly();
            setState(State.DISCONNECTED);
        });
    }

    private void closeQuietly() {
        BluetoothSocket s = socket;
        socket = null;
        output = null;
        if (s != null) {
            try { s.close(); } catch (IOException ignored) { }
        }
    }
}
