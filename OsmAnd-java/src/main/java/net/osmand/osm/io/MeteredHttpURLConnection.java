package net.osmand.osm.io;

import net.osmand.shared.api.DataUsageGroup;
import net.osmand.shared.api.NetworkTrafficMeter;

import java.io.FilterInputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.ProtocolException;
import java.net.URL;
import java.security.Permission;
import java.util.List;
import java.util.Map;

/**
 * Wraps a real connection and reports the body bytes read and written to a {@link NetworkTrafficMeter}.
 */
class MeteredHttpURLConnection extends HttpURLConnection {

	private final HttpURLConnection delegate;
	private final DataUsageGroup group;
	private final NetworkTrafficMeter meter;

	MeteredHttpURLConnection(HttpURLConnection delegate, DataUsageGroup group, NetworkTrafficMeter meter) {
		super(delegate.getURL());
		this.delegate = delegate;
		this.group = group;
		this.meter = meter;
	}

	private InputStream count(InputStream in) {
		return in == null ? null : new FilterInputStream(in) {
			@Override
			public int read() throws IOException {
				int b = super.read();
				if (b >= 0) {
					meter.onTraffic(group, 1, 0);
				}
				return b;
			}

			@Override
			public int read(byte[] b, int off, int len) throws IOException {
				int read = super.read(b, off, len);
				if (read > 0) {
					meter.onTraffic(group, read, 0);
				}
				return read;
			}

			@Override
			public long skip(long n) throws IOException {
				long skipped = super.skip(n);
				if (skipped > 0) {
					meter.onTraffic(group, skipped, 0);
				}
				return skipped;
			}
		};
	}

	private OutputStream count(OutputStream out) {
		return out == null ? null : new FilterOutputStream(out) {
			@Override
			public void write(int b) throws IOException {
				out.write(b);
				meter.onTraffic(group, 0, 1);
			}

			@Override
			public void write(byte[] b, int off, int len) throws IOException {
				out.write(b, off, len);
				meter.onTraffic(group, 0, len);
			}
		};
	}

	@Override public InputStream getInputStream() throws IOException { return count(delegate.getInputStream()); }
	@Override public InputStream getErrorStream() { return count(delegate.getErrorStream()); }
	@Override public OutputStream getOutputStream() throws IOException { return count(delegate.getOutputStream()); }

	@Override public void connect() throws IOException { delegate.connect(); connected = true; }
	@Override public void disconnect() { delegate.disconnect(); }
	@Override public boolean usingProxy() { return delegate.usingProxy(); }
	@Override public URL getURL() { return delegate.getURL(); }
	@Override public int getResponseCode() throws IOException { return delegate.getResponseCode(); }
	@Override public String getResponseMessage() throws IOException { return delegate.getResponseMessage(); }
	@Override public void setRequestMethod(String method) throws ProtocolException { delegate.setRequestMethod(method); }
	@Override public String getRequestMethod() { return delegate.getRequestMethod(); }
	@Override public void setInstanceFollowRedirects(boolean followRedirects) { delegate.setInstanceFollowRedirects(followRedirects); }
	@Override public boolean getInstanceFollowRedirects() { return delegate.getInstanceFollowRedirects(); }
	@Override public void setFixedLengthStreamingMode(int contentLength) { delegate.setFixedLengthStreamingMode(contentLength); }
	@Override public void setFixedLengthStreamingMode(long contentLength) { delegate.setFixedLengthStreamingMode(contentLength); }
	@Override public void setChunkedStreamingMode(int chunkLen) { delegate.setChunkedStreamingMode(chunkLen); }
	@Override public Permission getPermission() throws IOException { return delegate.getPermission(); }

	@Override public void setConnectTimeout(int timeout) { delegate.setConnectTimeout(timeout); }
	@Override public int getConnectTimeout() { return delegate.getConnectTimeout(); }
	@Override public void setReadTimeout(int timeout) { delegate.setReadTimeout(timeout); }
	@Override public int getReadTimeout() { return delegate.getReadTimeout(); }
	@Override public void setDoInput(boolean doInput) { delegate.setDoInput(doInput); }
	@Override public boolean getDoInput() { return delegate.getDoInput(); }
	@Override public void setDoOutput(boolean doOutput) { delegate.setDoOutput(doOutput); }
	@Override public boolean getDoOutput() { return delegate.getDoOutput(); }
	@Override public void setAllowUserInteraction(boolean allow) { delegate.setAllowUserInteraction(allow); }
	@Override public boolean getAllowUserInteraction() { return delegate.getAllowUserInteraction(); }
	@Override public void setUseCaches(boolean useCaches) { delegate.setUseCaches(useCaches); }
	@Override public boolean getUseCaches() { return delegate.getUseCaches(); }
	@Override public void setDefaultUseCaches(boolean useCaches) { delegate.setDefaultUseCaches(useCaches); }
	@Override public boolean getDefaultUseCaches() { return delegate.getDefaultUseCaches(); }
	@Override public void setIfModifiedSince(long ifModifiedSince) { delegate.setIfModifiedSince(ifModifiedSince); }
	@Override public long getIfModifiedSince() { return delegate.getIfModifiedSince(); }
	@Override public void setRequestProperty(String key, String value) { delegate.setRequestProperty(key, value); }
	@Override public void addRequestProperty(String key, String value) { delegate.addRequestProperty(key, value); }
	@Override public String getRequestProperty(String key) { return delegate.getRequestProperty(key); }
	@Override public Map<String, List<String>> getRequestProperties() { return delegate.getRequestProperties(); }

	@Override public int getContentLength() { return delegate.getContentLength(); }
	@Override public long getContentLengthLong() { return delegate.getContentLengthLong(); }
	@Override public String getContentType() { return delegate.getContentType(); }
	@Override public String getContentEncoding() { return delegate.getContentEncoding(); }
	@Override public long getExpiration() { return delegate.getExpiration(); }
	@Override public long getDate() { return delegate.getDate(); }
	@Override public long getLastModified() { return delegate.getLastModified(); }
	@Override public String getHeaderField(String name) { return delegate.getHeaderField(name); }
	@Override public String getHeaderField(int n) { return delegate.getHeaderField(n); }
	@Override public String getHeaderFieldKey(int n) { return delegate.getHeaderFieldKey(n); }
	@Override public Map<String, List<String>> getHeaderFields() { return delegate.getHeaderFields(); }
	@Override public int getHeaderFieldInt(String name, int def) { return delegate.getHeaderFieldInt(name, def); }
	@Override public long getHeaderFieldLong(String name, long def) { return delegate.getHeaderFieldLong(name, def); }
	@Override public long getHeaderFieldDate(String name, long def) { return delegate.getHeaderFieldDate(name, def); }
	@Override public Object getContent() throws IOException { return delegate.getContent(); }
	@Override public Object getContent(Class[] classes) throws IOException { return delegate.getContent(classes); }
	@Override public String toString() { return delegate.toString(); }
}
