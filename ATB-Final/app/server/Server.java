import com.fasterxml.jackson.databind.JsonNode;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.util.Scanner;
import java.util.Set;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

public final class Server {
    // Negative seconds simulate loss of the reply after a successful commit.
    private static final AtomicInteger nextPay=new AtomicInteger();
    private static void configureDelay(String text) {
        if(text.equals("delaypay 0")) { nextPay.set(0); System.out.println("Payment delay off.");return; }
        if(!text.matches("delaypay once ([1-9]|10)( drop)?")){
            System.out.println("Use delaypay once 1..10 [drop] or delaypay 0");return;
        }
        nextPay.set(Integer.parseInt(text.split(" ")[2])*(text.endsWith(" drop")?-1:1));
        System.out.println("Next successful PAY only: "+text);
    }
    private static final AtomicInteger CONNECTIONS = new AtomicInteger();
    private static final Set<String> ENVELOPE = Set.of("v", "id", "op", "data");

    // Per-session writer lock keeps replies and asynchronous frames intact.
    // The database lock is never held during a network write.
    private static final Set<Peer> live=ConcurrentHashMap.newKeySet();
    static final class Peer {
        final Socket socket;
        final int conn;
        final boolean trace;
        volatile int owner;
        final ExecutorService sender;
        Peer(Socket s,int id,boolean t){
            socket=s;conn=id;trace=t;
            sender=new ThreadPoolExecutor(1,1,0,TimeUnit.SECONDS,new ArrayBlockingQueue<>(64),
                    r->{Thread x=new Thread(r,"push-"+id);x.setDaemon(true);return x;});
        }
        void enqueue(JsonNode event){
            int account=event.path("owner").asInt();
            if(owner!=account || account==0)return;
            try {
                sender.execute(()->{
                    synchronized(socket){
                        if(owner!=account || socket.isClosed())return;
                        var payload=Wire.object().put("v",1).put("event",event.path("type").asText())
                            .put("eventId",event.path("id").asInt()).put("createdAt",event.path("createdAt").asText());
                        payload.set("data",event.path("data"));
                        try{
                            Wire.send(socket,conn,trace,payload);
                            System.err.printf("PUSH conn=%d event=%s eventId=%d%n",conn,payload.get("event").asText(),payload.get("eventId").asInt());
                        }catch(IOException ex){close();}
                    }
                });
            }catch(RejectedExecutionException overflow){close();}
        }
        void close(){
            live.remove(this);owner=0;sender.shutdownNow();
            try{socket.close();}catch(IOException ignored){}
        }
    }

    static void serve(Socket socket, Booking app, boolean traced) {
        int conn = CONNECTIONS.incrementAndGet();
        Booking.Session session = new Booking.Session();
        Peer peer=new Peer(socket,conn,traced);
        live.add(peer);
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
                synchronized(socket){
                Booking.Result r;
                if (badVersion) r = Booking.error("UNSUPPORTED_VERSION");
                else if (!Wire.exactFields(request, ENVELOPE) || !version.isIntegralNumber()
                        || !request.path("op").isTextual() || !request.path("data").isObject() || id <= last)
                    r = Booking.error("BAD_REQUEST");
                else r = app.call(session, request.path("op").textValue(), request.path("data"));
                last = Math.max(last, id);
                if(r.code().equals("OK")){
                    if(op.equals("LOGIN") && request.path("data").path("push").asBoolean())peer.owner=session.account;
                    if(op.equals("LOGOUT"))peer.owner=0;
                }
                if (r.code().equals("OK") && (op.equals("SEARCH") || op.equals("LIST_BOOKINGS") || op.equals("GET_INBOX"))) {
                    var response=Wire.envelope(id,r.code(),r.data());
                    if (Wire.JSON.writeValueAsBytes(response).length > Wire.LIMIT)
                        r=Booking.error("RESULT_TOO_LARGE");
                }
                if(op.equals("PAY") && r.code().equals("OK")){
                    int wait=nextPay.getAndSet(0);
                    if(wait!=0){
                        System.out.println("PAY saved. Waiting "+Math.abs(wait)+"s before "+(wait<0?"disconnect":"reply"));
                        try { Thread.sleep(Math.abs(wait)*1000L); }
                        catch(InterruptedException e){Thread.currentThread().interrupt();return;}
                        if(wait<0)return;
                    }
                }
                Wire.reply(socket, conn, traced, id, r.code(), r.data());
                System.err.printf("TX conn=%d id=%d code=%s%n", conn, id, r.code());
                if (badVersion) break;
                }
            }
        } catch (IOException e) {
            System.err.printf("CLOSE conn=%d reason=%s%n", conn, e.getClass().getSimpleName());
        } finally { peer.close(); }
    }

    public static void main(String[] args) throws Exception {
        String host = args.length > 0 ? args[0] : "127.0.0.1";
        int port = args.length > 1 ? Integer.parseInt(args[1]) : 5050;
        boolean traced = args.length > 2 && args[2].equals("--trace");
        if (args.length>3 && traced) {
            Wire.traceStream=new PrintStream(new FileOutputStream(args[3],true),true,"UTF-8");
            System.out.println("Server frames -> "+args[3]);
        }
        String jdbcUrl = System.getenv("ATB_DB_URL");
        String seed = System.getenv("ATB_DB_SEED");
        if (jdbcUrl == null) throw new IllegalArgumentException("ATB_DB_URL is required.");
        try (Store store = new Store(jdbcUrl, System.getenv("ATB_DB_USER"), System.getenv("ATB_DB_PASSWORD"))) {
            Booking app = new Booking(store, seed == null || seed.isBlank() ? null : Path.of(seed));
            app.publish=event->live.forEach(peer->peer.enqueue(event));
            try (ServerSocket listener = new ServerSocket(port, 32, InetAddress.getByName(host))) {
                System.out.println("PORT " + listener.getLocalPort());
                System.out.println("Database: PostgreSQL");
                if (traced) System.out.println("RAW TRACE ENABLED. Use classroom data and demo passwords.");
                System.out.println("Seed route HAN to SGN on 2030-01-15, return 2030-01-20");
                if (seed != null && !seed.isBlank())
                    System.out.println("One-seat demo: HAN -> SGN, ECONOMY, 2030-01-30 IDs 601-612 or 2030-01-19 IDs 501-503.");
                if (traced && Boolean.getBoolean("atb.consoleTrace"))
                    System.out.println("Original TX/RX below. For a table, open ATB.cmd again on this PC and select 4.");
                System.out.println("Server console: flights | delay ID MINUTES | schedule ID YYYY-MM-DD HH:mm | cancel ID | delaypay once 10 [drop] | delaypay 0 | pretty on/off | quit");
                Thread operator = new Thread(() -> {
                    Scanner lines = new Scanner(System.in);
                    while (lines.hasNextLine()) {
                        String line=lines.nextLine().trim();
                        if(line.startsWith("delaypay")){configureDelay(line);continue;}
                        if (line.trim().equals("quit")) { System.exit(0); }
                        if(line.trim().equalsIgnoreCase("pretty on") || line.trim().equalsIgnoreCase("pretty off")){
                            Wire.pretty=line.trim().equalsIgnoreCase("pretty on");
                            System.out.println("Formatted JSON "+(Wire.pretty?"on":"off")+". Original trace unchanged.");
                            continue;
                        }
                        System.err.println(app.operator(line));
                    }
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
