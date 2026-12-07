package org.jimm.legacy.transport;

import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.IDN;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;


public record ProxyTunnel(Type type, String host, int port, String username, String password) {
    public enum Type {
        DIRECT("Direct connection", 0), SOCKS4("SOCKS4", 1080), SOCKS4A("SOCKS4a", 1080),
        SOCKS5("SOCKS5", 1080), HTTP("HTTP CONNECT", 8080), HTTPS("HTTPS CONNECT", 443);

        public final String label;
        public final int defaultPort;

        Type(String label, int defaultPort) {
            this.label = label;
            this.defaultPort = defaultPort;
        }
    }

    public enum Failure { DNS, CONNECTION, AUTHENTICATION, CERTIFICATE, DESTINATION_DENIED, DESTINATION_UNREACHABLE, PROTOCOL }

    public static final class ProxyException extends IOException {
        public final Failure failure;

        ProxyException(Failure failure, String message) { this(failure, message, null); }

        ProxyException(Failure failure, String message, Throwable cause) {
            super(message, cause);
            this.failure = failure;
        }
    }

    /** Opens and closes a tunnel without sending ICQ credentials or packets. */
    public void test(String target, int targetPort, int timeoutMs) throws IOException {
        if (type == Type.DIRECT) throw new IllegalStateException("Select a proxy first");
        try (Socket raw = new Socket(java.net.Proxy.NO_PROXY);
             Socket tunnel = open(raw, target, targetPort, timeoutMs)) {
            // The CONNECT or SOCKS handshake is the check.
        }
    }

    public static final ProxyTunnel DIRECT = new ProxyTunnel(Type.DIRECT, "", 0, "", "");

    public ProxyTunnel {
        if (type != Type.DIRECT && (host.trim().isEmpty() || port < 1 || port > 65535)) {
            throw new IllegalArgumentException("Enter a proxy host and a port from 1 to 65535");
        }
        if (username.isEmpty() && !password.isEmpty()) {
            throw new IllegalArgumentException("Enter a proxy username when using a password");
        }
        if (type == Type.SOCKS5 && !username.isEmpty()
                && (password.isEmpty() || username.getBytes(StandardCharsets.UTF_8).length > 255
                || password.getBytes(StandardCharsets.UTF_8).length > 255)) {
            throw new IllegalArgumentException("SOCKS5 requires a username and password of 1–255 UTF-8 bytes");
        }
        if ((type == Type.SOCKS4 || type == Type.SOCKS4A) && !password.isEmpty()) {
            throw new IllegalArgumentException("SOCKS4 and SOCKS4a accept a user ID only");
        }
        if ((type == Type.HTTP || type == Type.HTTPS) && username.contains(":")) {
            throw new IllegalArgumentException("HTTP Basic proxy usernames cannot contain a colon");
        }
    }

