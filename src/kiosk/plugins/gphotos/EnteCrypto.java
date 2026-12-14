// SPDX-License-Identifier: Apache-2.0
package kiosk.plugins.gphotos;

import java.io.IOException;

/**
 * The two libsodium constructions Ente uses, in plain Java because Android 7 has no ChaCha20-Poly1305 and no
 * libsodium: secretbox (XSalsa20-Poly1305) opens each file's key, and secretstream (XChaCha20-Poly1305) opens
 * metadata and the photo itself. Decryption only. Tests check it against libsodium's own output.
 */
final class EnteCrypto {
    static final int KEY_BYTES = 32;
    static final int MAC_BYTES = 16;
    /** Ente encrypts files in chunks of this many plaintext bytes. Each chunk gains one tag byte and a MAC. */
    static final int STREAM_CHUNK = 4 * 1024 * 1024;
    private static final int STREAM_HEADER_BYTES = 24;
    private static final int STREAM_OVERHEAD = 1 + MAC_BYTES;
    private static final int TAG_FINAL = 3;
    private static final int TAG_REKEY = 2;

    private EnteCrypto() {}

    // ---- Text encodings -------------------------------------------------------------------------------------

    private static final String BASE58 = "123456789ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz";

    /** Bitcoin-style base58, which Ente uses for the key at the end of an album link. */
    static byte[] base58(String text) {
        byte[] bytes = new byte[text.length()];
        int size = 0;
        for (int i = 0; i < text.length(); i++) {
            int carry = BASE58.indexOf(text.charAt(i));
            if (carry < 0) throw new IllegalArgumentException("Not base58");
            for (int j = 0; j < size; j++) {
                carry += (bytes[j] & 0xFF) * 58;
                bytes[j] = (byte) carry;
                carry >>>= 8;
            }
            while (carry > 0) {
                bytes[size++] = (byte) carry;
                carry >>>= 8;
            }
        }
        int zeros = 0;
        while (zeros < text.length() && text.charAt(zeros) == '1') zeros++;
        byte[] out = new byte[zeros + size];
        for (int i = 0; i < size; i++) out[zeros + i] = bytes[size - 1 - i];
        return out;
    }

    static byte[] hex(String text) {
        if (text.length() % 2 != 0) throw new IllegalArgumentException("Not hex");
        byte[] out = new byte[text.length() / 2];
        for (int i = 0; i < out.length; i++) {
            int high = Character.digit(text.charAt(2 * i), 16), low = Character.digit(text.charAt(2 * i + 1), 16);
            if (high < 0 || low < 0) throw new IllegalArgumentException("Not hex");
            out[i] = (byte) (high << 4 | low);
        }
        return out;
    }

    /** Standard base64, padded or not. java.util.Base64 needs Android 8 and android.util.Base64 is absent from tests. */
    static byte[] base64(String text) {
        int length = text.length();
        while (length > 0 && text.charAt(length - 1) == '=') length--;
        byte[] out = new byte[length * 3 / 4];
        int buffer = 0, bits = 0, at = 0;
        for (int i = 0; i < length; i++) {
            char c = text.charAt(i);
            int value;
            if (c >= 'A' && c <= 'Z') value = c - 'A';
            else if (c >= 'a' && c <= 'z') value = c - 'a' + 26;
            else if (c >= '0' && c <= '9') value = c - '0' + 52;
            else if (c == '+') value = 62;
            else if (c == '/') value = 63;
            else throw new IllegalArgumentException("Not base64");
            buffer = buffer << 6 | value;
            bits += 6;
            if (bits >= 8) {
                bits -= 8;
                out[at++] = (byte) (buffer >> bits);
            }
        }
        return at == out.length ? out : java.util.Arrays.copyOf(out, at);
    }

    // ---- Secretbox: XSalsa20-Poly1305 -----------------------------------------------------------------------

    /** Opens a libsodium secretbox: a 16 byte MAC followed by the ciphertext. Throws IOException if it does not verify. */
    static byte[] secretboxOpen(byte[] box, byte[] nonce, byte[] key) throws IOException {
        if (key.length != KEY_BYTES || nonce.length != 24 || box.length < MAC_BYTES) throw new IOException("Malformed encrypted data");
        int length = box.length - MAC_BYTES;
        int[] subkey = hsalsa20(key, nonce);
        // Keystream: the first 32 bytes are the MAC key and the message starts after them.
        byte[] stream = new byte[32 + length];
        salsa20(subkey, nonce, stream);
        Poly1305 poly = new Poly1305(stream, 0);
        poly.update(box, MAC_BYTES, length);
        byte[] mac = poly.finish();
        if (!equal(mac, 0, box, 0, MAC_BYTES)) throw new IOException("Could not decrypt: wrong key");
        byte[] message = new byte[length];
        for (int i = 0; i < length; i++) message[i] = (byte) (box[MAC_BYTES + i] ^ stream[32 + i]);
        return message;
    }

