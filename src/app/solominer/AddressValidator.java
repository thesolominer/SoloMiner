package app.solominer;

import java.util.Arrays;
import java.util.Locale;

/** Checksum validation for Bitcoin mainnet addresses (1..., 3..., bc1q..., bc1p...). */
final class AddressValidator {
    private static final String B58 = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz";
    private static final String B32 = "qpzry9x8gf2tvdw0s3jn54khce6mua7l";

    static boolean isValid(String a) { return script(a) != null; }

    /**
     * The output script that pays this address (what appears in a transaction that sends coins
     * to it), or null if the address is not a valid mainnet address.
     */
    static byte[] script(String a) {
        if (a == null) return null;
        a = a.trim();
        if (a.length() < 26 || a.length() > 90) return null;
        // Locale.ROOT: on a Turkish-locale phone the default toLowerCase/toUpperCase map I/i to dotless/dotted forms
        String low = a.toLowerCase(Locale.ROOT);
        if (low.startsWith("bc1")) return a.equals(low) || a.equals(a.toUpperCase(Locale.ROOT)) ? bech32(low) : null;
        return base58(a);
    }

    private static byte[] base58(String a) {
        byte[] out = new byte[25];
        for (int i = 0; i < a.length(); i++) {
            int carry = B58.indexOf(a.charAt(i));
            if (carry < 0) return null;
            for (int j = 24; j >= 0; j--) {
                carry += 58 * (out[j] & 0xff);
                out[j] = (byte) carry;
                carry >>>= 8;
            }
            if (carry != 0) return null;
        }
        if (out[0] != 0x00 && out[0] != 0x05) return null;
        if ((out[0] == 0) != (a.charAt(0) == '1')) return null;
        byte[] sum = Sha256.sha256d(Arrays.copyOfRange(out, 0, 21));
        for (int i = 0; i < 4; i++) if (sum[i] != out[21 + i]) return null;
        byte[] s;
        if (out[0] == 0) { // pay to public key hash
            s = new byte[25];
            s[0] = 0x76; s[1] = (byte) 0xa9; s[2] = 20; s[23] = (byte) 0x88; s[24] = (byte) 0xac;
            System.arraycopy(out, 1, s, 3, 20);
        } else {           // pay to script hash
            s = new byte[23];
            s[0] = (byte) 0xa9; s[1] = 20; s[22] = (byte) 0x87;
            System.arraycopy(out, 1, s, 2, 20);
        }
        return s;
    }

    private static byte[] bech32(String a) {
        int n = a.length() - 3;
        if (n < 7) return null;
        int[] d = new int[n];
        for (int i = 0; i < n; i++) {
            d[i] = B32.indexOf(a.charAt(3 + i));
            if (d[i] < 0) return null;
        }
        int chk = 1;
        int[] hrp = {3, 3, 0, 2, 3}; // expanded "bc"
        for (int v : hrp) chk = step(chk, v);
        for (int v : d) chk = step(chk, v);
        int ver = d[0];
        if (ver > 16) return null;
        if (chk != (ver == 0 ? 1 : 0x2bc830a3)) return null;
        // convert the 5-bit groups (without version and checksum) to the witness program bytes
        byte[] prog = new byte[(n - 7) * 5 / 8];
        int acc = 0, bits = 0, len = 0;
        for (int i = 1; i < n - 6; i++) {
            acc = ((acc << 5) | d[i]) & 0xfff;
            bits += 5;
            if (bits >= 8) { bits -= 8; prog[len++] = (byte) (acc >>> bits); }
        }
        if (bits >= 5 || (acc & ((1 << bits) - 1)) != 0) return null;
        if (ver == 0 ? (len != 20 && len != 32) : (len < 2 || len > 40)) return null;
        byte[] s = new byte[2 + len];
        s[0] = (byte) (ver == 0 ? 0 : 0x50 + ver);
        s[1] = (byte) len;
        System.arraycopy(prog, 0, s, 2, len);
        return s;
    }

    private static int step(int chk, int v) {
        int[] gen = {0x3b6a57b2, 0x26508e6d, 0x1ea119fa, 0x3d4233dd, 0x2a1462b3};
        int top = chk >>> 25;
        chk = ((chk & 0x1ffffff) << 5) ^ v;
        for (int i = 0; i < 5; i++) if (((top >> i) & 1) != 0) chk ^= gen[i];
        return chk;
    }
}
