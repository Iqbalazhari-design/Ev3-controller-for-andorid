package com.ev3remote.modern;

import java.io.ByteArrayOutputStream;

/**
 * Pembuat paket "Direct Command" EV3 (tanpa balasan), sama persis dengan
 * format yang dipakai aplikasi lama (port Java dari Lego EV3 API).
 *
 * Format paket:
 *   [panjang LE 2 byte][nomor urut LE 2 byte][0x80 = direct, no reply]
 *   [ukuran global][ukuran lokal] lalu opcode + parameter.
 * Parameter 1 byte ditulis sebagai 0x81 nilai, 2 byte sebagai 0x82 lo hi.
 */
public final class Ev3Command {

    public static final int PORT_A = 1;
    public static final int PORT_B = 2;
    public static final int PORT_C = 4;
    public static final int PORT_D = 8;
    public static final int PORT_ALL = 15;

    private static final int DIRECT_NO_REPLY = 0x80;
    private static final int OP_OUTPUT_STOP = 0xA3;
    private static final int OP_OUTPUT_POWER = 0xA4;
    private static final int OP_OUTPUT_SPEED = 0xA5;
    private static final int OP_OUTPUT_START = 0xA6;
    private static final int OP_UI_WRITE = 0x82;
    private static final int UI_WRITE_LED = 0x1B;
    private static final int OP_SOUND = 0x94;
    private static final int SOUND_TONE = 0x01;

    public static final int LED_OFF = 0;
    public static final int LED_GREEN = 1;

    private static int sequence = 0;

    private final ByteArrayOutputStream out = new ByteArrayOutputStream(32);

    public Ev3Command() {
        int seq = nextSequence();
        out.write(0);                 // panjang (diisi di toBytes)
        out.write(0);
        out.write(seq & 0xFF);
        out.write((seq >> 8) & 0xFF);
        out.write(DIRECT_NO_REPLY);
        out.write(0);                 // global vars
        out.write(0);                 // local vars
    }

    private static synchronized int nextSequence() {
        sequence = (sequence + 1) & 0xFFFF;
        return sequence;
    }

    private Ev3Command op(int opcode) {
        out.write(opcode & 0xFF);
        return this;
    }

    private Ev3Command lc1(int value) {
        out.write(0x81);
        out.write(value & 0xFF);
        return this;
    }

    private Ev3Command lc2(int value) {
        out.write(0x82);
        out.write(value & 0xFF);
        out.write((value >> 8) & 0xFF);
        return this;
    }

    private static int clamp100(int v) {
        return Math.max(-100, Math.min(100, v));
    }

    /** Atur kecepatan (dengan regulasi) motor pada port tertentu, -100..100. */
    public Ev3Command speed(int ports, int speed) {
        return op(OP_OUTPUT_SPEED).lc1(0).lc1(ports).lc1(clamp100(speed));
    }

    /** Atur daya (tanpa regulasi) motor pada port tertentu, -100..100. */
    public Ev3Command power(int ports, int power) {
        return op(OP_OUTPUT_POWER).lc1(0).lc1(ports).lc1(clamp100(power));
    }

    public Ev3Command start(int ports) {
        return op(OP_OUTPUT_START).lc1(0).lc1(ports);
    }

    public Ev3Command stop(int ports, boolean brake) {
        return op(OP_OUTPUT_STOP).lc1(0).lc1(ports).lc1(brake ? 1 : 0);
    }

    public Ev3Command tone(int volume, int frequency, int durationMs) {
        return op(OP_SOUND).op(SOUND_TONE).lc1(volume).lc2(frequency).lc2(durationMs);
    }

    public Ev3Command led(int pattern) {
        return op(OP_UI_WRITE).op(UI_WRITE_LED).lc1(pattern);
    }

    public byte[] toBytes() {
        byte[] b = out.toByteArray();
        int len = b.length - 2;
        b[0] = (byte) (len & 0xFF);
        b[1] = (byte) ((len >> 8) & 0xFF);
        return b;
    }

    /** "A".."D" -> bitmask port, selain itu 0. */
    public static int portFromLetter(String letter) {
        if (letter == null) return 0;
        switch (letter) {
            case "A": return PORT_A;
            case "B": return PORT_B;
            case "C": return PORT_C;
            case "D": return PORT_D;
            default: return 0;
        }
    }
}
