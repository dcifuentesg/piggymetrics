package com.piggymetrics.account.integration;

import com.piggymetrics.account.integration.support.Http;
import com.piggymetrics.account.integration.support.PiggyEnv;
import com.piggymetrics.account.integration.support.StubAdmin;
import com.piggymetrics.account.integration.support.TestCaseId;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.FixMethodOrder;
import org.junit.Test;
import org.junit.runners.MethodSorters;

import static com.piggymetrics.account.integration.support.Fixtures.demoDocument;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * Inyección de fallos en Gateway → Account Service (TC-07 a TC-09) y flujo de error Gateway → Account → MongoDB (TC-11).
 * Cada prueba restaura lo que rompe, excepto las dos últimas (MongoDB y Account Service detenidos), que por eso van
 * al final; el orden está fijado por nombre.
 *
 * Límite del conector: zuul.host.socket-timeout-millis = 20 000 ms (config/src/main/resources/shared/gateway.yml).
 */
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
public class FaultInjectionIT {

	private static final long GATEWAY_TIMEOUT_MS = 20_000;
	private static PiggyEnv env;

	@BeforeClass
	public static void up() {
		env = new PiggyEnv().withStub().withMongo().withAccount().withGateway("account-service").start();
		env.accounts().insertOne(demoDocument("fallos"));
		// calentamiento: la primera petición por Zuul abre el pool de conexiones
		Http.get(env.gatewayUrl("/accounts/demo"));
	}

	@AfterClass
	public static void down() {
		if (env != null) {
			env.close();
		}
	}

	@Test
	@TestCaseId("TC-08")
	public void a_proveedorQueNoRespondeElGatewayCortaAlLimiteDe20s() {
		PiggyEnv.pause(env.account);
		Http.Response r;
		try {
			r = Http.get(env.gatewayUrl("/accounts/demo"));
		} finally {
			PiggyEnv.unpause(env.account);
		}
		System.out.println("[TC-08] observado: " + r);
		assertFalse("no debe entregar datos de cuenta", r.body.contains("\"saving\""));
		assertTrue("debe esperar hasta el límite de 20 s, esperó " + r.millis + " ms",
				r.millis >= GATEWAY_TIMEOUT_MS - 1_000 && r.millis <= GATEWAY_TIMEOUT_MS + 15_000);
		assertEquals("tras reanudar, el conector se recupera", 200, Http.get(env.gatewayUrl("/accounts/demo")).status);
		assertTrue("debe responder con un estado de error (5xx): " + r, r.status >= 500);
	}

	@Test
	@TestCaseId("TC-09")
	public void b_conexionCortadaElGatewayInformaElFallo() {
		env.disconnect(env.account);
		Http.Response r;
		try {
			r = Http.get(env.gatewayUrl("/accounts/demo"));
		} finally {
			env.reconnect(env.account, "account-service");
		}
		System.out.println("[TC-09] observado: " + r);
		assertFalse("no debe entregar datos de cuenta", r.body.contains("\"saving\""));
		assertTrue("el fallo debe informarse dentro del límite del conector, tardó " + r.millis + " ms",
				r.millis <= GATEWAY_TIMEOUT_MS + 15_000);
		assertTrue("debe responder con un estado de error (5xx): " + r, r.status >= 500);
	}

	@Test
	@TestCaseId("TC-11")
	public void c_flujoDeErrorConMongoCaidoNoSeEntregaNingunaCuenta() {
		StubAdmin.resetRequests(env.stubUrl());
		PiggyEnv.stop(env.mongo);

		Http.Response consulta = Http.get(env.gatewayUrl("/accounts/demo"));
		Http.Response registro = Http.post(env.gatewayUrl("/accounts/"), "{\"username\":\"sinmongo\",\"password\":\"secret\"}");

		System.out.println("[TC-11] consulta: " + consulta);
		System.out.println("[TC-11] registro: " + registro);
		assertFalse("no debe entregar datos de cuenta", consulta.body.contains("\"saving\""));
		assertEquals("sin persistencia no debe crearse el usuario en Auth", 0,
				StubAdmin.count(env.stubUrl(), "POST", "/uaa/users"));
		assertTrue("la consulta debe responder con un estado de error (5xx): " + consulta, consulta.status >= 500);
		assertTrue("el registro debe responder con un estado de error (5xx): " + registro, registro.status >= 500);
	}

	@Test
	@TestCaseId("TC-07")
	public void d_proveedorCaidoElGatewayRespondeConError() {
		PiggyEnv.stop(env.account);

		Http.Response r = Http.get(env.gatewayUrl("/accounts/demo"));

		System.out.println("[TC-07] observado: " + r);
		assertFalse("no debe entregar datos de cuenta", r.body.contains("\"saving\""));
		assertTrue("con el proveedor caído el fallo debe ser rápido, tardó " + r.millis + " ms", r.millis < GATEWAY_TIMEOUT_MS);
		assertTrue("debe responder con un estado de error (5xx): " + r, r.status >= 500);
	}
}
