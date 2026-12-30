import com.fasterxml.jackson.core.*;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import java.io.*;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.util.HexFormat;
import java.util.Set;

final class Wire {
    static final int LIMIT = 65_536;
    static final ObjectMapper JSON = new ObjectMapper(JsonFactory.builder()
            .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(32).build())
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build())
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    static ObjectNode object() { return JSON.createObjectNode(); }
    private static final HexFormat HEX = HexFormat.ofDelimiter(" ").withUpperCase();

    // The same arrays go to the trace and to the socket/parser.
    static void trace(String direction, int conn, byte[] header, int headerCount, byte[] body, int bodyCount) {
        PrintStream out = System.err;
        synchronized (out) {
            out.printf("ATB %s conn=%d header=%s bytes=%d\n", direction, conn,
                    HEX.formatHex(header, 0, headerCount), bodyCount);
            out.write(body, 0, bodyCount);
            out.print("\nEND ATB\n");
            out.flush();
        }
    }

    static JsonNode read(Socket socket, int conn, boolean traced) throws IOException {
        InputStream in = socket.getInputStream();
        socket.setSoTimeout(120_000);
        int first = in.read();
        if (first < 0) return null;
        long deadline = System.nanoTime() + 10_000_000_000L;
        byte[] header = new byte[4];
        header[0] = (byte) first;
        exact(socket, in, header, 1, deadline, conn, traced, null);
        long length = Integer.toUnsignedLong(ByteBuffer.wrap(header).getInt());
        if (length < 1 || length > LIMIT) {
            if (traced) trace("RX_PARTIAL", conn, header, 4, new byte[0], 0);
            throw new IOException("frame length");
        }
        byte[] bytes = new byte[(int) length];
        exact(socket, in, bytes, 0, deadline, conn, traced, header);
        if (traced) trace("RX", conn, header, 4, bytes, bytes.length);
        String text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString();
        if (text.startsWith("\uFEFF") || text.isBlank()) throw new IOException("invalid body");
        return JSON.readTree(text);
    }
    private static void exact(Socket socket, InputStream in, byte[] bytes, int i, long deadline,
                              int conn, boolean traced, byte[] header) throws IOException {
        try {
            while (i < bytes.length) {
                long ns = deadline - System.nanoTime();
                if (ns <= 0) throw new java.net.SocketTimeoutException("frame deadline");
                socket.setSoTimeout((int) (ns / 1_000_000L) + 1);
                int n = in.read(bytes, i, bytes.length - i);
                if (n < 0) throw new EOFException("incomplete frame");
                i += n;
            }
        } catch (IOException e) {
            if (traced && header == null) trace("RX_PARTIAL", conn, bytes, i, new byte[0], 0);
            if (traced && header != null) trace("RX_PARTIAL", conn, header, 4, bytes, i);
            throw e;
        }
    }
    static void reply(Socket socket, int conn, boolean traced, int id, String code, JsonNode data) throws IOException {
        ObjectNode reply = object().put("v", 1).put("id", id).put("ok", code.equals("OK")).put("code", code);
        reply.set("data", data);
        byte[] body = JSON.writeValueAsBytes(reply);
        if (body.length > LIMIT) throw new IOException("oversize reply");
        byte[] header = ByteBuffer.allocate(4).putInt(body.length).array();
        OutputStream out = socket.getOutputStream();
        if (traced) trace("TX", conn, header, 4, body, body.length);
        out.write(header);
        out.write(body);
        out.flush();
    }
    static boolean exactFields(JsonNode node, Set<String> keys) {
        return node.isObject() && node.size() == keys.size() && keys.stream().allMatch(node::has);
    }
    static boolean integer(JsonNode n, int min, int max) {
        return n.isIntegralNumber() && n.canConvertToInt() && n.intValue() >= min && n.intValue() <= max;
    }
}
