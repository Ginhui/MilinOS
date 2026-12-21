package org.milin.console;
import java.io.*;
import java.net.*;
/** One bounded transfer. Never retry a downstream write or discard integrity errors. */
final class RetryHttps extends InputStream {
    interface Open { InputStream at(long offset) throws IOException; }
    private final Open open;
    private final long size;
    private InputStream current;
    private long pos;
    private boolean closed;
    private int failures;
    RetryHttps(long size, Open open) { this.size=size; this.open=open; }
    static RetryHttps get(String address,long size) {
        return new RetryHttps(size, offset -> {
            URL url = new URL(address);
            if (!"https".equals(url.getProtocol())) throw new ProtocolException("HTTPS required");
            final HttpURLConnection c = (HttpURLConnection) url.openConnection();
            try {
                c.setInstanceFollowRedirects(true);
                c.setConnectTimeout(20000);
                c.setReadTimeout(60000);
                c.setRequestProperty("Accept-Encoding","identity");
                if (offset>0) c.setRequestProperty("Range","bytes="+offset+"-");
                int status=c.getResponseCode();
                if (!"https".equals(c.getURL().getProtocol())) throw new ProtocolException("HTTPS required");
                validate(status,c.getHeaderField("Content-Range"),c.getContentLengthLong(),size,offset);
                return new FilterInputStream(c.getInputStream()) {
                    @Override public void close() throws IOException {
                        try {super.close();} finally {c.disconnect();}
                    }
                };
            } catch (IOException | RuntimeException e) { c.disconnect(); throw e; }
        });
    }
    static void validate(int status,String range,long declared,long size,long offset) throws IOException {
        if (status==408 || status==429 || status>=500) throw new IOException("HTTP "+status);
        String wanted="bytes "+offset+"-"+(size-1)+"/"+size;
        if ((offset==0 ? (status!=200 || range!=null) : (status!=206 || !wanted.equals(range)))
                || (declared>=0 && declared!=size-offset)) throw new ProtocolException("不支持安全续传或分卷长度不符");
    }
    @Override public int read(byte[] buf,int off,int len) throws IOException {
        if(closed) throw new IOException("closed");
        if(len==0) return 0;
        // Retain RootParts and writeRoot end-of-response check; never hide trailing bytes.
        if(pos==size) return current.read(buf,off,len);
        for(;;) {
            if(Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            try {
                if(current==null) current=open.at(pos);
                int n=current.read(buf,off,(int)Math.min(size-pos,len));
                if(n<=0) throw new EOFException("网络连接提前结束");
                pos+=n;
                return n;
            } catch(IOException ex) {
                if(current!=null) {try{current.close();}catch(IOException ignored){} current=null;}
                if(ex instanceof ProtocolException || ++failures>3) throw ex;
                try {Thread.sleep(500L*failures);}
                catch(InterruptedException x){ Thread.currentThread().interrupt();throw new InterruptedIOException(); }
            }
        }
    }
    @Override public int read() throws IOException {
        byte[] b=new byte[1];
        return read(b,0,1)<0 ? -1 : b[0]&255;
    }
    @Override public void close() throws IOException {closed=true;if(current!=null)current.close();}
}
