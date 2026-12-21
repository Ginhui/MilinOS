package org.milin.console;

import java.io.IOException;
import java.io.InputStream;
import java.io.FilterInputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/** A single bounded response at a time. The caller authenticates chunks before writing. */
final class RootParts extends InputStream {
    interface Reader { InputStream open(String url, int index, long size) throws IOException; }
    private final List<String> urls;
    private final List<Long> sizes;
    private final Reader reader;
    private int next;
    private long remaining;
    private InputStream current;
    private boolean closed;

    RootParts(List<String> urls, List<Long> sizes, long total, int block, Reader reader) throws IOException {
        this.urls = new ArrayList<>(urls);
        this.sizes = new ArrayList<>(sizes);
        this.reader = reader;
        if (sizes.isEmpty() || urls.size() != sizes.size() || sizes.size() > 1000 || block <= 0)
            throw new IOException("系统分卷清单无效");
        long left = total;
        for (int i = 0; i < sizes.size(); i++) {
            long size = sizes.get(i);
            if (size <= 0 || size > left || (i+1 < sizes.size() && size % block != 0))
                throw new IOException("分卷大小未对齐");
            left -= size;
        }
        if (left != 0) throw new IOException("系统分卷总长不符");
    }

    static InputStream https(String address, long size) throws IOException {
        URL url = new URL(address);
        if (!"https".equals(url.getProtocol())) throw new IOException("系统分卷需要 HTTPS");
        final HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        try {
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(60000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("Accept-Encoding", "identity");
            if (conn.getResponseCode() != 200 || !"https".equals(conn.getURL().getProtocol()))
                throw new IOException("系统分卷 HTTPS 下载失败");
            long declared = conn.getContentLengthLong();
            if (declared >= 0 && declared != size) throw new IOException("系统分卷响应长度不符");
            return new FilterInputStream(conn.getInputStream()) {
                @Override public void close() throws IOException {
                    try { super.close(); } finally { conn.disconnect(); }
                }
            };
        } catch (IOException | RuntimeException e) {
            conn.disconnect();
            throw e;
        }
    }

    @Override public int read(byte[] out, int off, int len) throws IOException {
        if (closed) throw new IOException("分卷流已关闭");
        if (off < 0 || len < 0 || len > out.length - off) throw new IndexOutOfBoundsException();
        if (len == 0) return 0;
        if (current == null) {
            if (next == urls.size()) return -1;
            remaining = sizes.get(next);
            current = reader.open(urls.get(next), next + 1, remaining);
            next++;
        }
        int n = current.read(out, off, (int)Math.min(remaining, len));
        if (n <= 0) throw new IOException("系统分卷截断 " + next);
        remaining -= n;
        if (remaining == 0) {
            try (InputStream last = current) {
                current = null;
                if (last.read() != -1) throw new IOException("系统分卷多余数据 " + next);
            }
        }
        return n;
    }

    @Override public int read() throws IOException {
        byte[] single = new byte[1];
        return read(single, 0, 1) == -1 ? -1 : single[0] & 255;
    }

    @Override public void close() throws IOException {
        closed = true;
        if (current != null) {
            current.close();
            current = null;
        }
    }
}
