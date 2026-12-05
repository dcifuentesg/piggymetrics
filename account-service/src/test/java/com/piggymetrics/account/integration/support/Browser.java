package com.piggymetrics.account.integration.support;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import static com.piggymetrics.account.integration.support.Fixtures.JSON;

/**
 * Cliente mínimo del protocolo WebDriver (W3C) para controlar el Chrome del contenedor de Selenium.
 * Se habla el protocolo directamente con HTTP para no agregar al módulo dependencias que choquen con las de
 * Spring Cloud (Guava); los comandos son los mismos que envía el cliente oficial de Selenium.
 */
public final class Browser implements AutoCloseable {

	private static final String ELEMENT_KEY = "element-6066-11e4-a52e-4f735466cecf";

	/** Error devuelto por el navegador (por ejemplo "no such alert" o "unexpected alert open"). */
	public static final class WebDriverError extends RuntimeException {
		public final String error;

		WebDriverError(String error, String message) {
			super(error + ": " + message);
			this.error = error;
		}
	}

	private final String base;

	private Browser(String base) {
		this.base = base;
	}

	public static Browser open(String webDriverUrl) {
		ObjectNode chrome = JSON.createObjectNode();
		ArrayNode args = chrome.putArray("args");
		args.add("--no-sandbox").add("--disable-dev-shm-usage").add("--window-size=1366,900");
		ObjectNode caps = JSON.createObjectNode();
		caps.put("browserName", "chrome");
		caps.set("goog:chromeOptions", chrome);
		// Las alertas del FrontEnd son parte del oráculo: el navegador no debe cerrarlas por su cuenta.
		ObjectNode w3c = caps.deepCopy().put("unhandledPromptBehavior", "ignore");
		ObjectNode legacy = caps.deepCopy().put("unexpectedAlertBehaviour", "ignore");
		ObjectNode body = JSON.createObjectNode();
		body.putObject("capabilities").set("alwaysMatch", w3c);
		body.set("desiredCapabilities", legacy);

		JsonNode r = call("POST", webDriverUrl + "/session", body);
		String id = r.path("value").path("sessionId").asText(null);
		if (id == null) {
			id = r.path("sessionId").asText(null);
		}
		if (id == null) {
			throw new IllegalStateException("No se pudo abrir el navegador: " + r);
		}
		Browser b = new Browser(webDriverUrl + "/session/" + id);
		ObjectNode t = JSON.createObjectNode().put("script", 90_000).put("pageLoad", 60_000).put("implicit", 0);
		b.cmd("POST", "/timeouts", t);
		return b;
	}

	public void navigate(String url) {
		cmd("POST", "/url", JSON.createObjectNode().put("url", url));
	}

	/** Ejecuta JavaScript en la página y devuelve el valor de retorno. */
	public JsonNode js(String script) {
		ObjectNode body = JSON.createObjectNode().put("script", script);
		body.putArray("args");
		return cmd("POST", "/execute/sync", body);
	}

	/** Id del primer elemento que cumple el selector CSS, o null si no hay. */
	public String find(String css) {
		try {
			JsonNode v = cmd("POST", "/element", JSON.createObjectNode().put("using", "css selector").put("value", css));
			return v.has(ELEMENT_KEY) ? v.get(ELEMENT_KEY).asText() : v.path("ELEMENT").asText(null);
		} catch (WebDriverError e) {
			if ("no such element".equals(e.error)) {
				return null;
			}
			throw e;
		}
	}

	public boolean displayed(String element) {
		return cmd("GET", "/element/" + element + "/displayed", null).asBoolean(false);
	}

	public void click(String element) {
		cmd("POST", "/element/" + element + "/click", JSON.createObjectNode());
	}

	/** Lee y acepta la alerta abierta; null si no hay ninguna. */
	public String takeAlert() {
		try {
			String text = cmd("GET", "/alert/text", null).asText();
			cmd("POST", "/alert/accept", JSON.createObjectNode());
			return text;
		} catch (WebDriverError e) {
			if ("no such alert".equals(e.error)) {
				return null;
			}
			throw e;
		}
	}

	@Override
	public void close() {
		try {
			Http.send("DELETE", base, null, null);
		} catch (RuntimeException ignored) {
			// el navegador pudo cerrarse antes
		}
	}

	// ------------------------------------------------------------------ protocolo

	private JsonNode cmd(String method, String path, JsonNode body) {
		return call(method, base + path, body).path("value");
	}

	private static JsonNode call(String method, String url, JsonNode body) {
		Http.Response r = Http.send(method, url, body == null ? null : body.toString(), null);
		JsonNode json = r.body.isEmpty() ? JSON.createObjectNode() : Fixtures.parse(r.body);
		JsonNode value = json.path("value");
		if (value.isObject() && value.has("error")) {
			throw new WebDriverError(value.get("error").asText(), value.path("message").asText());
		}
		if (json.has("status") && json.get("status").isInt() && json.get("status").asInt() != 0) {
			throw new WebDriverError(legacyError(json.get("status").asInt()), value.path("message").asText());
		}
		if (r.status >= 400) {
			throw new WebDriverError("http " + r.status, r.body);
		}
		return json;
	}

	private static String legacyError(int status) {
		switch (status) {
			case 7:
				return "no such element";
			case 26:
				return "unexpected alert open";
			case 27:
				return "no such alert";
			default:
				return "status " + status;
		}
	}
}
