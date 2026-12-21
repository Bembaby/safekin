package dev.safekin.trial;

import java.util.Map;
import java.util.TreeMap;

/** A raw HTTP/1.1 exchange over loopback, so a test controls the Host header and uses the real connector. */
final class RawHttp {
    private RawHttp() {}

    record Reply(int status, Map<String, String> headers, String body) {}

    static Reply exchange(int port, String method, String path, String host, String... headers)
            throws Exception {
        var text = new StringBuilder(method + " " + path + " HTTP/1.1\r\nHost: " + host + "\r\n");
        for (String header : headers) text.append(header).append("\r\n");
        text.append("Connection: close\r\n\r\n");
        try (var socket = new java.net.Socket(java.net.InetAddress.getLoopbackAddress(), port)) {
            socket.setSoTimeout(15000);
            socket.getOutputStream()
                    .write(text.toString().getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();
            String raw =
                    new String(
                            socket.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            int split = raw.indexOf("\r\n\r\n");
            String[] head = raw.substring(0, split).split("\r\n");
            var found = new TreeMap<String, String>(String.CASE_INSENSITIVE_ORDER);
            for (int i = 1; i < head.length; i++) {
                int colon = head[i].indexOf(':');
                found.merge(
                        head[i].substring(0, colon),
                        head[i].substring(colon + 1).trim(),
                        (a, b) -> a + "," + b);
            }
            String body = raw.substring(split + 4);
            if ("chunked".equalsIgnoreCase(found.get("Transfer-Encoding"))) {
                var joined = new StringBuilder();
                for (int at = 0; ; ) {
                    int end = body.indexOf("\r\n", at);
                    int size = Integer.parseInt(body.substring(at, end).trim(), 16);
                    if (size == 0) break;
                    joined.append(body, end + 2, end + 2 + size);
                    at = end + 2 + size + 2;
                }
                body = joined.toString();
            }
            return new Reply(Integer.parseInt(head[0].split(" ")[1]), found, body);
        }
    }
}
