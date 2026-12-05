package com.piggymetrics.account.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.piggymetrics.account.integration.support.Browser;
import com.piggymetrics.account.integration.support.Http;
import com.piggymetrics.account.integration.support.PiggyEnv;
import com.piggymetrics.account.integration.support.StubAdmin;
import com.piggymetrics.account.integration.support.TestCaseId;
import org.bson.Document;
import org.junit.AfterClass;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static com.piggymetrics.account.integration.support.Fixtures.demoDocument;
import static com.piggymetrics.account.integration.support.Fixtures.parse;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Subestructuras con el FrontEnd real en un navegador: Chrome en el contenedor de Selenium, controlado por WebDriver.
 *
 * <ul>
 *   <li>SE-2 (FrontEnd ↔ API Gateway ↔ Account Service): TC-03.</li>
 *   <li>SE-1 (FrontEnd ↔ API Gateway ↔ Account Service ↔ Account DB): TC-10 (flujo principal) y TC-11 (flujo de error).</li>
 * </ul>
 *
 * Reales: FrontEnd (lo sirve el Gateway y corre en Chrome), Gateway, Account Service y MongoDB.
 * WireMock: Auth Service y Statistics Service, fuera de las subestructuras.
 * El orden es fijo porque TC-11 detiene MongoDB y eso no se revierte dentro de la clase.
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class S1S2FrontEndIT {

	private static PiggyEnv env;
	private static Browser browser;

	@BeforeClass
	public static void up() {
		env = new PiggyEnv().withStub().withMongo().withAccount().withGateway("account-service").withBrowser().start();
		browser = Browser.open(env.webDriverUrl());
	}

	@AfterClass
	public static void down() {
		if (browser != null) {
			browser.close();
		}
		if (env != null) {
			env.close();
		}
	}

	@Before
	public void isolate() {
		env.accounts().drop();
		StubAdmin.resetRequests(env.stubUrl());
	}

	// ------------------------------------------------------------------ casos

	@Test
	@TestCaseId("TC-03")
	public void a_elNavegadorPideLaCuentaDemoAlGatewayYMuestraLaRespuesta() {
		String marca = "fe-" + UUID.randomUUID();
		env.accounts().insertOne(demoDocument(marca));

		abrirFrontEnd();
		long ms = elegirDemo();
		Resultado res = esperarResultado(30);
		System.out.println("[TC-03] observado en el navegador: " + res + " (clic resuelto en " + ms + " ms)");

		// Conector FrontEnd → Gateway: el navegador emitió GET /accounts/demo hacia el Gateway.
		assertTrue("el navegador debe pedir /accounts/demo al Gateway; pidió " + res.peticiones,
				res.peticiones.contains("http://gateway:4000/accounts/demo"));
		assertTrue("no debe mostrarse un error: " + res, res.alerta == null);
		// Lado proveedor: lo que llegó al navegador es lo que entrega Account Service (misma marca única).
		JsonNode directo = parse(Http.get(env.accountUrl("/demo")).body);
		assertEquals("la interfaz debe tener la cuenta que entrega Account Service", directo.get("note").asText(), res.nota);
		assertTrue("la pantalla debe mostrar la cuenta demo: '" + res.titulo + "'", res.titulo.contains("demo"));
	}

	@Test
	@TestCaseId("TC-10")
	public void b_flujoPrincipalEnElNavegadorMuestraLaCuentaGuardadaEnMongo() {
		String marca = "flujo-fe-" + UUID.randomUUID();
		env.accounts().insertOne(demoDocument(marca));

		abrirFrontEnd();
		elegirDemo();
		Resultado res = esperarResultado(30);
		System.out.println("[TC-10] observado en el navegador: " + res);

		Document enMongo = env.accounts().find(new Document("_id", "demo")).first();
		assertNotNull(enMongo);
		assertTrue("no debe mostrarse un error: " + res, res.alerta == null);
		assertTrue("la pantalla debe mostrar la cuenta demo: '" + res.titulo + "'", res.titulo.contains("demo"));
		assertEquals("nota en la interfaz vs. MongoDB", enMongo.getString("note"), res.nota);
		assertEquals("ahorro en la interfaz vs. MongoDB",
				Double.parseDouble(((Document) enMongo.get("saving")).getString("amount")), res.ahorro, 0.001);
		assertEquals("ingresos en la interfaz vs. MongoDB", ((List<?>) enMongo.get("incomes")).size(), res.ingresos);
		assertEquals("gastos en la interfaz vs. MongoDB", ((List<?>) enMongo.get("expenses")).size(), res.gastos);
	}

	@Test
	@TestCaseId("TC-11")
	public void c_flujoDeErrorConMongoCaidoElNavegadorAvisaYNoMuestraCuenta() {
		env.accounts().insertOne(demoDocument("no-debe-verse"));
		PiggyEnv.stop(env.mongo);

		abrirFrontEnd();
		long ms = elegirDemo();
		Resultado res = esperarResultado(60);
		System.out.println("[TC-11] observado en el navegador: " + res + " (clic resuelto en " + ms + " ms)");

		assertFalse("no debe mostrarse la cuenta como exitosa: " + res, res.titulo.contains("demo"));
		assertNotNull("el FrontEnd debe avisar el error con su alerta (login.js); no hubo alerta. " + res, res.alerta);
		assertTrue("mensaje de error previsto en login.js: " + res, res.alerta.contains("Something went wrong"));
	}

	// ------------------------------------------------------------------ navegador

	private static void abrirFrontEnd() {
		browser.takeAlert();
		browser.navigate(env.frontEndUrl());
		long fin = System.currentTimeMillis() + 30_000;
		while (!jsSeguro("return document.readyState === 'complete' && typeof window.$ === 'function';").asBoolean(false)) {
			if (System.currentTimeMillis() > fin) {
				throw new AssertionError("el FrontEnd no terminó de cargar en el navegador");
			}
			dormir(300);
		}
		// Registro de errores de JavaScript, solo para el reporte.
		browser.js("window.__errores = []; window.addEventListener('error', function (e) { window.__errores.push(String(e.message)); });");
		// Stub de la API externa de tasas de cambio. launch.js la pide directamente desde el navegador a
		// api.exchangeratesapi.io, que está fuera de las subestructuras (y hoy exige una clave). Sin tasas, el
		// tablero no se dibuja (hallazgo HI-04), así que se fijan valores controlados como haría ese servicio.
		JsonNode tasas = jsSeguro("return [global.usd, global.eur];");
		if (!tasasImpresas) {
			System.out.println("[FE] tasas recibidas de la API externa antes del stub: usd=" + tasas.path(0) + ", eur=" + tasas.path(1));
			tasasImpresas = true;
		}
		browser.js("global.usd = 90; global.eur = 98;");
	}

	private static boolean tasasImpresas;

	/** El usuario abre la información de la página y pulsa "Demo account". Devuelve lo que tardó el clic. */
	private static long elegirDemo() {
		long t0 = System.currentTimeMillis();
		try {
			String info = browser.find(".flipinfo");
			if (info != null && browser.displayed(info)) {
				browser.click(info);
				dormir(1500);
			}
			String demo = browser.find(".demobutton");
			if (demo != null && browser.displayed(demo)) {
				browser.click(demo);
			} else {
				// el botón existe pero la animación no lo dejó visible: se dispara el mismo manejador del FrontEnd
				browser.js("$('.demobutton').trigger('click');");
			}
		} catch (Browser.WebDriverError e) {
			// "unexpected alert open": la alerta del FrontEnd apareció durante el clic; se lee después
			if (!e.error.contains("alert")) {
				throw e;
			}
		}
		return System.currentTimeMillis() - t0;
	}

	private static Resultado esperarResultado(int segundos) {
		Resultado r = new Resultado();
		long fin = System.currentTimeMillis() + segundos * 1000L;
		while (System.currentTimeMillis() < fin) {
			r.alerta = browser.takeAlert();
			if (r.alerta != null || jsSeguro("return $('#lefttitle').text();").asText("").contains("demo")) {
				break;
			}
			dormir(500);
		}
		if (r.alerta == null) {
			r.alerta = browser.takeAlert();
		}
		r.titulo = jsSeguro("return $('#lefttitle').text();").asText("").trim();
		JsonNode d = jsSeguro("return (typeof user === 'object' && user && user.login) ? {nota: user.notes,"
				+ " ahorro: Number(savings.freeMoney), ingresos: Object.keys(incomes).length,"
				+ " gastos: Object.keys(expenses).length} : null;");
		if (d.isObject()) {
			r.nota = d.path("nota").isNull() ? null : d.path("nota").asText();
			r.ahorro = d.path("ahorro").asDouble(Double.NaN);
			r.ingresos = d.path("ingresos").asInt(-1);
			r.gastos = d.path("gastos").asInt(-1);
		}
		for (JsonNode u : jsSeguro("return performance.getEntriesByType('resource').map(function (e) { return e.name; });")) {
			r.peticiones.add(u.asText());
		}
		r.erroresJs = jsSeguro("return window.__errores || [];").toString();
		return r;
	}

	private static JsonNode jsSeguro(String script) {
		try {
			return browser.js(script);
		} catch (RuntimeException e) {
			return com.fasterxml.jackson.databind.node.NullNode.getInstance();
		}
	}

	private static void dormir(long ms) {
		try {
			Thread.sleep(ms);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	/** Lo que el usuario ve después de elegir Demo. */
	private static final class Resultado {
		String alerta;
		String titulo = "";
		String nota;
		double ahorro = Double.NaN;
		int ingresos = -1;
		int gastos = -1;
		List<String> peticiones = new ArrayList<>();
		String erroresJs = "[]";

		@Override
		public String toString() {
			return "alerta=" + (alerta == null ? "ninguna" : "'" + alerta + "'") + ", título='" + titulo + "', nota=" + nota
					+ ", ahorro=" + ahorro + ", ingresos=" + ingresos + ", gastos=" + gastos + ", errores JS=" + erroresJs;
		}
	}
}
