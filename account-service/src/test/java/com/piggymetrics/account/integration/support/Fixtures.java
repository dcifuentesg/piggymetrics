package com.piggymetrics.account.integration.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.bson.Document;

import java.util.Arrays;
import java.util.Collections;
import java.util.Date;

/** Datos de prueba y utilidades de JSON. */
public final class Fixtures {

	public static final ObjectMapper JSON = new ObjectMapper();

	private Fixtures() {
	}

	/** Documento "demo" con la forma que escribe Spring Data (BigDecimal como texto, enums como nombre). */
	public static Document demoDocument(String note) {
		Document saving = new Document("amount", "5900").append("currency", "USD").append("interest", "3.32")
				.append("deposit", true).append("capitalization", false);
		Document salary = new Document("title", "Salary").append("amount", "42000").append("currency", "USD")
				.append("period", "YEAR").append("icon", "wallet");
		Document rent = new Document("title", "Rent").append("amount", "1300").append("currency", "USD")
				.append("period", "MONTH").append("icon", "home");
		return new Document("_id", "demo").append("lastSeen", new Date()).append("note", note)
				.append("incomes", Collections.singletonList(salary))
				.append("expenses", Arrays.asList(rent))
				.append("saving", saving)
				.append("_class", "com.piggymetrics.account.domain.Account");
	}

	/** Cuerpo JSON válido para PUT /accounts/current con la nota indicada. */
	public static String accountUpdate(String note) {
		try {
			return JSON.writeValueAsString(JSON.createObjectNode()
					.put("note", note)
					.set("saving", JSON.createObjectNode().put("amount", 100).put("currency", "USD")
							.put("interest", 0).put("deposit", false).put("capitalization", false)));
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	public static String user(String username, String password) {
		return "{\"username\":\"" + username + "\",\"password\":\"" + password + "\"}";
	}

	public static String repeat(char c, int n) {
		char[] a = new char[n];
		Arrays.fill(a, c);
		return new String(a);
	}

	public static JsonNode parse(String json) {
		try {
			return JSON.readTree(json);
		} catch (Exception e) {
			throw new AssertionError("La respuesta no es JSON: " + json, e);
		}
	}
}
