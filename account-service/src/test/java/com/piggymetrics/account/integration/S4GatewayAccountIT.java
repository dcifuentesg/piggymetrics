package com.piggymetrics.account.integration;

import com.fasterxml.jackson.databind.JsonNode;
import com.piggymetrics.account.integration.support.Contract;
import com.piggymetrics.account.integration.support.Http;
import com.piggymetrics.account.integration.support.PiggyEnv;
import com.piggymetrics.account.integration.support.StubAdmin;
import com.piggymetrics.account.integration.support.TestCaseId;
import org.bson.Document;
import org.junit.AfterClass;
import org.junit.Before;
import org.junit.BeforeClass;
import org.junit.Test;

import java.util.UUID;

import static com.piggymetrics.account.integration.support.Fixtures.demoDocument;
import static com.piggymetrics.account.integration.support.Fixtures.parse;
import static com.piggymetrics.account.integration.support.Fixtures.repeat;
import static com.piggymetrics.account.integration.support.Fixtures.user;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

/**
 * Subestructura 4: API Gateway ↔ Account Service (HTTP por la red de la prueba), y flujo principal
 * Gateway → Account Service → MongoDB (TC-10, sin navegador: el driver HTTP ocupa el lugar del FrontEnd).
 * Reales: Gateway, Account Service, MongoDB. WireMock: Auth Service y Statistics Service.
 */
public class S4GatewayAccountIT {

	private static PiggyEnv env;

	@BeforeClass
	public static void up() {
		env = new PiggyEnv().withStub().withMongo().withAccount().withGateway("account-service").start();
	}

	@AfterClass
	public static void down() {
		if (env != null) {
			env.close();
		}
	}

	@Before
	public void isolate() {
		env.accounts().drop();
		StubAdmin.resetRequests(env.stubUrl());
	}

	@Test
	@TestCaseId("TC-02")
	public void elGatewayEntregaLoQueRespondeAccountService() {
		String marca = "seed-" + UUID.randomUUID();
		env.accounts().insertOne(demoDocument(marca));

		Http.Response viaGateway = Http.get(env.gatewayUrl("/accounts/demo"));
		Http.Response directo = Http.get(env.accountUrl("/demo"));

		assertEquals(viaGateway.toString(), 200, viaGateway.status);
		assertEquals("la respuesta por el Gateway debe ser la del proveedor", parse(directo.body), parse(viaGateway.body));
		assertEquals(marca, parse(viaGateway.body).get("note").asText());
	}

	@Test
	@TestCaseId("TC-04")
	public void limitesDeUsernameYPasswordAlRegistrarPorElGateway() {
		// username: 2 y 21 se rechazan; 3 y 20 se aceptan (password válida de 6)
		assertRegistro(repeat('u', 2), "secret", false);
		assertRegistro(repeat('v', 3), "secret", true);
		assertRegistro(repeat('w', 20), "secret", true);
		assertRegistro(repeat('x', 21), "secret", false);
		// password: 5 y 41 se rechazan; 6 y 40 se aceptan (username válido)
		assertRegistro("pass05", repeat('p', 5), false);
		assertRegistro("pass06", repeat('p', 6), true);
		assertRegistro("pass40", repeat('p', 40), true);
		assertRegistro("pass41", repeat('p', 41), false);
	}

	private void assertRegistro(String username, String password, boolean valido) {
		int authAntes = StubAdmin.count(env.stubUrl(), "POST", "/uaa/users");
		Http.Response r = Http.post(env.gatewayUrl("/accounts/"), user(username, password));
		Document doc = env.accounts().find(new Document("_id", username)).first();
		int authDespues = StubAdmin.count(env.stubUrl(), "POST", "/uaa/users");
		String caso = "username de " + username.length() + ", password de " + password.length() + ": " + r;
		if (valido) {
			assertEquals(caso, 200, r.status);
			assertNotNull(caso + " — debe quedar la cuenta en MongoDB", doc);
			assertEquals(caso + " — debe crearse el usuario en Auth", authAntes + 1, authDespues);
		} else {
			assertEquals(caso, 400, r.status);
			assertNull(caso + " — no debe quedar cuenta en MongoDB", doc);
			assertEquals(caso + " — no debe llamarse a Auth", authAntes, authDespues);
		}
	}

	@Test
	@TestCaseId("TC-06")
	public void contratoLadoProveedorAccountServiceCumpleLaRespuestaPactada() {
		env.accounts().insertOne(demoDocument("contrato"));
		Contract contract = Contract.load("gateway-account-get-by-name.json");

		// El proveedor se verifica directamente, sin el Gateway: la ruta del contrato es la que recibe Account Service.
		Http.Response r = Http.get("http://" + env.account.getHost() + ":" + env.account.getMappedPort(6000) + contract.path());

		contract.assertResponse(r);
	}

	@Test
	@TestCaseId("TC-10")
	public void flujoPrincipalConsultaDeLaCuentaDemoGatewayAccountMongo() {
		String marca = "flujo-" + UUID.randomUUID();
		Document sembrado = demoDocument(marca);
		env.accounts().insertOne(sembrado);

		Http.Response r = Http.get(env.gatewayUrl("/accounts/demo"));

		assertEquals(r.toString(), 200, r.status);
		JsonNode body = parse(r.body);
		Document enMongo = env.accounts().find(new Document("_id", "demo")).first();
		assertEquals(enMongo.getString("note"), body.get("note").asText());
		assertEquals(((Document) enMongo.get("saving")).getString("amount"), body.at("/saving/amount").asText());
		assertEquals(((java.util.List<?>) enMongo.get("incomes")).size(), body.get("incomes").size());
		assertEquals(((java.util.List<?>) enMongo.get("expenses")).size(), body.get("expenses").size());
	}
}
