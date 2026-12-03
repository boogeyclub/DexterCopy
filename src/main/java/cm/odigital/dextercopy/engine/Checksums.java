package cm.odigital.dextercopy.engine;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Streaming SHA-256 helper used by the optional post-copy verification.
 */
public final class Checksums {

    private static final char[] HEX = "0123456789abcdef".toCharArray();
    private static final int CHUNK = 1024 * 1024;

    private Checksums() {
    }

    /** SHA-256 of a file as lowercase hex. Reads the file exactly once, in 1 MiB chunks. */
    public static String sha256(File file) throws IOException {
        return sha256(file.toPath());
    }

    /** SHA-256 of a file as lowercase hex. Reads the file exactly once, in 1 MiB chunks. */
    public static String sha256(java.nio.file.Path path) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available in this JVM", e);
        }
        ByteBuffer buffer = ByteBuffer.allocateDirect(CHUNK);
        try (FileChannel channel = FileChannel.open(PathUtils.io(path), StandardOpenOption.READ)) {
            int read = channel.read(buffer);
            while (read >= 0) {
                if (read > 0) {
                    buffer.flip();
                    digest.update(buffer);
                    buffer.clear();
                }
                read = channel.read(buffer);
            }
        }
        return toHex(digest.digest());
    }

    private static String toHex(byte[] bytes) {
        char[] out = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int value = bytes[i] & 0xFF;
            out[i * 2] = HEX[value >>> 4];
            out[i * 2 + 1] = HEX[value & 0x0F];
        }
        return new String(out);
    }
}
