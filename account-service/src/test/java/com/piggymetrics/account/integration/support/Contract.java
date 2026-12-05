package com.piggymetrics.account.integration.support;

import com.fasterxml.jackson.databind.JsonNode;

import java.io.InputStream;
import java.util.Iterator;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Contrato compartido Gateway → Account (src/test/resources/contracts), verificado por cada lado por separado. */
public final class Contract {

	public final JsonNode json;

	private Contract(JsonNode json) {
		this.json = json;
	}

	public static Contract load(String name) {
		try (InputStream in = Contract.class.getResourceAsStream("/contracts/" + name)) {
			return new Contract(Fixtures.JSON.readTree(in));
		} catch (Exception e) {
			throw new IllegalStateException("No se pudo leer el contrato " + name, e);
		}
	}

	public String path() {
		return json.at("/request/path").asText();
	}

	public String exampleBody() {
		return json.at("/response/example").toString();
	}

	/** Verifica estado, tipo de contenido y forma del cuerpo contra la sección "response" del contrato. */
	public void assertResponse(Http.Response r) {
		assertEquals("estado según el contrato: " + r, json.at("/response/status").asInt(), r.status);
		assertTrue("content-type según el contrato: " + r.contentType,
				r.contentType != null && r.contentType.startsWith(json.at("/response/contentType").asText()));
		JsonNode body = Fixtures.parse(r.body);
		assertTypes(body, json.at("/response/requiredFields"), "");
		assertTypes(body.get("saving"), json.at("/response/savingFields"), "saving.");
	}

	private static void assertTypes(JsonNode node, JsonNode spec, String prefix) {
		Iterator<Map.Entry<String, JsonNode>> it = spec.fields();
		while (it.hasNext()) {
			Map.Entry<String, JsonNode> f = it.next();
			JsonNode v = node == null ? null : node.get(f.getKey());
			assertTrue("falta el campo " + prefix + f.getKey(), v != null && !v.isNull());
			String type = f.getValue().asText();
			boolean ok = ("string".equals(type) && v.isTextual()) || ("number".equals(type) && v.isNumber())
					|| ("boolean".equals(type) && v.isBoolean()) || ("object".equals(type) && v.isObject())
					|| ("array".equals(type) && v.isArray());
			assertTrue("tipo de " + prefix + f.getKey() + ": se esperaba " + type + " y llegó " + v, ok);
		}
	}
}
