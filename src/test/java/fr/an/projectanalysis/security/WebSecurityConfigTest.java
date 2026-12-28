package fr.an.projectanalysis.security;

import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.net.ConnectException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Runs a real server, and calls it both through loopback and through a network address of this machine. */
class WebSecurityConfigTest {

    @SpringBootConfiguration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @Import({WebSecurityConfig.class, PingController.class})
    static class TestApp {
    }

    @RestController
    static class PingController {
        @GetMapping("/ping")
        public String ping() {
            return "pong";
        }

        @PostMapping("/ping")
        public String post() {
            return "pong";
        }
    }

    @Test
    void defaultConfigurationRefusesNetworkConnections() throws Exception {
        String networkAddress = networkAddress();
        try (ConfigurableApplicationContext context = start()) {
            assertEquals(200, send(request(context, "127.0.0.1").GET()));
            assertEquals(200, send(request(context, "127.0.0.1").POST(HttpRequest.BodyPublishers.noBody())));
            assertThrows(ConnectException.class, () -> send(request(context, networkAddress).GET()));
        }
    }

    @Test
    void optInRemoteAccessRequiresAuthentication() throws Exception {
        String networkAddress = networkAddress();
        try (ConfigurableApplicationContext context = start("--server.address=0.0.0.0",
                "--spring.security.user.name=user", "--spring.security.user.password=secret")) {
            String basic = "Basic " + Base64.getEncoder().encodeToString("user:secret".getBytes());
            assertEquals(200, send(request(context, "127.0.0.1").GET()));
            assertEquals(401, send(request(context, networkAddress).GET()));
            assertEquals(200, send(request(context, networkAddress).header("Authorization", basic).GET()));
            // no CSRF token
            assertEquals(403, send(request(context, networkAddress).header("Authorization", basic)
                    .POST(HttpRequest.BodyPublishers.noBody())));
        }
    }

    private static ConfigurableApplicationContext start(String... args) {
        String[] allArgs = new String[args.length + 1];
        allArgs[0] = "--server.port=0";
        System.arraycopy(args, 0, allArgs, 1, args.length);
        return SpringApplication.run(TestApp.class, allArgs);
    }

    private static HttpRequest.Builder request(ConfigurableApplicationContext context, String host) {
        String port = context.getEnvironment().getProperty("local.server.port");
        return HttpRequest.newBuilder(URI.create("http://" + host + ":" + port + "/ping"));
    }

    private static int send(HttpRequest.Builder request) throws IOException, InterruptedException {
        try (HttpClient client = HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY).build()) {
            return client.send(request.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
        }
    }

    private static String networkAddress() throws IOException {
        InetAddress address = NetworkInterface.networkInterfaces()
                .flatMap(NetworkInterface::inetAddresses)
                .filter(a -> a instanceof Inet4Address && !a.isLoopbackAddress())
                .findFirst().orElse(null);
        assumeTrue(address != null, "no network interface");
        return address.getHostAddress();
    }
}