    private static final int[] SIGMA = {0x61707865, 0x3320646e, 0x79622d32, 0x6b206574};

    private static void salsaRounds(int[] x) {
        for (int i = 0; i < 10; i++) {
            x[4] ^= Integer.rotateLeft(x[0] + x[12], 7);   x[8] ^= Integer.rotateLeft(x[4] + x[0], 9);
            x[12] ^= Integer.rotateLeft(x[8] + x[4], 13);  x[0] ^= Integer.rotateLeft(x[12] + x[8], 18);
            x[9] ^= Integer.rotateLeft(x[5] + x[1], 7);    x[13] ^= Integer.rotateLeft(x[9] + x[5], 9);
            x[1] ^= Integer.rotateLeft(x[13] + x[9], 13);  x[5] ^= Integer.rotateLeft(x[1] + x[13], 18);
            x[14] ^= Integer.rotateLeft(x[10] + x[6], 7);  x[2] ^= Integer.rotateLeft(x[14] + x[10], 9);
            x[6] ^= Integer.rotateLeft(x[2] + x[14], 13);  x[10] ^= Integer.rotateLeft(x[6] + x[2], 18);
            x[3] ^= Integer.rotateLeft(x[15] + x[11], 7);  x[7] ^= Integer.rotateLeft(x[3] + x[15], 9);
            x[11] ^= Integer.rotateLeft(x[7] + x[3], 13);  x[15] ^= Integer.rotateLeft(x[11] + x[7], 18);
            x[1] ^= Integer.rotateLeft(x[0] + x[3], 7);    x[2] ^= Integer.rotateLeft(x[1] + x[0], 9);
            x[3] ^= Integer.rotateLeft(x[2] + x[1], 13);   x[0] ^= Integer.rotateLeft(x[3] + x[2], 18);
            x[6] ^= Integer.rotateLeft(x[5] + x[4], 7);    x[7] ^= Integer.rotateLeft(x[6] + x[5], 9);
            x[4] ^= Integer.rotateLeft(x[7] + x[6], 13);   x[5] ^= Integer.rotateLeft(x[4] + x[7], 18);
            x[11] ^= Integer.rotateLeft(x[10] + x[9], 7);  x[8] ^= Integer.rotateLeft(x[11] + x[10], 9);
            x[9] ^= Integer.rotateLeft(x[8] + x[11], 13);  x[10] ^= Integer.rotateLeft(x[9] + x[8], 18);
            x[12] ^= Integer.rotateLeft(x[15] + x[14], 7); x[13] ^= Integer.rotateLeft(x[12] + x[15], 9);
            x[14] ^= Integer.rotateLeft(x[13] + x[12], 13); x[15] ^= Integer.rotateLeft(x[14] + x[13], 18);
        }
    }

    /** The 256 bit subkey XSalsa20 derives from the key and the first 16 bytes of its nonce. */
    private static int[] hsalsa20(byte[] key, byte[] nonce) {
        int[] x = new int[16];
        x[0] = SIGMA[0]; x[5] = SIGMA[1]; x[10] = SIGMA[2]; x[15] = SIGMA[3];
        for (int i = 0; i < 4; i++) {
            x[1 + i] = le32(key, 4 * i);
            x[11 + i] = le32(key, 16 + 4 * i);
            x[6 + i] = le32(nonce, 4 * i);
        }
        salsaRounds(x);
        return new int[] {x[0], x[5], x[10], x[15], x[6], x[7], x[8], x[9]};
    }

    /** Fills out with the Salsa20 keystream for a subkey and the last 8 bytes of the 24 byte nonce. */
    private static void salsa20(int[] subkey, byte[] nonce, byte[] out) {
        int[] state = new int[16], x = new int[16];
        state[0] = SIGMA[0]; state[5] = SIGMA[1]; state[10] = SIGMA[2]; state[15] = SIGMA[3];
        for (int i = 0; i < 4; i++) {
            state[1 + i] = subkey[i];
            state[11 + i] = subkey[4 + i];
        }
        state[6] = le32(nonce, 16);
        state[7] = le32(nonce, 20);
        for (int block = 0; block * 64 < out.length; block++) {
            state[8] = block;
            state[9] = 0;
            System.arraycopy(state, 0, x, 0, 16);
            salsaRounds(x);
            for (int i = 0; i < 16 && block * 64 + i * 4 < out.length; i++) {
                int word = x[i] + state[i];
                for (int b = 0; b < 4 && block * 64 + i * 4 + b < out.length; b++) out[block * 64 + i * 4 + b] = (byte) (word >>> 8 * b);
            }
        }
    }

