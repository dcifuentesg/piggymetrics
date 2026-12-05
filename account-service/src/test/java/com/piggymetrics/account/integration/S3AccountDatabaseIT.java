package com.piggymetrics.account.integration;

import com.fasterxml.jackson.databind.JsonNode;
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

import static com.piggymetrics.account.integration.support.Fixtures.accountUpdate;
import static com.piggymetrics.account.integration.support.Fixtures.demoDocument;
import static com.piggymetrics.account.integration.support.Fixtures.parse;
import static com.piggymetrics.account.integration.support.Fixtures.repeat;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Subestructura 3: Account Service ↔ Account DB (conector Spring Data MongoDB).
 * Reales: Account Service (contenedor construido desde su Dockerfile) y MongoDB 3.6.
 * Fuera de la subestructura (WireMock): Auth Service (user-info y token) y Statistics Service.
 * Driver: peticiones HTTP directas a Account Service. Oráculo: el documento en MongoDB (el otro lado del conector).
 */
public class S3AccountDatabaseIT {

	private static PiggyEnv env;

	@BeforeClass
	public static void up() {
		env = new PiggyEnv().withStub().withMongo().withAccount().start();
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
	@TestCaseId("TC-01")
	public void lecturaDeLaCuentaDemoVieneDeMongo() {
		String marca = "seed-" + UUID.randomUUID();
		env.accounts().insertOne(demoDocument(marca));

		Http.Response r = Http.get(env.accountUrl("/demo"));

		assertEquals(r.toString(), 200, r.status);
		JsonNode body = parse(r.body);
		assertEquals("demo", body.get("name").asText());
		assertEquals("la nota debe ser la sembrada en MongoDB", marca, body.get("note").asText());
		assertEquals(5900, body.at("/saving/amount").asInt());
		assertEquals("Salary", body.at("/incomes/0/title").asText());
	}

	@Test
	@TestCaseId("TC-05")
	public void limitesDeNoteAtraviesanElConectorHastaMongo() {
		env.accounts().insertOne(demoDocument("inicial"));

		// 0 caracteres: se acepta y se guarda vacía
		Http.Response r0 = Http.put(env.accountUrl("/current"), accountUpdate(""), "user-token");
		assertEquals(r0.toString(), 200, r0.status);
		assertEquals("", noteInMongo());

		// 20 000 caracteres (límite superior): se acepta y se guarda completa
		String max = repeat('a', 20_000);
		Http.Response rMax = Http.put(env.accountUrl("/current"), accountUpdate(max), "user-token");
		assertEquals(rMax.toString(), 200, rMax.status);
		assertEquals(20_000, noteInMongo().length());

		// 20 001 caracteres: se rechaza y el documento no cambia
		Http.Response rOver = Http.put(env.accountUrl("/current"), accountUpdate(repeat('b', 20_001)), "user-token");
		assertEquals(rOver.toString(), 400, rOver.status);
		assertEquals("el documento no debe cambiar", max, noteInMongo());

		// del otro lado del conector Account → Statistics: solo los dos guardados aceptados notifican
		assertEquals(2, StubAdmin.count(env.stubUrl(), "PUT", "/statistics/demo"));
	}

	private String noteInMongo() {
		Document doc = env.accounts().find(new Document("_id", "demo")).first();
		assertNotNull("no existe el documento demo en MongoDB", doc);
		String note = doc.getString("note");
		assertTrue("el documento no tiene nota", note != null);
		return note;
	}
}
