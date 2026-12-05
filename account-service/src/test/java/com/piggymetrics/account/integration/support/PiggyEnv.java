package com.piggymetrics.account.integration.support;

import com.github.dockerjava.api.DockerClient;
import com.github.dockerjava.api.model.ContainerNetwork;
import com.mongodb.MongoClient;
import com.mongodb.ServerAddress;
import com.mongodb.client.MongoCollection;
import org.bson.Document;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.images.builder.ImageFromDockerfile;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Ambiente efímero de las pruebas de integración, creado por las propias pruebas con Testcontainers.
 *
 * <ul>
 *   <li>Red Docker propia y temporal; los componentes se encuentran por alias, nunca por IP ni puerto fijo.</li>
 *   <li>{@code account-mongodb}: MongoDB 3.6 (misma serie que la imagen de producción, basada en mongo:3).</li>
 *   <li>{@code account-service} y {@code gateway}: imágenes construidas desde los Dockerfile del repositorio con
 *       los .jar que compila el script (componentes reales, no dobles).</li>
 *   <li>{@code ext-stub}: WireMock. Sustituye a Auth Service y Statistics Service, que están FUERA de las
 *       subestructuras; en la prueba de contrato del lado consumidor también hace de proveedor.</li>
 * </ul>
 *
 * Fuera de las subestructuras también quedan Config Server, Eureka y RabbitMQ: se desactivan y su configuración
 * se reemplaza por los mismos valores de config/src/main/resources/shared/*.yml.
 *
 * Defectos de interacción (sección de adecuación): se activan con -Ddefect=...
 *   strip-prefix     el Gateway quita el prefijo /accounts al reenviar (cambia la ruta en un solo lado).
 *   gateway-timeout  el Gateway espera 1 s en lugar de 20 s (reduce un límite en un solo lado).
 *   wrong-db         Account Service usa otra base de datos (cambia el destino de los datos en el conector a Mongo).
 */
public final class PiggyEnv implements AutoCloseable {

	public static final String DEFECT = System.getProperty("defect", "none");

	private static final Path REPO = Paths.get("..").toAbsolutePath().normalize();
	private static final Duration SERVICE_STARTUP = Duration.ofMinutes(4);

	public final Network network = Network.newNetwork();
	public GenericContainer<?> mongo;
	public GenericContainer<?> account;
	public GenericContainer<?> gateway;
	public GenericContainer<?> stub;
	public GenericContainer<?> browser;

	private final List<GenericContainer<?>> started = new ArrayList<>();
	private MongoClient mongoClient;

	// ------------------------------------------------------------------ construcción

	public PiggyEnv withStub() {
		stub = new GenericContainer<>("wiremock/wiremock:2.35.0")
				.withNetwork(network).withNetworkAliases("ext-stub")
				.withExposedPorts(8080)
				.waitingFor(Wait.forHttp("/__admin/mappings").forStatusCode(200));
		return this;
	}

	public PiggyEnv withMongo() {
		mongo = new GenericContainer<>("mongo:3.6")
				.withNetwork(network).withNetworkAliases("account-mongodb")
				.withExposedPorts(27017)
				.waitingFor(Wait.forLogMessage(".*waiting for connections on port.*\\n", 1));
		return this;
	}