    // ---- Secretstream: XChaCha20-Poly1305 -------------------------------------------------------------------

    /**
     * Decrypts a whole secretstream message: chunks of chunkSize bytes plus overhead, the last one tagged final.
     * Metadata is a single chunk. Photos are split at STREAM_CHUNK.
     */
    static byte[] streamDecrypt(byte[] data, byte[] header, byte[] key, int chunkSize) throws IOException {
        if (key.length != KEY_BYTES || header.length != STREAM_HEADER_BYTES) throw new IOException("Malformed encrypted data");
        int[] k = hchacha20(key, header);
        int[] nonce = {1, le32(header, 16), le32(header, 20)};
        int full = chunkSize + STREAM_OVERHEAD;
        int chunks = Math.max(1, (data.length + full - 1) / full);
        int size = data.length - chunks * STREAM_OVERHEAD;
        if (size < 0) throw new IOException("Encrypted data is truncated");
        byte[] out = new byte[size];
        int in = 0, written = 0;
        boolean ended = false;
        while (in < data.length && !ended) {
            int length = Math.min(full, data.length - in);
            int tag = pull(k, nonce, data, in, length, out, written);
            in += length;
            written += length - STREAM_OVERHEAD;
            ended = tag == TAG_FINAL;
            if (!ended && tag == TAG_REKEY) throw new IOException("Unsupported encryption");
        }
        if (!ended || in != data.length) throw new IOException("Encrypted data is truncated");
        return out;
    }

    /** One chunk: an encrypted tag byte, the message and a MAC. Updates the nonce and returns the tag. */
    private static int pull(int[] k, int[] nonce, byte[] data, int at, int length, byte[] out, int outAt) throws IOException {
        int messageLength = length - STREAM_OVERHEAD;
        if (messageLength < 0) throw new IOException("Encrypted data is truncated");
        byte[] block = new byte[64];
        chacha20(k, nonce, 0, block, 0, block, 0, 64);
        Poly1305 poly = new Poly1305(block, 0);
        // The tag byte sits in a 64 byte block of its own, so the message starts on the next keystream block.
        byte[] tagBlock = new byte[64];
        tagBlock[0] = data[at];
        chacha20(k, nonce, 1, tagBlock, 0, tagBlock, 0, 64);
        int tag = tagBlock[0] & 0xFF;
        tagBlock[0] = data[at];
        poly.update(tagBlock, 0, 64);
        poly.update(data, at + 1, messageLength);
        // libsodium pads with (0x10 - 64 + mlen) & 0xf zero bytes here, which is mlen & 15. That is not the usual
        // round-up-to-16 rule, but it is what every Ente client's library computes, so it must match.
        poly.zeros(messageLength & 15);
        byte[] lengths = new byte[16];
        putLe64(lengths, 0, 0);
        putLe64(lengths, 8, 64L + messageLength);
        poly.update(lengths, 0, 16);
        byte[] mac = poly.finish();
        if (!equal(mac, 0, data, at + 1 + messageLength, MAC_BYTES)) throw new IOException("Could not decrypt: wrong key");
        chacha20(k, nonce, 2, data, at + 1, out, outAt, messageLength);
        // The next chunk's nonce mixes in this chunk's MAC, then counts up.
        nonce[1] ^= le32(mac, 0);
        nonce[2] ^= le32(mac, 4);
        nonce[0]++;
        if (nonce[0] == 0) throw new IOException("Unsupported encryption");
        return tag;
    }

    /** The 256 bit key XChaCha20 derives from the key and the first 16 bytes of its nonce. */
    private static int[] hchacha20(byte[] key, byte[] nonce) {
        int[] x = new int[16];
        System.arraycopy(SIGMA, 0, x, 0, 4);
        for (int i = 0; i < 8; i++) x[4 + i] = le32(key, 4 * i);
        for (int i = 0; i < 4; i++) x[12 + i] = le32(nonce, 4 * i);
        chachaRounds(x);
        return new int[] {x[0], x[1], x[2], x[3], x[12], x[13], x[14], x[15]};
    }

