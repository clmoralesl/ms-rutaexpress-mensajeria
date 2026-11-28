package cl.rutaexpress.mensajeria.client;

import cl.rutaexpress.mensajeria.dto.ColaResumen;
import cl.rutaexpress.mensajeria.exception.BrokerNoDisponibleException;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ApiAdministracionRabbitClientTest {

    private static final String COLAS = "[{\"name\":\"q.demo\",\"durable\":true,\"messages\":0,\"consumers\":0,\"arguments\":{}}]";
    private final List<HttpServer> servidores = new ArrayList<>();

    private String servidor(int estado, String cuerpo, AtomicInteger llamadas) throws IOException {
        HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        s.createContext("/", ex -> {
            llamadas.incrementAndGet();
            byte[] b = cuerpo.getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(estado, b.length);
            ex.getResponseBody().write(b);
            ex.close();
        });
        s.start();
        servidores.add(s);
        return "http://127.0.0.1:" + s.getAddress().getPort();
    }

    private static String puertoCerrado() throws IOException {
        try (ServerSocket ss = new ServerSocket(0)) {
            return "http://127.0.0.1:" + ss.getLocalPort();
        }
    }

    private ApiAdministracionRabbitClient cliente(String urls) {
        return new ApiAdministracionRabbitClient(RestClient.builder(), urls, "guest", "guest");
    }

    @AfterEach
    void detener() { servidores.forEach(s -> s.stop(0)); }

    @Test
    void conmutaAlSiguienteNodoSiElPrimeroNoConecta() throws IOException {
        AtomicInteger llamadas = new AtomicInteger();
        String vivo = servidor(200, COLAS, llamadas);
        List<ColaResumen> colas = cliente(puertoCerrado() + "," + vivo).listarColas();
        assertEquals(1, colas.size());
        assertEquals("q.demo", colas.get(0).nombre());
        assertEquals(1, llamadas.get());
    }

    @Test
    void noConmutaAnteRespuestaHttpDeUnNodoVivo() throws IOException {
        AtomicInteger primero = new AtomicInteger();
        AtomicInteger segundo = new AtomicInteger();
        String falla = servidor(500, "{}", primero);
        String sano = servidor(200, COLAS, segundo);
        assertThrows(BrokerNoDisponibleException.class, () -> cliente(falla + "," + sano).listarColas());
        assertEquals(1, primero.get());
        assertEquals(0, segundo.get());
    }

    @Test
    void todosLosNodosCaidosLanzaBrokerNoDisponible() throws IOException {
        String a = puertoCerrado();
        String b = puertoCerrado();
        assertThrows(BrokerNoDisponibleException.class, () -> cliente(a + "," + b).listarColas());
    }

    @Test
    void listaDeUrlsInvalidaImpideConstruir() {
        assertThrows(IllegalArgumentException.class, () -> cliente(" , "));
        assertThrows(IllegalArgumentException.class, () -> cliente("rabbitmq1:15672"));
    }
}