    Socket open(Socket raw, String target, int targetPort, int timeoutMs) throws IOException {
        if (type == Type.DIRECT) {
            raw.connect(new InetSocketAddress(target, targetPort), timeoutMs);
            return raw;
        }
        try {
            InetAddress resolved = InetAddress.getByName(host.trim());
            raw.connect(new InetSocketAddress(resolved, port), timeoutMs);
        } catch (java.net.UnknownHostException ex) {
            throw new ProxyException(Failure.DNS, "Could not resolve the proxy hostname", ex);
        } catch (IOException ex) {
            throw new ProxyException(Failure.CONNECTION, "Could not connect to the proxy", ex);
        }
        raw.setSoTimeout(timeoutMs);
        Socket tunnel = raw;
        if (type == Type.HTTPS) {
            SSLSocketFactory factory = (SSLSocketFactory) SSLSocketFactory.getDefault();
            SSLSocket tls = (SSLSocket) factory.createSocket(raw, host.trim(), port, true);
            SSLParameters parameters = tls.getSSLParameters();
            parameters.setEndpointIdentificationAlgorithm("HTTPS");
            tls.setSSLParameters(parameters);
            tls.setSoTimeout(timeoutMs);
            try {
                tls.startHandshake();
            } catch (IOException ex) {
                for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
                    if (cause instanceof java.security.cert.CertificateException
                            || cause instanceof java.security.cert.CertPathValidatorException
                            || cause instanceof javax.net.ssl.SSLPeerUnverifiedException) {
                        throw new ProxyException(Failure.CERTIFICATE, "Proxy certificate validation failed", ex);
                    }
                }
                throw new ProxyException(Failure.PROTOCOL, "HTTPS proxy TLS handshake failed", ex);
            }
            tunnel = tls;
        }
        try {
            switch (type) {
                case SOCKS4, SOCKS4A -> socks4(tunnel, target, targetPort);
                case SOCKS5 -> socks5(tunnel, target, targetPort);
                case HTTP, HTTPS -> connectHttp(tunnel, target, targetPort);
                default -> throw new AssertionError(type);
            }
        } catch (ProxyException ex) {
            throw ex;
        } catch (java.net.UnknownHostException ex) {
            throw new ProxyException(Failure.DNS, "Could not resolve the destination hostname", ex);
        } catch (IOException ex) {
            throw new ProxyException(Failure.PROTOCOL, "Proxy did not complete the tunnel handshake", ex);
        }
        tunnel.setSoTimeout(0);
        return tunnel;
    }

    private void socks4(Socket socket, String target, int targetPort) throws IOException {
        byte[] address = {0, 0, 0, 1};
        if (type == Type.SOCKS4) {
            InetAddress resolved = InetAddress.getByName(target);
            if (!(resolved instanceof Inet4Address)) {
                throw new IOException("SOCKS4 requires an IPv4 destination");
            }
            address = resolved.getAddress();
        }
        var out = new java.io.DataOutputStream(socket.getOutputStream());
        out.writeByte(4);
        out.writeByte(1);
        out.writeShort(targetPort);
        out.write(address);
        writeTerminated(out, username.getBytes(StandardCharsets.UTF_8));
        if (type == Type.SOCKS4A) {
            writeTerminated(out, asciiHost(target).getBytes(StandardCharsets.US_ASCII));
        }
        out.flush();
        byte[] reply = new byte[8];
        new DataInputStream(socket.getInputStream()).readFully(reply);
        if (reply[0] != 0 || reply[1] != 90) {
            int code = reply[1] & 255;
            throw new ProxyException(code == 92 || code == 93 ? Failure.AUTHENTICATION : Failure.DESTINATION_UNREACHABLE,
                    "SOCKS4 proxy rejected the connection (" + code + ")");
        }
    }

    private void socks5(Socket socket, String target, int targetPort) throws IOException {
        var out = new java.io.DataOutputStream(socket.getOutputStream());
        var in = new DataInputStream(socket.getInputStream());
        int method = username.isEmpty() ? 0 : 2;
        out.write(new byte[]{5, 1, (byte) method});
        out.flush();
        if (in.readUnsignedByte() != 5) throw new ProxyException(Failure.PROTOCOL, "Invalid SOCKS5 negotiation reply");
        if (in.readUnsignedByte() != method) {
            throw new ProxyException(Failure.AUTHENTICATION, "SOCKS5 proxy rejected the requested authentication method");
        }
        if (method == 2) {
            out.writeByte(1);
            writeLengthPrefixed(out, username.getBytes(StandardCharsets.UTF_8));
            writeLengthPrefixed(out, password.getBytes(StandardCharsets.UTF_8));
            out.flush();
            if (in.readUnsignedByte() != 1 || in.readUnsignedByte() != 0) {
                throw new ProxyException(Failure.AUTHENTICATION, "SOCKS5 proxy authentication failed");
            }
        }

        out.write(new byte[]{5, 1, 0});
        if (target.contains(":")) {
            out.writeByte(4);
            byte[] address = InetAddress.getByName(target).getAddress();
            if (address.length != 16) throw new IOException("Invalid IPv6 destination");
            out.write(address);
        } else if (target.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) {
            out.writeByte(1);
            out.write(InetAddress.getByName(target).getAddress());
        } else {
            out.writeByte(3);
            writeLengthPrefixed(out, asciiHost(target).getBytes(StandardCharsets.US_ASCII));
        }
        out.writeShort(targetPort);
        out.flush();

        if (in.readUnsignedByte() != 5) throw new IOException("Invalid SOCKS5 reply");
        int status = in.readUnsignedByte();
        if (status != 0) {
            Failure failure = switch (status) {
                case 2 -> Failure.DESTINATION_DENIED;
                case 3, 4, 5, 6 -> Failure.DESTINATION_UNREACHABLE;
                default -> Failure.PROTOCOL;
            };
            throw new ProxyException(failure, "SOCKS5 proxy rejected the connection (" + status + ")");
        }
        in.readUnsignedByte();
        int addressLength = switch (in.readUnsignedByte()) {
            case 1 -> 4;
            case 3 -> in.readUnsignedByte();
            case 4 -> 16;
            default -> throw new IOException("Invalid SOCKS5 address type");
        };
        in.readFully(new byte[addressLength + 2]);
    }

    private void connectHttp(Socket socket, String target, int targetPort) throws IOException {
        String authority;
        if (target.contains(":")) {
            String ipv6 = target.startsWith("[") && target.endsWith("]")
                    ? target.substring(1, target.length() - 1) : target;
            if (!(InetAddress.getByName(ipv6) instanceof java.net.Inet6Address)) {
                throw new IOException("Invalid IPv6 destination");
            }
            authority = "[" + ipv6 + "]:" + targetPort;
        } else {
            authority = asciiHost(target) + ":" + targetPort;
        }
        String headers = "CONNECT " + authority + " HTTP/1.1\r\nHost: " + authority + "\r\n";
        if (!username.isEmpty()) {
            String auth = encodeBasicCredentials((username + ":" + password)
                    .getBytes(StandardCharsets.UTF_8));
            headers += "Proxy-Authorization: Basic " + auth + "\r\n";
        }
        var out = socket.getOutputStream();
        out.write((headers + "\r\n").getBytes(StandardCharsets.US_ASCII));
        out.flush();

        var in = socket.getInputStream();
        var response = new java.io.ByteArrayOutputStream();
        int tail = 0;
        while (response.size() < 16384) {
            int value = in.read();
            if (value < 0) throw new EOFException("HTTP proxy closed the connection");
            response.write(value);
            tail = (tail << 8) | value;
            if (tail == 0x0D0A0D0A) {
                String firstLine = response.toString("US-ASCII").split("\r\n", 2)[0];
                if (!firstLine.matches("HTTP/1\\.[01] [0-9]{3}( .*)?")) {
                    throw new ProxyException(Failure.PROTOCOL, "Invalid HTTP proxy response");
                }
                int code = Integer.parseInt(firstLine.substring(9, 12));
                if (code >= 200 && code < 300) return;
                Failure failure = switch (code) {
                    case 401, 407 -> Failure.AUTHENTICATION;
                    case 403, 405 -> Failure.DESTINATION_DENIED;
                    case 502, 503, 504 -> Failure.DESTINATION_UNREACHABLE;
                    default -> Failure.PROTOCOL;
                };
                throw new ProxyException(failure, "HTTP proxy rejected CONNECT (" + code + ")");
            }
        }
        throw new IOException("HTTP proxy response headers are too large");
    }

    private static String encodeBasicCredentials(byte[] input) {
        String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        StringBuilder encoded = new StringBuilder((input.length + 2) / 3 * 4);
        for (int i = 0; i < input.length; i += 3) {
            int remaining = input.length - i;
            int first = input[i] & 255;
            int second = remaining > 1 ? input[i + 1] & 255 : 0;
            int third = remaining > 2 ? input[i + 2] & 255 : 0;
            encoded.append(alphabet.charAt(first >> 2));
            encoded.append(alphabet.charAt(((first & 3) << 4) | (second >> 4)));
            encoded.append(remaining > 1 ? alphabet.charAt(((second & 15) << 2) | (third >> 6)) : '=');
            encoded.append(remaining > 2 ? alphabet.charAt(third & 63) : '=');
        }
        return encoded.toString();
    }

    private static String asciiHost(String host) throws IOException {
        try {
            return IDN.toASCII(host, IDN.USE_STD3_ASCII_RULES);
        } catch (IllegalArgumentException ex) {
            throw new IOException("Invalid ICQ destination host", ex);
        }
    }

    private static void writeLengthPrefixed(java.io.DataOutputStream out, byte[] bytes) throws IOException {
        if (bytes.length == 0 || bytes.length > 255) {
            throw new IOException("SOCKS5 fields must contain between 1 and 255 bytes");
        }
        out.writeByte(bytes.length);
        out.write(bytes);
    }

    private static void writeTerminated(java.io.DataOutputStream out, byte[] bytes) throws IOException {
        for (byte value : bytes) {
            if (value == 0) throw new IOException("Invalid SOCKS4 user ID");
        }
        out.write(bytes);
        out.writeByte(0);
    }

    @Override
    public String toString() {
        return type.label;
    }
}
