import com.fasterxml.jackson.databind.JsonNode;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.Scanner;
import java.util.Set;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

public final class Server {
    private static final AtomicInteger CONNECTIONS = new AtomicInteger();
    private static final Set<String> ENVELOPE = Set.of("v", "id", "op", "data");

    static void serve(Socket socket, Booking app, boolean traced) {
        int conn = CONNECTIONS.incrementAndGet();
        Booking.Session session = new Booking.Session();
        int last = 0;
        try (socket) {
            for (JsonNode request; (request = Wire.read(socket, conn, traced)) != null;) {
                if (!request.isObject() || !Wire.integer(request.path("id"), 1, Integer.MAX_VALUE))
                    throw new IOException("unusable id");
                int id = request.path("id").intValue();
                JsonNode version = request.path("v");
                String op = request.path("op").isTextual() &&
                        request.path("op").textValue().matches("[A-Z_]{1,32}") ? request.path("op").textValue() : "?";
                System.err.printf("RX conn=%d id=%d op=%s%n", conn, id, op);
                boolean badVersion = version.isIntegralNumber() && !version.asText().equals("1");
                Booking.Result r;
                if (badVersion) r = Booking.error("UNSUPPORTED_VERSION");
                else if (!Wire.exactFields(request, ENVELOPE) || !version.isIntegralNumber()
                        || !request.path("op").isTextual() || !request.path("data").isObject() || id <= last)
                    r = Booking.error("BAD_REQUEST");
                else r = app.call(session, request.path("op").textValue(), request.path("data"));
                last = Math.max(last, id);
                Wire.reply(socket, conn, traced, id, r.code(), r.data());
                System.err.printf("TX conn=%d id=%d code=%s%n", conn, id, r.code());
                if (badVersion) break;
            }
        } catch (IOException e) {
            System.err.printf("CLOSE conn=%d reason=%s%n", conn, e.getClass().getSimpleName());
        }
    }

    public static void main(String[] args) throws Exception {
        String host = args.length > 0 ? args[0] : "127.0.0.1";
        int port = args.length > 1 ? Integer.parseInt(args[1]) : 5050;
        boolean traced = args.length > 2 && args[2].equals("--trace");
        String jdbcUrl = System.getenv("ATB_DB_URL");
        String seed = System.getenv("ATB_DB_SEED");
        if (jdbcUrl == null) throw new IllegalArgumentException("ATB_DB_URL is required.");
        try (Store store = new Store(jdbcUrl, System.getenv("ATB_DB_USER"), System.getenv("ATB_DB_PASSWORD"))) {
            Booking app = new Booking(store, seed == null || seed.isBlank() ? null : Path.of(seed));
            try (ServerSocket listener = new ServerSocket(port, 32, InetAddress.getByName(host))) {
                System.out.println("PORT " + listener.getLocalPort());
                System.out.println("Database: PostgreSQL");
                if (traced) System.out.println("RAW TRACE ENABLED. Use classroom data and demo passwords.");
                System.out.println("Seed route HAN to SGN on 2030-01-15, return 2030-01-20");
                System.out.println("Server console: flights | delay ID MINUTES | schedule ID MINUTES | cancel ID");
                Thread operator = new Thread(() -> {
                    Scanner lines = new Scanner(System.in);
                    while (lines.hasNextLine()) System.err.println(app.operator(lines.nextLine()));
                }, "operator");
                operator.setDaemon(true);
                operator.start();
                ExecutorService workers = new ThreadPoolExecutor(16, 16, 0L,
                        TimeUnit.MILLISECONDS, new SynchronousQueue<>());
                try {
                    for (;;) {
                        Socket socket = listener.accept();
                        try { workers.execute(() -> serve(socket, app, traced)); }
                        catch (RejectedExecutionException full) { socket.close(); }
                    }
                } finally {
                    workers.shutdownNow();
                }
            }
        }
    }
}
