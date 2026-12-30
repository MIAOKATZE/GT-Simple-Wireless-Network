// SPDX-License-Identifier: LicenseRef-MIAOKATZE-BSD-3-Clause-Additional-Terms
// See LICENSE in the project root for all seven terms.

package com.miaokatze.gtswn.common.monitoring.web;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import com.google.gson.Gson;
import com.miaokatze.gtswn.common.dashboard.Board;

/** Links carry a per-page secret in the URL fragment. HTTP gets only the bearer header. */
public final class PlayerPages {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Map<UUID, Page> pages = new HashMap<>();
    private static final Gson JSON = new Gson();

    private PlayerPages() {}

    static class Page {

        byte[] hash;
        boolean local;
        long read, updated;
        ReadonlyWebAdapter.Encoded content;
        Board last;
    }

    public static String origin(String value) {
        URI uri = URI.create(value);
        if (!"https".equals(uri.getScheme()) || uri.getHost() == null
            || uri.getUserInfo() != null
            || uri.getRawQuery() != null
            || uri.getRawFragment() != null
            || uri.getPort() > 65535
            || uri.getPort() == 0
            || !("".equals(uri.getPath()) || "/".equals(uri.getPath()))
            || value.length() > 300) throw new IllegalArgumentException();
        return "https://" + uri.getRawAuthority();
    }

    public static synchronized String open(UUID owner, String origin, int max) {
        if (!pages.containsKey(owner) && pages.size() >= max) throw new IllegalArgumentException();
        Page page = new Page();
        page.local = origin.startsWith("http://");
        byte[] secret = new byte[32];
        RANDOM.nextBytes(secret);
        String token = Base64.getUrlEncoder()
            .withoutPadding()
            .encodeToString(secret);
        page.hash = ReadonlyWebAdapter.digest(token.getBytes(StandardCharsets.US_ASCII));
        pages.put(owner, page);
        return origin + "/view#" + token;
    }

    public static synchronized boolean active(UUID owner) {
        Page p = pages.get(owner);
        return p != null && recent(p.read);
    }

    private static boolean recent(long t) {
        return t != 0 && System.nanoTime() - t < TimeUnit.SECONDS.toNanos(10);
    }

    static synchronized Page authenticate(String header, boolean direct) {
        if (header == null || !header.startsWith("Bearer ") || header.length() != 50) return null;
        byte[] hash = ReadonlyWebAdapter.digest(
            header.substring(7)
                .getBytes(StandardCharsets.US_ASCII));
        for (Page p : pages.values()) if ((direct || !p.local) && MessageDigest.isEqual(hash, p.hash)) {
            p.read = System.nanoTime();
            return p;
        }
        return null;
    }

    public static void publish(UUID owner, Board board) {
        synchronized (PlayerPages.class) {
            Page p = pages.get(owner);
            if (p == null) return;
            // The server replaces an online projection on change and creates a new one for each offline sample.
            if (p.last == board) {
                p.updated = System.nanoTime();
                return;
            }
        }
        // Board reference fields are transient. Never pass the private mount wire format to HTTP.
        byte[] bytes = JSON.toJson(board)
            .getBytes(StandardCharsets.UTF_8);
        if (bytes.length > ReadonlyWebAdapter.MAX_RESPONSE) return;
        synchronized (PlayerPages.class) {
            Page page = pages.get(owner);
            if (page == null) return;
            if (page.content == null || !Arrays.equals(page.content.plain, bytes))
                page.content = new ReadonlyWebAdapter.Encoded(bytes, "application/json; charset=utf-8");
            page.last = board;
            page.updated = System.nanoTime();
        }
    }

    static synchronized ReadonlyWebAdapter.Encoded read(Page page) {
        return page != null && pages.containsValue(page) && recent(page.updated) ? page.content : null;
    }

    static synchronized boolean current(ReadonlyWebAdapter.Encoded value) {
        for (Page p : pages.values()) if (p.content == value && recent(p.updated)) return true;
        return false;
    }

    public static synchronized void revoke(UUID owner) {
        pages.remove(owner);
    }

    public static synchronized void clear() {
        pages.clear();
    }
}
