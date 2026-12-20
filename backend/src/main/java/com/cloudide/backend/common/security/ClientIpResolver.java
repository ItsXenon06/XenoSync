package com.cloudide.backend.common.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;

@Component
public class ClientIpResolver {

    private final List<IpRange> trustedProxies;

    public ClientIpResolver(SecurityProperties props) {
        List<String> raw = props.trustedProxies();
        this.trustedProxies = raw == null
                ? List.of()
                : raw.stream()
                        .map(String::trim)
                        .filter(s -> !s.isEmpty())
                        .map(IpRange::parse)
                        .toList();
    }

    public String resolve(HttpServletRequest request) {
        String remoteAddr = request.getRemoteAddr();
        if (isTrustedProxy(remoteAddr)) {
            String xff = request.getHeader("X-Forwarded-For");
            if (xff != null && !xff.isBlank()) {
                int comma = xff.indexOf(',');
                return (comma > 0 ? xff.substring(0, comma) : xff).trim();
            }
        }
        return remoteAddr;
    }

    public boolean isTrustedProxy(String ip) {
        InetAddress addr = parseAddress(ip);
        if (addr == null) {
            return false;
        }
        for (IpRange range : trustedProxies) {
            if (range.matches(addr)) {
                return true;
            }
        }
        return false;
    }

    public boolean isPrivateAddress(String ip) {
        InetAddress addr = parseAddress(ip);
        if (addr == null) {
            return false;
        }
        if (addr.isLoopbackAddress() || addr.isSiteLocalAddress()) {
            return true;
        }
        byte[] bytes = addr.getAddress();
        return bytes.length == 16 && (bytes[0] & 0xFE) == 0xFC;
    }

    private static InetAddress parseAddress(String ip) {
        if (ip == null || ip.isBlank()) {
            return null;
        }
        try {
            return InetAddress.getByName(ip.trim());
        } catch (UnknownHostException ex) {
            return null;
        }
    }

    private record IpRange(byte[] networkBytes, int prefixLength) {
        static IpRange parse(String value) {
            String[] parts = value.split("/");
            InetAddress addr = parseAddress(parts[0]);
            if (addr == null) {
                throw new IllegalArgumentException("Invalid trusted proxy IP/CIDR: " + value);
            }
            byte[] bytes = addr.getAddress();
            int maxBits = bytes.length * 8;
            int prefix = parts.length == 2 ? Integer.parseInt(parts[1].trim()) : maxBits;
            if (prefix < 0 || prefix > maxBits) {
                throw new IllegalArgumentException("Invalid CIDR prefix length in: " + value);
            }
            return new IpRange(bytes, prefix);
        }

        boolean matches(InetAddress candidate) {
            byte[] target = candidate.getAddress();
            if (target.length != networkBytes.length) {
                return false;
            }
            int fullBytes = prefixLength / 8;
            int remainingBits = prefixLength % 8;

            for (int i = 0; i < fullBytes; i++) {
                if (target[i] != networkBytes[i]) {
                    return false;
                }
            }
            if (remainingBits > 0) {
                int mask = (0xFF << (8 - remainingBits)) & 0xFF;
                return (target[fullBytes] & mask) == (networkBytes[fullBytes] & mask);
            }
            return true;
        }
    }
}
