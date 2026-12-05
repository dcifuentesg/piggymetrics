package com.piggymetrics.account.integration.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Control de WireMock por su API de administración: registra respuestas y cuenta las peticiones recibidas.
 * Las peticiones contadas son el oráculo "del otro lado" de los conectores Account → Auth y Account → Statistics,
 * y del conector Gateway → proveedor en la prueba de contrato del lado consumidor.
 */
public final class StubAdmin {

	private static final ObjectMapper MAPPER = new ObjectMapper();

	private StubAdmin() {
	}

	/** Respuestas de las partes externas a las subestructuras (Auth Service y Statistics Service). */
	static void defaultStubs(String base) {
		stub(base, "{\"request\":{\"method\":\"POST\",\"url\":\"/uaa/oauth/token\"},"
				+ "\"response\":{\"status\":200,\"headers\":{\"Content-Type\":\"application/json\"},"
				+ "\"jsonBody\":{\"access_token\":\"service-token\",\"token_type\":\"bearer\",\"expires_in\":3600,\"scope\":\"server\"}}}");
		stub(base, "{\"request\":{\"method\":\"GET\",\"url\":\"/uaa/users/current\"},"
				+ "\"response\":{\"status\":200,\"headers\":{\"Content-Type\":\"application/json\"},"
				+ "\"jsonBody\":{\"name\":\"demo\",\"oauth2Request\":{\"clientId\":\"browser\",\"scope\":[\"ui\"]}}}}");
		stub(base, "{\"request\":{\"method\":\"POST\",\"url\":\"/uaa/users\"},\"response\":{\"status\":200}}");
		stub(base, "{\"request\":{\"method\":\"PUT\",\"urlPathPattern\":\"/statistics/.*\"},\"response\":{\"status\":200}}");
	}

	public static void stub(String base, String mappingJson) {
		Http.Response r = Http.post(base + "/__admin/mappings", mappingJson);
		if (r.status != 201 && r.status != 200) {
			throw new IllegalStateException("No se pudo registrar el stub: " + r);
		}
	}

	public static void resetRequests(String base) {
		Http.send("DELETE", base + "/__admin/requests", null, null);
	}

	/** Número de peticiones recibidas con ese método y URL exacta. */
	public static int count(String base, String method, String url) {
		Http.Response r = Http.post(base + "/__admin/requests/count",
				"{\"method\":\"" + method + "\",\"url\":\"" + url + "\"}");
		try {
			return MAPPER.readTree(r.body).get("count").asInt();
		} catch (Exception e) {
			throw new IllegalStateException("Respuesta inesperada de WireMock: " + r, e);
		}
	}

	/** Cuerpo de la última petición recibida con ese método y URL, o null. */
	public static JsonNode lastBody(String base, String method, String url) {
		Http.Response r = Http.post(base + "/__admin/requests/find",
				"{\"method\":\"" + method + "\",\"url\":\"" + url + "\"}");
		try {
			JsonNode reqs = MAPPER.readTree(r.body).get("requests");
			if (reqs == null || reqs.size() == 0) {
				return null;
			}
			return MAPPER.readTree(reqs.get(reqs.size() - 1).get("body").asText());
		} catch (Exception e) {
			throw new IllegalStateException("Respuesta inesperada de WireMock: " + r, e);
		}
	}
}