	public PiggyEnv withAccount() {
		String db = "wrong-db".equals(DEFECT) ? "piggymetrics_otra" : "piggymetrics";
		String json = "{"
				+ "\"spring.cloud.config.enabled\":false,"
				+ "\"eureka.client.enabled\":false,"
				+ "\"ribbon.eureka.enabled\":false,"
				+ "\"spring.cloud.bus.enabled\":false,"
				+ "\"hystrix.stream.queue.enabled\":false,"
				+ "\"management.health.rabbit.enabled\":false,"
				+ "\"spring.data.mongodb.uri\":\"mongodb://account-mongodb:27017/" + db + "\","
				+ "\"server.port\":6000,"
				+ "\"server.servlet.context-path\":\"/accounts\","
				+ "\"security.oauth2.resource.user-info-uri\":\"http://ext-stub:8080/uaa/users/current\","
				+ "\"security.oauth2.client.clientId\":\"account-service\","
				+ "\"security.oauth2.client.clientSecret\":\"secret\","
				+ "\"security.oauth2.client.accessTokenUri\":\"http://ext-stub:8080/uaa/oauth/token\","
				+ "\"security.oauth2.client.grant-type\":\"client_credentials\","
				+ "\"security.oauth2.client.scope\":\"server\","
				+ "\"auth-service.ribbon.listOfServers\":\"ext-stub:8080\","
				+ "\"statistics-service.ribbon.listOfServers\":\"ext-stub:8080\","
				+ "\"feign.hystrix.enabled\":true,"
				+ "\"hystrix.command.default.execution.isolation.thread.timeoutInMilliseconds\":10000"
				+ "}";
		account = new GenericContainer<>(image("account-service", "account-service.jar"))
				.withNetwork(network).withNetworkAliases("account-service")
				.withExposedPorts(6000)
				.withEnv("CONFIG_SERVICE_PASSWORD", "x")
				.withEnv("ACCOUNT_SERVICE_PASSWORD", "secret")
				.withEnv("MONGODB_PASSWORD", "x")
				.withEnv("SPRING_CLOUD_CONFIG_ENABLED", "false")
				.withEnv("EUREKA_CLIENT_ENABLED", "false")
				.withEnv("SPRING_APPLICATION_JSON", json)
				.waitingFor(Wait.forLogMessage(".*Started AccountApplication.*\\n", 1).withStartupTimeout(SERVICE_STARTUP));
		return this;
	}

	/** @param target "account-service" (componente real) o "ext-stub" (lado consumidor de la prueba de contrato) */
	public PiggyEnv withGateway(String target) {
		boolean strip = "strip-prefix".equals(DEFECT);
		int timeout = "gateway-timeout".equals(DEFECT) ? 1000 : 20000;
		int port = "ext-stub".equals(target) ? 8080 : 6000;
		String json = "{"
				+ "\"spring.cloud.config.enabled\":false,"
				+ "\"eureka.client.enabled\":false,"
				+ "\"server.port\":4000,"
				+ "\"zuul.ignoredServices\":\"*\","
				+ "\"zuul.host.connect-timeout-millis\":" + timeout + ","
				+ "\"zuul.host.socket-timeout-millis\":" + timeout + ","
				+ "\"zuul.routes.account-service.path\":\"/accounts/**\","
				+ "\"zuul.routes.account-service.url\":\"http://" + target + ":" + port + "\","
				+ "\"zuul.routes.account-service.stripPrefix\":" + strip + ","
				+ "\"zuul.routes.account-service.sensitiveHeaders\":\"\""
				+ "}";
		gateway = new GenericContainer<>(image("gateway", "gateway.jar"))
				.withNetwork(network).withNetworkAliases("gateway")
				.withExposedPorts(4000)
				.withEnv("CONFIG_SERVICE_PASSWORD", "x")
				.withEnv("SPRING_CLOUD_CONFIG_ENABLED", "false")
				.withEnv("EUREKA_CLIENT_ENABLED", "false")
				.withEnv("SPRING_APPLICATION_JSON", json)
				.waitingFor(Wait.forLogMessage(".*Started GatewayApplication.*\\n", 1).withStartupTimeout(SERVICE_STARTUP));
		return this;
	}

	/**
	 * Navegador real (Chrome) controlado con Selenium WebDriver. Está en la misma red y abre el FrontEnd por el
	 * alias del Gateway, igual que lo haría un usuario. Se usa la serie 3.141.59, compatible con Java 8.
	 */
	public PiggyEnv withBrowser() {
		browser = new GenericContainer<>("selenium/standalone-chrome:3.141.59-20210929")
				.withNetwork(network).withNetworkAliases("browser")
				.withExposedPorts(4444)
				.withSharedMemorySize(2L * 1024 * 1024 * 1024)
				.waitingFor(Wait.forHttp("/wd/hub/status").forStatusCode(200).withStartupTimeout(Duration.ofMinutes(5)));
		return this;
	}

