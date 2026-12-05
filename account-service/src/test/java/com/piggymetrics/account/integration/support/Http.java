package com.piggymetrics.account.integration.support;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Driver HTTP mínimo: hace la petición y devuelve estado, cuerpo, content-type y tiempo. */
public final class Http {

	public static final class Response {
		public final int status;
		public final String body;
		public final String contentType;
		public final long millis;

		Response(int status, String body, String contentType, long millis) {
			this.status = status;
			this.body = body;
			this.contentType = contentType;
			this.millis = millis;
		}

		@Override
		public String toString() {
			return "HTTP " + status + " en " + millis + " ms: " + (body.length() > 300 ? body.substring(0, 300) + "..." : body);
		}
	}

	private Http() {
	}

	public static Response get(String url) {
		return send("GET", url, null, null);
	}

	public static Response get(String url, String bearer) {
		return send("GET", url, null, bearer);
	}

	public static Response post(String url, String json) {
		return send("POST", url, json, null);
	}

	public static Response put(String url, String json, String bearer) {
		return send("PUT", url, json, bearer);
	}

	public static Response send(String method, String url, String json, String bearer) {
		long start = System.currentTimeMillis();
		HttpURLConnection c = null;
		try {
			c = (HttpURLConnection) new URL(url).openConnection();
			c.setRequestMethod(method);
			c.setConnectTimeout(10_000);
			c.setReadTimeout(90_000);
			c.setRequestProperty("Accept", "application/json");
			if (bearer != null) {
				c.setRequestProperty("Authorization", "Bearer " + bearer);
			}
			if (json != null) {
				c.setDoOutput(true);
				c.setRequestProperty("Content-Type", "application/json");
				try (OutputStream os = c.getOutputStream()) {
					os.write(json.getBytes(StandardCharsets.UTF_8));
				}
			}
			int status = c.getResponseCode();
			InputStream in = status >= 400 ? c.getErrorStream() : c.getInputStream();
			String body = in == null ? "" : read(in);
			return new Response(status, body, c.getContentType(), System.currentTimeMillis() - start);
		} catch (IOException e) {
			throw new IllegalStateException(method + " " + url + " falló: " + e, e);
		} finally {
			if (c != null) {
				c.disconnect();
			}
		}
	}

	private static String read(InputStream in) throws IOException {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		byte[] buf = new byte[8192];
		int n;
		while ((n = in.read(buf)) > 0) {
			out.write(buf, 0, n);
		}
		in.close();
		return new String(out.toByteArray(), StandardCharsets.UTF_8);
	}
}
