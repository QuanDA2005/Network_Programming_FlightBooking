import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;

final class Atb implements AutoCloseable {
    static final ObjectMapper JSON=new ObjectMapper();
    static ObjectNode fields(Object... args){
        ObjectNode d=JSON.createObjectNode();
        for(int i=0;i<args.length;i+=2) d.set((String)args[i],JSON.valueToTree(args[i+1]));
        return d;
    }
    final Path dir;
    volatile Process process;
    java.util.function.Consumer<JsonNode> onAlert = e->{};
    private void listen(Process source){
        Thread reader=new Thread(()->{
            try(var input=source.errorReader(UTF_8)){
                for(String line;(line=input.readLine())!=null;){
                    if(!line.startsWith("PUSH ")){System.err.println(line);continue;}
                    JsonNode event=JSON.readTree(line.substring(5));
                    javafx.application.Platform.runLater(()->{if(process==source)onAlert.accept(event);});
                }
            }catch(IOException ignored){}
        },"flight-alerts");
        reader.setDaemon(true);reader.start();
    }
    BufferedReader input;
    BufferedWriter output;
    Atb(Path dir){this.dir=dir;}
    void connect(String host,int port) throws IOException {
        close();
        Files.createDirectories(dir);
        process=new ProcessBuilder(Path.of("build","atb-client.exe").toAbsolutePath().toString(),
                host,String.valueOf(port),"--gui").directory(dir.toFile()).start();
        listen(process);
        input=process.inputReader(UTF_8);
        output=process.outputWriter(UTF_8);
        if(!"READY".equals(input.readLine())) throw new IOException("Cannot connect. Check the server IP and port.");
    }
    JsonNode call(String op,ObjectNode d) throws IOException {
        if(process==null || !process.isAlive()) throw new IOException("Connect to the server first.");
        output.write(JSON.writeValueAsString(fields("op",op,"data",d)));
        output.newLine();
        output.flush();
        String line=input.readLine();
        if(line==null) throw new IOException("Disconnected. Reconnect and sign in.");
        JsonNode reply=JSON.readTree(line);
        if(reply.has("local")) throw new IOException(reply.get("local").asText());
        if(!reply.path("ok").asBoolean()){
            String code=reply.path("code").asText();
            throw new IOException(code+"   "+switch(code){
                case "AUTH_REQUIRED" -> "Sign in first.";
                case "INVALID_CREDENTIALS" -> "Check your username and password.";
                case "USER_EXISTS" -> "That username is taken.";
                case "STATE_CONFLICT" -> "Check your login, booking status and departure time.";
                case "BAD_REQUEST" -> "Check dates, passenger details and account fields.";
                case "HOLD_EXPIRED","STALE_OFFER","FLIGHT_UNAVAILABLE","SOLD_OUT" -> "Search again for available flights.";
                case "INSUFFICIENT_FUNDS" -> "Insufficient wallet funds. Choose Card or a cheaper flight.";
                case "PAYMENT_DECLINED" -> "No charge. Try another payment method.";
                case "PRICE_CHANGED" -> "Refresh My bookings and check the new fare.";
                case "BUSY" -> "Wait and retry the pending write.";
                case "NOT_FOUND" -> "Check your ticket code and account.";
                default -> "Check your bookings and the protocol log.";
            });
        }
        return reply.get("data");
    }
    ArrayNode list(String op,ObjectNode d) throws IOException {
        String field=switch(op) {
            case "SEARCH" -> "offers";
            case "LIST_BOOKINGS" -> "bookings";
            case "GET_INBOX" -> "items";
            default -> throw new IOException("Unknown list command");
        };
        return (ArrayNode)call(op,d).get(field);
    }
    public void close(){
        if(process!=null) {
            try { output.close(); } catch(Exception ignored){}
            process.destroy(); process=null;
        }
    }
}