	/** Dirección del FrontEnd vista desde el navegador (dentro de la red de la prueba). */
	public String frontEndUrl() {
		return "http://gateway:4000/";
	}

	public String webDriverUrl() {
		return "http://" + browser.getHost() + ":" + browser.getMappedPort(4444) + "/wd/hub";
	}

	private static ImageFromDockerfile image(String module, String jar) {
		Path dir = REPO.resolve(module);
		Path jarPath = dir.resolve("target").resolve(jar);
		if (!jarPath.toFile().exists()) {
			throw new IllegalStateException("No existe " + jarPath + ". Ejecuta primero el script, que compila los .jar.");
		}
		return new ImageFromDockerfile("piggymetrics-it-" + module, false)
				.withFileFromPath("Dockerfile", dir.resolve("Dockerfile"))
				.withFileFromPath("target/" + jar, jarPath);
	}

	public PiggyEnv start() {
		for (GenericContainer<?> c : new GenericContainer<?>[]{stub, mongo, account, gateway, browser}) {
			if (c != null) {
				c.start();
				started.add(c);
			}
		}
		if (stub != null) {
			StubAdmin.defaultStubs(stubUrl());
		}
		return this;
	}

	@Override
	public void close() {
		if (mongoClient != null) {
			mongoClient.close();
		}
		List<GenericContainer<?>> reverse = new ArrayList<>(started);
		Collections.reverse(reverse);
		for (GenericContainer<?> c : reverse) {
			try {
				c.stop();
			} catch (RuntimeException ignored) {
				// el contenedor pudo quedar detenido por una prueba de fallos
			}
		}
		network.close();
	}

	// ------------------------------------------------------------------ acceso

	public String accountUrl(String path) {
		return "http://" + account.getHost() + ":" + account.getMappedPort(6000) + "/accounts" + path;
	}

	public String gatewayUrl(String path) {
		return "http://" + gateway.getHost() + ":" + gateway.getMappedPort(4000) + path;
	}

	public String stubUrl() {
		return "http://" + stub.getHost() + ":" + stub.getMappedPort(8080);
	}

	/** Colección real "accounts" de la base usada en producción (piggymetrics). Oráculo del lado del almacén. */
	public MongoCollection<Document> accounts() {
		if (mongoClient == null) {
			mongoClient = new MongoClient(new ServerAddress(mongo.getHost(), mongo.getMappedPort(27017)));
		}
		return mongoClient.getDatabase("piggymetrics").getCollection("accounts");
	}

	// ------------------------------------------------------------------ inyección de fallos

	private static DockerClient docker() {
		return DockerClientFactory.instance().client();
	}

	/** Detiene el contenedor (la parte cae y su puerto deja de aceptar conexiones). */
	public static void stop(GenericContainer<?> c) {
		docker().stopContainerCmd(c.getContainerId()).withTimeout(5).exec();
	}

	/** Congela el contenedor: sigue en la red pero no responde. */
	public static void pause(GenericContainer<?> c) {
		docker().pauseContainerCmd(c.getContainerId()).exec();
	}

	public static void unpause(GenericContainer<?> c) {
		docker().unpauseContainerCmd(c.getContainerId()).exec();
	}

	/** Corta el enlace: saca el contenedor de la red de la prueba. */
	public void disconnect(GenericContainer<?> c) {
		docker().disconnectFromNetworkCmd().withNetworkId(network.getId()).withContainerId(c.getContainerId()).withForce(true).exec();
	}

	public void reconnect(GenericContainer<?> c, String alias) {
		docker().connectToNetworkCmd().withNetworkId(network.getId()).withContainerId(c.getContainerId())
				.withContainerNetwork(new ContainerNetwork().withAliases(alias)).exec();
	}
}
