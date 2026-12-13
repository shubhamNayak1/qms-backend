package com.qms.module.security.filescan;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;

/**
 * Phase 4 Stage 5B — ClamAV virus scanner using the TCP INSTREAM command.
 *
 * Wire format (clamd documentation):
 *   {@code zINSTREAM\0}
 *   repeat:
 *     [4-byte big-endian length]
 *     [length bytes of file]
 *   [0-length terminator (4 zero bytes)]
 *
 * clamd response:
 *   {@code "stream: OK\0"}                             → clean
 *   {@code "stream: <signature> FOUND\0"}              → virus hit
 *   {@code "INSTREAM size limit exceeded ERROR\0"}     → file too big
 *
 * Active when {@code qms.filescan.clamav.host} is set.
 *
 * Uses a short connect/read timeout — the scan does NOT block indefinitely
 * if clamd is unavailable, it throws IOException and the storage layer
 * decides whether to fail-closed (reject upload) or fail-open (log + accept)
 * based on {@code qms.filescan.fail-closed}.
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "qms.filescan.clamav.host")
public class ClamAvScanner implements VirusScanner {

    private static final int DEFAULT_CHUNK = 8192;

    @Value("${qms.filescan.clamav.host}")
    private String host;

    @Value("${qms.filescan.clamav.port:3310}")
    private int port;

    @Value("${qms.filescan.clamav.timeout-ms:15000}")
    private int timeoutMs;

    @PostConstruct
    public void init() {
        log.info("ClamAV virus scanner initialised — {}:{} (timeout {} ms)", host, port, timeoutMs);
    }

    @Override
    public void scan(String originalFilename, InputStream in, long size)
            throws VirusFoundException, IOException {

        try (Socket sock = new Socket()) {
            sock.connect(new InetSocketAddress(host, port), timeoutMs);
            sock.setSoTimeout(timeoutMs);

            try (DataOutputStream out = new DataOutputStream(sock.getOutputStream());
                 BufferedInputStream src = new BufferedInputStream(in)) {

                out.write("zINSTREAM\0".getBytes(StandardCharsets.US_ASCII));

                byte[] buf = new byte[DEFAULT_CHUNK];
                int n;
                while ((n = src.read(buf)) != -1) {
                    if (n == 0) continue;
                    out.write(ByteBuffer.allocate(4).putInt(n).array());
                    out.write(buf, 0, n);
                }
                // zero-length chunk = end of stream
                out.write(new byte[]{0, 0, 0, 0});
                out.flush();

                String reply = readReply(sock.getInputStream());
                if (reply.contains("OK") && !reply.contains("FOUND")) {
                    log.debug("clam clean: {}", originalFilename);
                    return;
                }
                if (reply.contains("FOUND")) {
                    String sig = extractSignature(reply);
                    log.warn("clam hit: file={} signature={}", originalFilename, sig);
                    throw new VirusFoundException(
                            originalFilename == null ? "<upload>" : originalFilename, sig);
                }
                throw new IOException("Unexpected clamd reply: " + reply);
            }
        }
    }

    @Override
    public String getStrategyName() { return "CLAMAV"; }

    private String readReply(InputStream reply) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream(64);
        int b;
        while ((b = reply.read()) != -1) {
            if (b == 0) break;
            buf.write(b);
            if (buf.size() > 1024) break;        // defensive
        }
        return buf.toString(StandardCharsets.US_ASCII).trim();
    }

    /** Pull "<SignatureName>" out of a reply like {@code stream: Eicar-Test-Signature FOUND}. */
    private String extractSignature(String reply) {
        int colon = reply.indexOf(':');
        int found = reply.lastIndexOf("FOUND");
        if (colon < 0 || found < 0 || found <= colon + 1) return "UNKNOWN";
        return reply.substring(colon + 1, found).trim();
    }
}
