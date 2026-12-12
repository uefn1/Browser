package com.uefn1.browser.core;

import java.net.IDN;
import java.net.URI;
import java.util.Locale;
import java.util.UUID;

/** Immutable tuple origin with explicit opaque-origin support. */
public final class SecurityOrigin {
    private final String scheme;
    private final String host;
    private final int port;
    private final String opaqueId;

    private SecurityOrigin(String scheme, String host, int port, String opaqueId) {
        this.scheme = scheme; this.host = host; this.port = port; this.opaqueId = opaqueId;
    }

    public static SecurityOrigin opaque() {
        return new SecurityOrigin(null, null, -1, UUID.randomUUID().toString());
    }

    public static SecurityOrigin fromUrl(String url) {
        try {
            URI uri = URI.create(url).normalize();
            String scheme = uri.getScheme();
            String host = uri.getHost();
            if (scheme == null || host == null) return opaque();
            scheme = scheme.toLowerCase(Locale.ROOT);
            host = IDN.toASCII(host).toLowerCase(Locale.ROOT);
            int port = uri.getPort();
            if (port < 0) port = "https".equals(scheme) ? 443 : ("http".equals(scheme) ? 80 : -1);
            if (port < 0) return opaque();
            return new SecurityOrigin(scheme, host, port, null);
        } catch (RuntimeException error) {
            return opaque();
        }
    }

    public boolean isOpaque() { return opaqueId != null; }

    public boolean isSameOrigin(SecurityOrigin other) {
        if (other == null || isOpaque() || other.isOpaque()) return false;
        return scheme.equals(other.scheme) && host.equals(other.host) && port == other.port;
    }

    public boolean allowsCors(String allowOrigin, boolean credentialsRequested) {
        if (allowOrigin == null) return false;
        String value = allowOrigin.trim();
        if ("*".equals(value)) return !credentialsRequested;
        if (isOpaque()) return "null".equals(value) && !credentialsRequested;
        return value.equals(serialized());
    }

    public String serialized() {
        if (isOpaque()) return "null";
        boolean defaultPort = ("http".equals(scheme) && port == 80) ||
                ("https".equals(scheme) && port == 443);
        return scheme + "://" + host + (defaultPort ? "" : ":" + port);
    }

    public boolean allowsByCsp(String csp, String resourceDirective, String resourceUrl) {
        if (csp == null || csp.trim().isEmpty()) return true;
        String directive = resourceDirective == null ? "default-src" : resourceDirective;
        String[] directives = csp.split(";");
        String[] sources = null;
        for (String item : directives) {
            String[] parts = item.trim().split("\\s+");
            if (parts.length == 0) continue;
            if (parts[0].equals(directive)) { sources = java.util.Arrays.copyOfRange(parts, 1, parts.length); break; }
            if (parts[0].equals("default-src") && sources == null)
                sources = java.util.Arrays.copyOfRange(parts, 1, parts.length);
        }
        if (sources == null) return true;
        SecurityOrigin target = fromUrl(resourceUrl);
        for (String source : sources) {
            if ("*".equals(source)) return true;
            if ("'none'".equals(source)) continue;
            if ("'self'".equals(source) && isSameOrigin(target)) return true;
            if (source.endsWith(":") && target.scheme != null &&
                    source.substring(0, source.length()-1).equalsIgnoreCase(target.scheme)) return true;
            if (source.startsWith("https://*.")) {
                String suffix = source.substring("https://*.".length()).toLowerCase(Locale.ROOT);
                if ("https".equals(target.scheme) && target.host != null &&
                        (target.host.equals(suffix) || target.host.endsWith("." + suffix))) return true;
            }
            if (source.startsWith("http://") || source.startsWith("https://")) {
                if (source.equals(target.serialized())) return true;
            }
        }
        return false;
    }
}
