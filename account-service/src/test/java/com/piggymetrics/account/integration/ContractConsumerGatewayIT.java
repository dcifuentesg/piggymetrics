package com.piggymetrics.account.integration;

import com.piggymetrics.account.integration.support.Contract;
import com.piggymetrics.account.integration.support.Http;
import com.piggymetrics.account.integration.support.PiggyEnv;
import com.piggymetrics.account.integration.support.StubAdmin;
import com.piggymetrics.account.integration.support.TestCaseId;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import static com.piggymetrics.account.integration.support.Fixtures.parse;
import static org.junit.Assert.assertEquals;

/**
 * TC-06, lado consumidor: el Gateway real se enruta a un proveedor virtual (WireMock) que publica exactamente la
 * respuesta del contrato. Se verifica que el Gateway envía la petición pactada (método y ruta con el prefijo
 * /accounts) y entrega la respuesta sin alterarla. El lado proveedor está en S4GatewayAccountIT.
 */
public class ContractConsumerGatewayIT {

	private static PiggyEnv env;
	private static final Contract CONTRACT = Contract.load("gateway-account-get-by-name.json");

	@BeforeClass
	public static void up() {
		env = new PiggyEnv().withStub().withGateway("ext-stub").start();
		StubAdmin.stub(env.stubUrl(), "{\"request\":{\"method\":\"GET\",\"url\":\"" + CONTRACT.path() + "\"},"
				+ "\"response\":{\"status\":200,\"headers\":{\"Content-Type\":\"application/json;charset=UTF-8\"},"
				+ "\"body\":" + Http_quote(CONTRACT.exampleBody()) + "}}");
	}

	private static String Http_quote(String s) {
		return "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
	}

	@AfterClass
	public static void down() {
		if (env != null) {
			env.close();
		}
	}

	@Test
	@TestCaseId("TC-06")
	public void contratoLadoConsumidorElGatewayEnviaLaPeticionPactada() {
		StubAdmin.resetRequests(env.stubUrl());

		Http.Response r = Http.get(env.gatewayUrl(CONTRACT.path()));

		assertEquals("el proveedor debe recibir exactamente GET " + CONTRACT.path(), 1,
				StubAdmin.count(env.stubUrl(), "GET", CONTRACT.path()));
		CONTRACT.assertResponse(r);
		assertEquals("el Gateway no debe alterar el cuerpo", parse(CONTRACT.exampleBody()), parse(r.body));
	}
}