    private static void chachaRounds(int[] x) {
        for (int i = 0; i < 10; i++) {
            quarter(x, 0, 4, 8, 12); quarter(x, 1, 5, 9, 13); quarter(x, 2, 6, 10, 14); quarter(x, 3, 7, 11, 15);
            quarter(x, 0, 5, 10, 15); quarter(x, 1, 6, 11, 12); quarter(x, 2, 7, 8, 13); quarter(x, 3, 4, 9, 14);
        }
    }

    private static void quarter(int[] x, int a, int b, int c, int d) {
        x[a] += x[b]; x[d] = Integer.rotateLeft(x[d] ^ x[a], 16);
        x[c] += x[d]; x[b] = Integer.rotateLeft(x[b] ^ x[c], 12);
        x[a] += x[b]; x[d] = Integer.rotateLeft(x[d] ^ x[a], 8);
        x[c] += x[d]; x[b] = Integer.rotateLeft(x[b] ^ x[c], 7);
    }

    /** XORs length bytes with the IETF ChaCha20 keystream for a key, a three word nonce and a first block counter. */
    private static void chacha20(int[] key, int[] nonce, int counter, byte[] in, int inAt, byte[] out, int outAt, int length) {
        int[] state = new int[16], x = new int[16];
        System.arraycopy(SIGMA, 0, state, 0, 4);
        System.arraycopy(key, 0, state, 4, 8);
        state[13] = nonce[0]; state[14] = nonce[1]; state[15] = nonce[2];
        for (int done = 0; done < length; done += 64, counter++) {
            state[12] = counter;
            System.arraycopy(state, 0, x, 0, 16);
            chachaRounds(x);
            int n = Math.min(64, length - done);
            for (int i = 0; i < n; i++) {
                int word = x[i >> 2] + state[i >> 2];
                out[outAt + done + i] = (byte) (in[inAt + done + i] ^ (word >>> 8 * (i & 3)));
            }
        }
    }

    // ---- Poly1305 -------------------------------------------------------------------------------------------

    /** Poly1305 in 26 bit limbs, fed in pieces. The 32 byte key is the first 32 bytes of the keystream. */
    static final class Poly1305 {
        private final long r0, r1, r2, r3, r4, pad0, pad1, pad2, pad3;
        private long h0, h1, h2, h3, h4;
        private final byte[] buffer = new byte[16];
        private int filled;

        Poly1305(byte[] key, int at) {
            r0 = le32l(key, at) & 0x3ffffff;
            r1 = (le32l(key, at + 3) >>> 2) & 0x3ffff03;
            r2 = (le32l(key, at + 6) >>> 4) & 0x3ffc0ff;
            r3 = (le32l(key, at + 9) >>> 6) & 0x3f03fff;
            r4 = (le32l(key, at + 12) >>> 8) & 0x00fffff;
            pad0 = le32l(key, at + 16);
            pad1 = le32l(key, at + 20);
            pad2 = le32l(key, at + 24);
            pad3 = le32l(key, at + 28);
        }

        void update(byte[] data, int at, int length) {
            if (filled > 0) {
                int n = Math.min(16 - filled, length);
                System.arraycopy(data, at, buffer, filled, n);
                filled += n; at += n; length -= n;
                if (filled < 16) return;
                blocks(buffer, 0, 16, 1 << 24);
                filled = 0;
            }
            int whole = length & ~15;
            if (whole > 0) blocks(data, at, whole, 1 << 24);
            at += whole;
            length -= whole;
            if (length > 0) {
                System.arraycopy(data, at, buffer, 0, length);
                filled = length;
            }
        }

        void zeros(int count) { update(new byte[count], 0, count); }

