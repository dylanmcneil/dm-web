package com.dylanmcneil.web.market;

import kafka.server.KafkaConfig;
import kafka.server.KafkaRaftServer;
import org.apache.kafka.common.Uuid;
import org.apache.kafka.common.utils.Time;
import org.apache.kafka.common.utils.Utils;
import org.apache.kafka.metadata.storage.Formatter;
import org.apache.kafka.server.common.MetadataVersion;

import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A single-node Kafka broker (KRaft, one process acting as both broker and controller) running in this JVM,
 * listening on localhost only, with its log in a temporary directory that {@link #close()} deletes.
 */
final class EmbeddedKafka implements AutoCloseable {

	private static final String NODE_ID = "1";
	private static final String CONTROLLER = "CONTROLLER";

	private final Path logDir;
	private final KafkaRaftServer server;
	private final String bootstrapServers;

	private EmbeddedKafka(Path logDir, KafkaRaftServer server, String bootstrapServers) {
		this.logDir = logDir;
		this.server = server;
		this.bootstrapServers = bootstrapServers;
	}

	/** Formats a fresh log directory and starts the broker on free localhost ports. */
	static EmbeddedKafka start(Map<String, String> extraConfig) throws Exception {
		Path logDir = Files.createTempDirectory("market-kafka-");
		try {
			int port = freePort();
			int controllerPort = freePort();
			Map<String, Object> config = new HashMap<>(extraConfig);
			config.put("process.roles", "broker,controller");
			config.put("node.id", NODE_ID);
			config.put("controller.quorum.voters", NODE_ID + "@localhost:" + controllerPort);
			config.put("controller.listener.names", CONTROLLER);
			config.put("listeners",
					"PLAINTEXT://localhost:" + port + "," + CONTROLLER + "://localhost:" + controllerPort);
			config.put("advertised.listeners", "PLAINTEXT://localhost:" + port);
			config.put("listener.security.protocol.map", "PLAINTEXT:PLAINTEXT," + CONTROLLER + ":PLAINTEXT");
			config.put("inter.broker.listener.name", "PLAINTEXT");
			config.put("log.dirs", logDir.toString());
			KafkaConfig kafkaConfig = new KafkaConfig(config, false);

			new Formatter()
					.setPrintStream(new PrintStream(OutputStream.nullOutputStream(), false, StandardCharsets.UTF_8))
					.setNodeId(Integer.parseInt(NODE_ID))
					.setClusterId(Uuid.randomUuid().toString())
					.setDirectories(List.of(logDir.toString()))
					.setMetadataLogDirectory(logDir.toString())
					.setControllerListenerName(CONTROLLER)
					.setReleaseVersion(MetadataVersion.latestProduction())
					.run();

			KafkaRaftServer server = new KafkaRaftServer(kafkaConfig, Time.SYSTEM);
			server.startup();
			return new EmbeddedKafka(logDir, server, "localhost:" + port);
		} catch (Exception | Error e) {
			Utils.delete(logDir.toFile());
			throw e;
		}
	}

	String bootstrapServers() {
		return bootstrapServers;
	}

	@Override
	public void close() throws IOException {
		try {
			server.shutdown();
			server.awaitShutdown();
		} finally {
			Utils.delete(logDir.toFile());
		}
	}

	private static int freePort() throws IOException {
		// Only asks the OS for a free port on loopback and closes at once; no data ever crosses it
		// nosemgrep: java.lang.security.audit.crypto.unencrypted-socket.unencrypted-socket
		try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
			return socket.getLocalPort();
		}
	}
}
