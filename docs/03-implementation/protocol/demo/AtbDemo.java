import com.fasterxml.jackson.core.*;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.time.Instant;
import java.util.*;

public final class AtbDemo {
    private static final ObjectMapper JSON = new ObjectMapper(JsonFactory.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build())
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    private static final Map<String, Set<String>> FIELDS = Map.of(
            "LOGIN", Set.of("username", "password"),
            "HOLD", Set.of("offerId", "passengers", "key"),
            "PAY", Set.of("bookingId", "method", "scenario", "key"));
    private record Result(String code, ObjectNode data) {}
    private record Stored(JsonNode data, Result result) {}
    private final Map<String, Stored> results = new HashMap<>();
    private Instant deadline;
    private boolean paid;

    static JsonNode readFrame(DataInputStream in) throws IOException {
        int first = in.read();
        if (first == -1) return null;
        long length = ((long)first << 24) | (in.readUnsignedByte() << 16)
                | (in.readUnsignedByte() << 8) | in.readUnsignedByte();
        if (length < 1 || length > 65536) throw new IOException("length");
        byte[] body = new byte[(int)length];
        in.readFully(body);
        String text = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(body)).toString();
        if (text.startsWith("\uFEFF")) throw new IOException("BOM");
        return JSON.readTree(text);
    }

    static boolean fields(JsonNode node, Set<String> names) {
        return node.isObject() && node.size() == names.size() && names.stream().allMatch(node::has);
    }

    static boolean positiveInt(JsonNode n) {
        return n.isIntegralNumber() && n.canConvertToInt() && n.intValue() > 0;
    }

    static boolean textIn(JsonNode n, String pattern) {
        return n.isTextual() && n.textValue().matches(pattern);
    }

    static boolean textLength(JsonNode n, int min, int max) {
        if (!n.isTextual()) return false;
        String s = n.textValue();
        int size = s.codePointCount(0, s.length());
        return size >= min && size <= max && s.indexOf(0) < 0
                && StandardCharsets.UTF_8.newEncoder().canEncode(s);
    }

    static boolean valid(String op, JsonNode data) {
        if (!fields(data, FIELDS.get(op))) return false;
        if (op.equals("LOGIN")) {
            return textIn(data.path("username"), "[a-z0-9_]{3,32}")
                    && textLength(data.path("password"), 12, 128);
        }
        if (!textIn(data.path("key"), "[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")) return false;
        if (op.equals("PAY")) {
            return positiveInt(data.path("bookingId")) && textIn(data.path("method"), "MOCK_CARD|MOCK_WALLET")
                    && textIn(data.path("scenario"), "APPROVE|DECLINE");
        }
        JsonNode list = data.path("passengers");
        return textLength(data.path("offerId"), 1, 64) && list.isArray()
                && list.size() == 1 && fields(list.get(0), Set.of("fullName"))
                && textLength(list.get(0).path("fullName"), 1, 80);
    }

    static Result error(String code) { return new Result(code, JSON.createObjectNode()); }
    static Result ok(ObjectNode data) { return new Result("OK", data); }

    Result write(String op, JsonNode data) {
        // A single fixture account and a single-threaded server.
        String slot = op + ":" + data.path("key").textValue();
        Stored prior = results.get(slot);
        if (prior != null) return prior.data().equals(data) ? prior.result() : error("KEY_REUSE");
        Result r;
        if (op.equals("HOLD")) {
            if (!data.path("offerId").textValue().equals("O-17")) return error("STALE_OFFER");
            if (deadline != null) return error("SOLD_OUT");
            deadline = Instant.now().plusSeconds(300);
            r = ok(JSON.createObjectNode().put("bookingId", 42).put("totalVnd", 1350000)
                    .put("expiresAt", deadline.toString()).put("status", "HELD"));
        } else {
            if (data.path("bookingId").intValue() != 42 || deadline == null) return error("NOT_FOUND");
            if (paid) return error("STATE_CONFLICT");
            if (!Instant.now().isBefore(deadline)) return error("HOLD_EXPIRED");
            if (data.path("scenario").textValue().equals("DECLINE")) {
                r = error("PAYMENT_DECLINED");
            } else {
                paid = true;
                ObjectNode result = JSON.createObjectNode().put("bookingId", 42).put("status", "CONFIRMED");
                result.putArray("ticketCodes").add("T-8K2F");
                r = ok(result);
            }
        }
        results.put(slot, new Stored(data, r));
        return r;
    }

    static void reply(DataOutputStream out, int id, Result r) throws IOException {
        ObjectNode root = JSON.createObjectNode().put("v", 1).put("id", id)
                .put("ok", r.code().equals("OK")).put("code", r.code());
        root.set("data", r.data());
        byte[] body = JSON.writeValueAsBytes(root);
        out.writeInt(body.length);
        out.write(body);
        out.flush();
        System.err.printf("TX id=%d code=%s bytes=%d%n", id, r.code(), body.length);
    }

    void serve(Socket socket, boolean dropReply) throws IOException {
        socket.setSoTimeout(5000);
        DataInputStream in = new DataInputStream(socket.getInputStream());
        DataOutputStream out = new DataOutputStream(socket.getOutputStream());
        boolean signedIn = false;
        int lastId = 0;
        for (JsonNode msg; (msg = readFrame(in)) != null;) {
            if (!msg.isObject() || !positiveInt(msg.path("id"))) throw new IOException("id");
            int id = msg.path("id").intValue();
            JsonNode version = msg.path("v");
            System.err.printf("RX id=%d%n", id);
            if (version.isIntegralNumber() && !version.asText().equals("1")) {
                reply(out, id, error("UNSUPPORTED_VERSION"));
                return;
            }
            boolean increasing = id > lastId;
            lastId = Math.max(lastId, id);
            if (!fields(msg, Set.of("v", "id", "op", "data")) || !version.isIntegralNumber()
                    || !msg.path("op").isTextual() || !msg.path("data").isObject() || !increasing) {
                reply(out, id, error("BAD_REQUEST"));
                continue;
            }
            String op = msg.path("op").textValue();
            JsonNode data = msg.path("data");
            Result r;
            if (!FIELDS.containsKey(op)) r = error("UNKNOWN_OP");
            else if (!valid(op, data)) r = error("BAD_REQUEST");
            else if (op.equals("LOGIN")) {
                if (signedIn) r = error("STATE_CONFLICT");
                else if (data.path("username").textValue().equals("demo_user")
                        && data.path("password").textValue().equals("Demo-Only-1234")) {
                    signedIn = true;
                    r = ok(JSON.createObjectNode().put("accountId", 21));
                } else r = error("INVALID_CREDENTIALS");
            } else if (!signedIn) r = error("AUTH_REQUIRED");
            else {
                boolean alreadyPaid = paid;
                r = write(op, data);
                if (dropReply && !alreadyPaid && paid) return;
            }
            reply(out, id, r);
        }
    }

    public static void main(String[] args) throws IOException {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 5050;
        boolean drop = args.length > 1 && args[1].equals("--drop-first-pay-reply");
        AtbDemo demo = new AtbDemo();
        try (ServerSocket server = new ServerSocket(port, 8, InetAddress.getLoopbackAddress())) {
            System.out.println("PORT " + server.getLocalPort());
            for (;;) {
                try (Socket socket = server.accept()) { demo.serve(socket, drop); }
                catch (IOException e) { System.err.println("Close: " + e.getClass().getSimpleName()); }
            }
        }
    }
}