        private void blocks(byte[] m, int at, int length, long hibit) {
            long s1 = r1 * 5, s2 = r2 * 5, s3 = r3 * 5, s4 = r4 * 5;
            for (; length >= 16; length -= 16, at += 16) {
                h0 += le32l(m, at) & 0x3ffffff;
                h1 += (le32l(m, at + 3) >>> 2) & 0x3ffffff;
                h2 += (le32l(m, at + 6) >>> 4) & 0x3ffffff;
                h3 += (le32l(m, at + 9) >>> 6) & 0x3ffffff;
                h4 += (le32l(m, at + 12) >>> 8) | hibit;
                long d0 = h0 * r0 + h1 * s4 + h2 * s3 + h3 * s2 + h4 * s1;
                long d1 = h0 * r1 + h1 * r0 + h2 * s4 + h3 * s3 + h4 * s2;
                long d2 = h0 * r2 + h1 * r1 + h2 * r0 + h3 * s4 + h4 * s3;
                long d3 = h0 * r3 + h1 * r2 + h2 * r1 + h3 * r0 + h4 * s4;
                long d4 = h0 * r4 + h1 * r3 + h2 * r2 + h3 * r1 + h4 * r0;
                long c = d0 >>> 26; h0 = d0 & 0x3ffffff;
                d1 += c; c = d1 >>> 26; h1 = d1 & 0x3ffffff;
                d2 += c; c = d2 >>> 26; h2 = d2 & 0x3ffffff;
                d3 += c; c = d3 >>> 26; h3 = d3 & 0x3ffffff;
                d4 += c; c = d4 >>> 26; h4 = d4 & 0x3ffffff;
                h0 += c * 5; c = h0 >>> 26; h0 &= 0x3ffffff;
                h1 += c;
            }
        }

        byte[] finish() {
            if (filled > 0) {
                buffer[filled] = 1;
                for (int i = filled + 1; i < 16; i++) buffer[i] = 0;
                blocks(buffer, 0, 16, 0);
            }
            long c = h1 >>> 26; h1 &= 0x3ffffff;
            h2 += c; c = h2 >>> 26; h2 &= 0x3ffffff;
            h3 += c; c = h3 >>> 26; h3 &= 0x3ffffff;
            h4 += c; c = h4 >>> 26; h4 &= 0x3ffffff;
            h0 += c * 5; c = h0 >>> 26; h0 &= 0x3ffffff;
            h1 += c;
            // Subtract the prime 2^130 - 5 when h is at least that.
            long g0 = h0 + 5; c = g0 >>> 26; g0 &= 0x3ffffff;
            long g1 = h1 + c; c = g1 >>> 26; g1 &= 0x3ffffff;
            long g2 = h2 + c; c = g2 >>> 26; g2 &= 0x3ffffff;
            long g3 = h3 + c; c = g3 >>> 26; g3 &= 0x3ffffff;
            long g4 = h4 + c - (1L << 26);
            long keep = g4 >> 63;
            h0 = (h0 & keep) | (g0 & ~keep);
            h1 = (h1 & keep) | (g1 & ~keep);
            h2 = (h2 & keep) | (g2 & ~keep);
            h3 = (h3 & keep) | (g3 & ~keep);
            h4 = (h4 & keep) | (g4 & ~keep);
            long f0 = ((h0) | (h1 << 26)) & 0xffffffffL;
            long f1 = ((h1 >>> 6) | (h2 << 20)) & 0xffffffffL;
            long f2 = ((h2 >>> 12) | (h3 << 14)) & 0xffffffffL;
            long f3 = ((h3 >>> 18) | (h4 << 8)) & 0xffffffffL;
            long f = f0 + pad0;
            byte[] mac = new byte[16];
            putLe32(mac, 0, f);
            f = f1 + pad1 + (f >>> 32);
            putLe32(mac, 4, f);
            f = f2 + pad2 + (f >>> 32);
            putLe32(mac, 8, f);
            f = f3 + pad3 + (f >>> 32);
            putLe32(mac, 12, f);
            return mac;
        }
    }

    // ---- Helpers --------------------------------------------------------------------------------------------

    private static int le32(byte[] b, int at) {
        return (b[at] & 0xFF) | (b[at + 1] & 0xFF) << 8 | (b[at + 2] & 0xFF) << 16 | (b[at + 3] & 0xFF) << 24;
    }

    /** As an unsigned value, reading past the end as zeros: Poly1305 reads 4 bytes at 3 byte steps. */
    private static long le32l(byte[] b, int at) {
        long value = 0;
        for (int i = 3; i >= 0; i--) value = value << 8 | (at + i < b.length ? b[at + i] & 0xFF : 0);
        return value;
    }

    private static void putLe32(byte[] b, int at, long value) {
        for (int i = 0; i < 4; i++) b[at + i] = (byte) (value >>> 8 * i);
    }

    private static void putLe64(byte[] b, int at, long value) {
        for (int i = 0; i < 8; i++) b[at + i] = (byte) (value >>> 8 * i);
    }

    /** Compares without stopping at the first difference. */
    private static boolean equal(byte[] a, int aAt, byte[] b, int bAt, int length) {
        int difference = 0;
        for (int i = 0; i < length; i++) difference |= a[aAt + i] ^ b[bAt + i];
        return difference == 0;
    }
}
