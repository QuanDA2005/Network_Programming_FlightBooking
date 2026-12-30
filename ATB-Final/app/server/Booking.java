import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.*;
import java.sql.SQLException;
import java.time.*;
import java.util.*;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

final class Booking {
    java.util.function.Consumer<JsonNode> publish = event -> {};
    private static final ZoneId VIETNAM = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Map<String,String> REQUIRED = Map.ofEntries(
            Map.entry("REGISTER", "username password"), Map.entry("LOGIN", "username password"),
            Map.entry("LOGOUT", ""), Map.entry("SEARCH", "from to departDate pax cabin sort"),
            Map.entry("HOLD", "offerId passengers key"),
            Map.entry("PAY", "bookingId method scenario key"), Map.entry("LIST_BOOKINGS", ""),
            Map.entry("GET_TICKET", "code"), Map.entry("CHANGE", "bookingId offerId key"),
            Map.entry("CANCEL", "bookingId key"), Map.entry("GET_INBOX", ""));
    private static final Set<String> GUEST_OK = Set.of("REGISTER","LOGIN","SEARCH");
    private static final Set<String> WRITES = Set.of("HOLD","PAY","CHANGE","CANCEL");
    record Result(String code, ObjectNode data) {}
    record Offer(int[] legs, String cabin, int pax, int total, Instant until, List<String> departures) {}
    private Offer quote(int[] ids,String cabin,int pax,Instant until) {
        return new Offer(ids,cabin,pax,price(ids,cabin,pax),until,departures(ids));
    }
    private List<String> departures(int[] legs) {
        return Arrays.stream(legs).mapToObj(id -> str(flight(state,id),"departAt")).toList();
    }
    static final class Session {
        int account;
        final Map<String,Offer> offers = new LinkedHashMap<>();
    }

    @FunctionalInterface
    interface PasswordHasher {
        byte[] hash(String password,byte[] salt) throws GeneralSecurityException;
    }
    private final PasswordHasher hasher;
    private final Store store;
    private ObjectNode state;
    Booking(Store store, Path seedFile) throws Exception {
        this(store,seedFile,Booking::password);
    }
    Booking(Store store, Path seedFile, PasswordHasher hasher) throws Exception {
        this.hasher=Objects.requireNonNull(hasher);
        this.store = store;
        state = store.load();
        if (state != null) {
            // Upgrade existing lab snapshots once per missing demo flight.
            if (seedFile != null) {
                ArrayNode flights = (ArrayNode) state.get("flights");
                boolean changed = false;
                for (JsonNode row : Wire.JSON.readTree(Files.readString(seedFile)).path("flights")) {
                    int id = num(row,"flightId");
                    if (((id >= 501 && id <= 503) || (id >= 601 && id <= 612)) && !flights.findValues("flightId").contains(row.get("flightId"))) {
                        flights.add(row.deepCopy());
                        changed = true;
                    }
                }
                if (changed) store.save(state);
            }
            return;
        }
        if (seedFile != null) {
            state = (ObjectNode) Wire.JSON.readTree(Files.readString(seedFile));
            store.save(state);
            return;
        }
        state = Wire.object().put("accountSeq",0).put("bookingSeq",0).put("eventSeq",0);
        state.putObject("accounts"); state.putObject("bookings"); state.putObject("replays");
        state.putArray("inbox");
        ArrayNode flights = state.putArray("flights");
        seed(flights,101,"VN","VN217","HAN","SGN","2030-01-15T02:00:00Z",1350000,1);
        seed(flights,102,"VJ","VJ125","HAN","SGN","2030-01-15T03:00:00Z",1350000,6);
        seed(flights,103,"QH","QH211","HAN","SGN","2030-01-15T05:00:00Z",1550000,6);
        seed(flights,201,"VN","VN216","SGN","HAN","2030-01-20T02:00:00Z",1300000,6);
        seed(flights,202,"VJ","VJ124","SGN","HAN","2030-01-20T04:00:00Z",1300000,6);
        store.save(state);
    }

    static void seed(ArrayNode fs,int id,String airline,String number,String from,String to,String depart,int price,int seats) {
        fs.addObject().put("flightId",id).put("airline",airline).put("flightNumber",number)
                .put("from",from).put("to",to).put("departAt",depart)
                .put("arriveAt",Instant.parse(depart).plusSeconds(7800).toString())
                .put("flightStatus","SCHEDULED").put("fare",price).put("economy",seats).put("business",2);
    }
    static Result error(String code) { return new Result(code, Wire.object()); }
    static Result ok(ObjectNode data) { return new Result("OK",data); }
    static String str(JsonNode n,String key) { return n.path(key).asText(); }
    static int num(JsonNode n,String key) { return n.path(key).asInt(); }
    static boolean matches(JsonNode n,String rx) { return n.isTextual() && n.textValue().matches(rx); }
    static boolean text(JsonNode n,int min,int max) {
        if (!n.isTextual()) return false;
        String s=n.textValue();
        int size=s.codePointCount(0,s.length());
        return size>=min && size<=max && s.indexOf(0)<0 && StandardCharsets.UTF_8.newEncoder().canEncode(s);
    }
    static LocalDate date(JsonNode n) {
        if (!matches(n,"[0-9]{4}-[0-9]{2}-[0-9]{2}")) return null;
        try { return LocalDate.parse(n.textValue()); }
        catch (DateTimeException ex) { return null; }
    }
    static boolean valid(String op,JsonNode d) {
        Set<String> fields=new HashSet<>();
        String req=REQUIRED.get(op);
        if (!req.isEmpty()) fields.addAll(List.of(req.split(" ")));
        if (op.equals("REGISTER") && d.has("email")) fields.add("email");
        if (op.equals("PAY") && d.has("offerId")) {
            fields.add("offerId");
            fields.add("deltaVnd");
            if(d.has("passengers")) fields.add("passengers");
        }
        if (op.equals("CHANGE")) {
            if(d.has("passengers")) fields.add("passengers");
            if(d.has("deltaVnd")) fields.add("deltaVnd");
        }
        if (op.equals("LOGIN") && d.has("push")) fields.add("push");
        if (op.equals("SEARCH") && d.has("returnDate")) fields.add("returnDate");
        if (!Wire.exactFields(d,fields)) return false;
        for (String f:fields) {
            JsonNode n=d.get(f);
            boolean valid=switch(f) {
                case "username" -> matches(n,"[a-z0-9_]{3,32}");
                case "email" -> text(n,6,254) && !n.asText().contains("..") &&
                    matches(n,"[A-Za-z0-9_%+-][A-Za-z0-9._%+-]{0,63}(?<![.])@[A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?(?:[.][A-Za-z0-9](?:[A-Za-z0-9-]{0,61}[A-Za-z0-9])?)*[.][A-Za-z]{2,63}");
                case "push" -> n.isBoolean();
                case "password" -> text(n,12,128);
                case "from","to" -> matches(n,"[A-Z]{3}");
                case "departDate","returnDate" -> date(n)!=null;
                case "pax" -> Wire.integer(n,1,6);
                case "cabin" -> matches(n,"ECONOMY|BUSINESS");
                case "sort" -> matches(n,"PRICE|DEPARTURE");
                case "offerId","code" -> text(n,1,64);
                case "key" -> matches(n,"(?i)[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}");
                case "bookingId" -> Wire.integer(n,1,Integer.MAX_VALUE);
                case "method" -> matches(n,"MOCK_CARD|MOCK_WALLET");
                case "scenario" -> matches(n,"APPROVE|DECLINE");
                case "deltaVnd" -> Wire.integer(n,Integer.MIN_VALUE,Integer.MAX_VALUE);
                case "passengers" -> passengers(n);
                default -> false;
            };
            if (!valid) return false;
        }
        return !op.equals("SEARCH") || (!str(d,"from").equals(str(d,"to")) &&
                (!d.has("returnDate") || !date(d.get("returnDate")).isBefore(date(d.get("departDate")))));
    }
    static boolean passengers(JsonNode n) {
        if (!n.isArray() || n.isEmpty() || n.size()>6) return false;
        for (JsonNode p:n) if (!Wire.exactFields(p,Set.of("fullName")) || !text(p.path("fullName"),1,80)
                || str(p,"fullName").isBlank() || str(p,"fullName").chars().anyMatch(Character::isISOControl)) return false;
        return true;
    }

    synchronized Result call(Session s,String op,JsonNode data) throws IOException {
        if (state==null) throw new IOException("database unavailable");
        if (!REQUIRED.containsKey(op)) return error("UNKNOWN_OP");
        if (!valid(op,data)) return error("BAD_REQUEST");
        if (s.account==0 && !GUEST_OK.contains(op)) return error("AUTH_REQUIRED");
        if (s.account!=0 && (op.equals("REGISTER") || op.equals("LOGIN"))) return error("STATE_CONFLICT");
        Instant now=Instant.now();
        try {
            if (WRITES.contains(op)) return write(s,op,data,now);
            return switch(op) {
                case "REGISTER","LOGIN" -> authenticate(s,op,data);
                case "LOGOUT" -> {
                    s.account=0; s.offers.clear();
                    yield ok(Wire.object());
                }
                case "SEARCH" -> search(s,data,now);
                case "LIST_BOOKINGS","GET_INBOX" -> records(s,op,now);
                case "GET_TICKET" -> ticket(s,str(data,"code"));
                default -> error("UNKNOWN_OP");
            };
        } catch (SQLException ex) {
            if (Store.busy(ex)) return error("BUSY");
            // Refresh from disk before continuing. A missing reply lets C retry the same key.
            state=null;
            try { state=store.load(); }
            catch (SQLException fatal) { throw new IOException("database unavailable",fatal); }
            if (state==null) throw new IOException("database state unavailable",ex);
            throw new IOException("database outcome uncertain",ex);
        } catch (GeneralSecurityException ex) {
            return error("INTERNAL_ERROR");
        }
    }
    private void commit(ObjectNode next) throws SQLException {
        store.save(next);
        state=next;
    }
    private static byte[] password(String password,byte[] salt) throws GeneralSecurityException {
        PBEKeySpec spec=new PBEKeySpec(password.toCharArray(),salt,600_000,256);
        try { return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded(); }
        finally { spec.clearPassword(); }
    }
    private Result authenticate(Session s,String op,JsonNode d) throws GeneralSecurityException, SQLException {
        String name=str(d,"username");
        JsonNode row=state.path("accounts").path(name);
        if (op.equals("LOGIN")) {
            byte[] salt=row.isObject()?Base64.getDecoder().decode(str(row,"salt")):new byte[16];
            byte[] hash=hasher.hash(str(d,"password"),salt);
            if (!row.isObject() || !MessageDigest.isEqual(hash,Base64.getDecoder().decode(str(row,"hash"))))
                return error("INVALID_CREDENTIALS");
            s.account=num(row,"accountId");
            return ok(Wire.object().put("accountId",s.account).put("balanceVnd",row.path("balanceVnd").asInt(INITIAL)));
        }
        if (row.isObject()) return error("USER_EXISTS");
        ObjectNode next=state.deepCopy();
        int id=increment(next,"accountSeq");
        byte[] salt=new byte[16];
        RANDOM.nextBytes(salt);
        ObjectNode account=((ObjectNode)next.get("accounts")).putObject(name).put("accountId",id)
                .put("salt",Base64.getEncoder().encodeToString(salt));
        if(d.has("email")) account.put("email",str(d,"email"));
        account.put("balanceVnd",INITIAL);
        account.put("hash",Base64.getEncoder().encodeToString(hasher.hash(str(d,"password"),salt)));
        commit(next);
        return ok(Wire.object().put("accountId",id).put("balanceVnd",INITIAL));
    }
    private static int increment(ObjectNode doc,String key) {
        int id=Math.addExact(num(doc,key),1);
        doc.put(key,id);
        return id;
    }
    private static ObjectNode flight(ObjectNode doc,int id) {
        for (JsonNode f:doc.path("flights")) if (num(f,"flightId")==id) return (ObjectNode) f;
        throw new IllegalStateException("Unknown seeded flight");
    }
    private static boolean usable(JsonNode f,Instant now) {
        return !str(f,"flightStatus").equals("CANCELLED") && Instant.parse(str(f,"departAt")).isAfter(now);
    }
    private static String status(JsonNode b,Instant now) {
        String raw=str(b,"status");
        if (raw.equals("HELD") && !Instant.parse(str(b,"expiresAt")).isAfter(now)) return "EXPIRED";
        return raw;
    }
    private static int[] legs(JsonNode b) {
        int[] result=new int[b.size()];
        for (int i=0;i<result.length;i++) result[i]=b.get(i).asInt();
        return result;
    }
    private static ArrayNode legArray(int[] ids) {
        ArrayNode array=Wire.JSON.createArrayNode(); for (int id:ids) array.add(id);
        return array;
    }
    private static ArrayNode itinerary(ObjectNode doc,int[] ids) {
        ArrayNode array=Wire.JSON.createArrayNode();
        for (int id:ids) {
            ObjectNode seg=flight(doc,id).deepCopy();
            seg.remove(List.of("fare","economy","business"));
            array.add(seg);
        }
        return array;
    }
    private int available(int[] ids,String cabin,int ignore,Instant now) {
        int count=Integer.MAX_VALUE;
        for (int id:ids) {
            int left=num(flight(state,id),cabin.equals("ECONOMY")?"economy":"business");
            for (JsonNode b:state.path("bookings")) {
                if (num(b,"bookingId")==ignore || !str(b,"cabin").equals(cabin)) continue;
                String st=status(b,now);
                if ((st.equals("HELD") || st.equals("CONFIRMED"))
                        && Arrays.stream(legs(b.path("legs"))).anyMatch(f -> f==id)) left-=b.path("passengers").size();
            }
            count=Math.min(count,left);
        }
        return Math.max(0,count);
    }
    private int price(int[] ids,String cabin,int pax) {
        int sum=0;
        for (int id:ids) sum+=num(flight(state,id),"fare")+(cabin.equals("BUSINESS")?800_000:0);
        return sum*pax;
    }
    private List<Integer> matching(String from,String to,String day,Instant now) {
        List<Integer> out=new ArrayList<>();
        for (JsonNode f:state.path("flights")) {
            if (str(f,"from").equals(from) && str(f,"to").equals(to) && usable(f,now)
                    && Instant.parse(str(f,"departAt")).atZone(VIETNAM).toLocalDate().toString().equals(day))
                out.add(num(f,"flightId"));
        }
        return out;
    }
    private Result search(Session s,JsonNode d,Instant now) {
        String from=str(d,"from"),to=str(d,"to"),cabin=str(d,"cabin");
        int pax=num(d,"pax");
        List<Offer> found=new ArrayList<>();
        Instant until=now.plusSeconds(300);
        List<Integer> returns=d.has("returnDate")?matching(to,from,str(d,"returnDate"),now):List.of();
        for (int out:matching(from,to,str(d,"departDate"),now)) {
            if (!d.has("returnDate")) {
                // Include sold-out options so users can compare the published fares.
                int[] ids={out}; found.add(quote(ids,cabin,pax,until));
            } else for (int back:returns) {
                if (!Instant.parse(str(flight(state,back),"departAt")).isAfter(Instant.parse(str(flight(state,out),"arriveAt")))) continue;
                int[] ids={out,back}; found.add(quote(ids,cabin,pax,until));
            }
        }
        Comparator<Offer> order=Comparator.comparing(o -> Instant.parse(str(flight(state,o.legs()[0]),"departAt")));
        if (str(d,"sort").equals("PRICE")) order=Comparator.comparingInt(Offer::total).thenComparing(order);
        found.sort(order);
        s.offers.values().removeIf(o -> !o.until().isAfter(now));
        ObjectNode data=Wire.object();
        ArrayNode list=data.putArray("offers");
        for (Offer o:found) {
            String id=UUID.randomUUID().toString();
            s.offers.put(id,o);
            ObjectNode row=Wire.object().put("offerId",id).put("cabin",o.cabin())
                    .put("totalVnd",o.total()).put("availablePax",available(o.legs(),o.cabin(),0,now));
            row.set("itinerary",itinerary(state,o.legs()));
            list.add(row);
        }
        while(s.offers.size()>Math.max(256,found.size())) s.offers.remove(s.offers.keySet().iterator().next());
        return ok(data);
    }
    private ObjectNode summary(JsonNode b,Instant now) {
        String st=status(b,now);
        ObjectNode row=Wire.object().put("bookingId",num(b,"bookingId")).put("status",st)
                .put("cabin",str(b,"cabin")).put("totalVnd",num(b,"totalVnd"));
        if (st.equals("HELD") || st.equals("EXPIRED")) row.put("expiresAt",str(b,"expiresAt"));
        else row.putNull("expiresAt");
        row.set("ticketCodes",b.path("ticketCodes")); row.set("itinerary",itinerary(state,legs(b.path("legs"))));
        return row;
    }
    private Result records(Session s,String op,Instant now) {
        boolean bookings=op.equals("LIST_BOOKINGS");
        ObjectNode result=Wire.object();
        ArrayNode rows=result.putArray(bookings?"bookings":"items");
        for (JsonNode row:state.path(bookings?"bookings":"inbox")) {
            if (num(row,"owner")!=s.account) continue;
            ObjectNode item;
            if (bookings) item=summary(row,now);
            else {
                item=row.deepCopy();
                item.remove("owner");
                ObjectNode payload=(ObjectNode)item.get("data");
                // Pre-upgrade events only have codes. Mark these as current details.
                if ("TICKET_ISSUED".equals(str(item,"type")) && !payload.has("tickets")) {
                    JsonNode b=state.path("bookings").path(str(payload,"bookingId"));
                    if (num(b,"owner")==s.account) {
                        payload.set("ticketCodes",b.get("ticketCodes"));
                        payload.set("tickets",issuedTickets(b));
                        payload.put("currentDetails",true);
                    }
                }
            }
            rows.add(item);
        }
        return ok(result);
    }
    private ObjectNode ticketDetails(JsonNode b,int i) {
        ObjectNode r=Wire.object().put("code",b.path("ticketCodes").get(i).asText()).put("bookingId",num(b,"bookingId"))
                .put("cabin",str(b,"cabin")).put("status",str(b,"status").equals("CANCELLED")?"VOID":"ACTIVE")
                .put("totalVnd",num(b,"totalVnd")).put("currency","VND").put("issuedAt",str(b,"issuedAt"));
        r.set("itinerary",itinerary(state,legs(b.path("legs"))));
        r.set("passenger",b.path("passengers").get(i));
        if (str(r,"status").equals("ACTIVE") && Arrays.stream(legs(b.path("legs")))
                .anyMatch(fid -> str(flight(state,fid),"flightStatus").equals("CANCELLED")))
            r.put("status","DISRUPTED");
        r.put("fareVnd",num(b,"totalVnd")/b.path("passengers").size());
        return r;
    }
    private ArrayNode issuedTickets(JsonNode b) {
        ArrayNode tickets=Wire.JSON.createArrayNode();
        for(int i=0;i<b.path("ticketCodes").size();i++) tickets.add(ticketDetails(b,i));
        return tickets;
    }
    private Result ticket(Session s,String code) {
        for (JsonNode b:state.path("bookings")) {
            if (num(b,"owner")!=s.account) continue;
            JsonNode retired=b.path("voidTickets").path(code);
            if(retired.isObject())return ok((ObjectNode)retired);
            JsonNode codes=b.path("ticketCodes");
            for(int i=0;i<codes.size();i++) if(codes.get(i).asText().equals(code)) {
                return ok(ticketDetails(b,i));
            }
        }
        return error("NOT_FOUND");
    }
    private static final int INITIAL=20_000_000;
    private static ObjectNode owner(ObjectNode doc,int id){
        for(JsonNode a:doc.path("accounts")) if(num(a,"accountId")==id)return (ObjectNode)a;
        throw new IllegalStateException("Missing account");
    }
    // Track the wallet-funded share per booking. Earlier transactions predate the wallet.
    private Result settle(ObjectNode next,int accountId,String op,JsonNode input,Result result){
        if(!result.code().equals("OK") || op.equals("HOLD"))return result;
        ObjectNode out=result.data();
        ObjectNode account=owner(next,accountId);
        int balance=account.path("balanceVnd").asInt(INITIAL);
        ObjectNode booking=(ObjectNode)next.path("bookings").path(str(input,"bookingId"));
        int share=num(booking,"walletPaidVnd");
        int debit=op.equals("PAY") && "MOCK_WALLET".equals(str(input,"method"))
                ? out.path("chargedVnd").asInt(num(booking,"totalVnd")) : 0;
        if(debit>balance)return error("INSUFFICIENT_FUNDS");
        int refund=Math.min(share,num(out,"refundVnd"));
        balance+=refund-debit;
        booking.put("walletPaidVnd",share+debit-refund);
        account.put("balanceVnd",balance);
        out.put("balanceVnd",balance).put("walletDebitVnd",debit).put("walletRefundVnd",refund);
        return result;
    }
    private Result write(Session s,String op,JsonNode data,Instant now) throws SQLException {
        String lookup=s.account+":"+op+":"+str(data,"key").toLowerCase(Locale.ROOT);
        JsonNode old=state.path("replays").path(lookup);
        if (old.isObject()) return old.path("input").equals(data)
                ? new Result(str(old,"code"),(ObjectNode)old.path("data")) : error("KEY_REUSE");
        ObjectNode next=state.deepCopy();
        Result r=settle(next,s.account,op,data,mutate(next,s,op,data,now));
        if (r.code().equals("OK") || r.code().equals("PAYMENT_DECLINED")) {
            ObjectNode record=((ObjectNode)next.get("replays")).putObject(lookup).put("code",r.code());
            record.set("input",data); record.set("data",r.data());
            commit(next);
        }
        return r;
    }
    private Result mutate(ObjectNode next,Session s,String op,JsonNode d,Instant now) {
        int id=num(d,"bookingId");
        JsonNode found=next.path("bookings").path(Integer.toString(id));
        if (!op.equals("HOLD") && (!found.isObject() || num(found,"owner")!=s.account)) return error("NOT_FOUND");
        ObjectNode b=found.isObject()?(ObjectNode) found:null;
        String st=b==null?"":status(b,now);
        boolean paidExchange=op.equals("PAY") && d.has("offerId");
        if (op.equals("HOLD") || op.equals("CHANGE") || paidExchange) {
            boolean change=!op.equals("HOLD");
            if(change && (!st.equals("CONFIRMED") || !allDeparturesFuture(b,now))) return error("STATE_CONFLICT");
            Offer o=s.offers.get(str(d,"offerId"));
            if (o==null || !o.until().isAfter(now)) return error("STALE_OFFER");
            if (Arrays.stream(o.legs()).anyMatch(id1 -> !usable(flight(state,id1),now))) return error("FLIGHT_UNAVAILABLE");
            if (!o.departures().equals(departures(o.legs()))) return error("STALE_OFFER");
            JsonNode group=change&&!d.has("passengers")?b.path("passengers"):d.path("passengers");
            int pax=group.size();
            if (o.legs().length==2 && !Instant.parse(str(flight(state,o.legs()[1]),"departAt"))
                    .isAfter(Instant.parse(str(flight(state,o.legs()[0]),"arriveAt")))) return error("FLIGHT_UNAVAILABLE");
            if (pax!=o.pax()) return error("BAD_REQUEST");
            if (price(o.legs(),o.cabin(),pax)!=o.total()) return error("PRICE_CHANGED");
            if (available(o.legs(),o.cabin(),id,now)<pax) return error("SOLD_OUT");
            if(change) {
                int previous=num(b,"totalVnd"), delta=o.total()-previous;
                // A legacy request without a confirmed difference can only exchange at par.
                if (delta!=num(d,"deltaVnd")) return error("PRICE_CHANGED");
                // Commit the new trip and its simulated payment together, after revalidation.
                if (delta>0 && !paidExchange) return error("PAYMENT_REQUIRED");
                if (paidExchange) {
                    if (delta<=0) return error("BAD_REQUEST");
                    if ("DECLINE".equals(str(d,"scenario"))) return error("PAYMENT_DECLINED");
                    b.put("method",str(d,"method"));
                }
                boolean reissue=!group.equals(b.path("passengers"));
                if(reissue){
                    ObjectNode archive=b.withObject("/voidTickets");
                    int seq=b.path("ticketSeq").asInt(b.path("ticketCodes").size());
                    for(int i=0;i<b.path("ticketCodes").size();i++){
                        ObjectNode old=ticketDetails(b,i).put("status","VOID");
                        archive.set(str(old,"code"),old);
                    }
                    ArrayNode codes=b.putArray("ticketCodes");
                    for(int i=0;i<pax;i++) codes.add("T-"+id+"-"+(++seq));
                    b.put("ticketSeq",seq).put("issuedAt",now.toString());
                    b.set("passengers",group);
                }
                b.set("legs",legArray(o.legs()));
                b.put("cabin",o.cabin()).put("totalVnd",o.total());
                ObjectNode reply=Wire.object().put("bookingId",id).put("status","CONFIRMED")
                        .put("cabin",o.cabin()).put("previousTotalVnd",previous).put("totalVnd",o.total())
                        .put("deltaVnd",delta).put("chargedVnd",Math.max(0,delta)).put("refundVnd",Math.max(0,-delta));
                reply.set("ticketCodes",b.get("ticketCodes"));
                reply.set("itinerary",itinerary(next,o.legs()));
                if(paidExchange) {
                    reply.set("tickets",issuedTickets(b));
                    reply.put("method",str(d,"method"));
                }
                if(reissue){
                    ObjectNode msg=Wire.object().put("bookingId",id);
                    msg.set("ticketCodes",b.get("ticketCodes"));
                    msg.set("tickets",issuedTickets(b));
                    event(next,s.account,"TICKET_ISSUED",msg,now);
                    int eventId=num(next,"eventSeq");
                    ObjectNode receipt=next.withObject("/receipts").putObject("exchange-"+eventId);
                    receipt.put("eventId",eventId).put("owner",s.account).put("issuedAt",now.toString())
                            .put("reissued",true).put("method",str(b,"method"));
                    for(String field:List.of("bookingId","cabin","totalVnd","ticketCodes","itinerary"))
                        receipt.set(field,reply.get(field));
                    receipt.set("passengers",group);
                }
                return ok(reply);
            }
            int newId=increment(next,"bookingSeq");
            b=((ObjectNode)next.get("bookings")).putObject(Integer.toString(newId))
                    .put("bookingId",newId).put("owner",s.account).put("status","HELD")
                    .put("expiresAt",now.plusSeconds(300).toString()).put("cabin",o.cabin()).put("totalVnd",o.total());
            b.set("heldDepartures",Wire.JSON.valueToTree(o.departures()));
            b.set("passengers",d.get("passengers")); b.set("legs",legArray(o.legs())); b.putArray("ticketCodes");
            return ok(Wire.object().put("bookingId",newId).put("totalVnd",o.total())
                    .put("expiresAt",str(b,"expiresAt")).put("status","HELD"));
        }
        if (op.equals("PAY")) {
            if (st.equals("EXPIRED")) return error("HOLD_EXPIRED");
            if (!st.equals("HELD")) return error("STATE_CONFLICT");
            int[] path=legs(b.path("legs"));
            if (path.length==2 && !Instant.parse(str(flight(state,path[1]),"departAt"))
                    .isAfter(Instant.parse(str(flight(state,path[0]),"arriveAt")))) return error("FLIGHT_UNAVAILABLE");
            if (Arrays.stream(legs(b.path("legs"))).anyMatch(id1 -> !usable(flight(state,id1),now)))
                return error("FLIGHT_UNAVAILABLE");
            if (b.has("heldDepartures") && !b.get("heldDepartures").equals(Wire.JSON.valueToTree(departures(path))))
                return error("FLIGHT_UNAVAILABLE");
            if (str(d,"scenario").equals("DECLINE")) return error("PAYMENT_DECLINED");
            b.put("status","CONFIRMED").put("issuedAt",now.toString()).put("method",str(d,"method"));
            ArrayNode codes=b.putArray("ticketCodes");
            for (int i=1;i<=b.path("passengers").size();i++) codes.add("T-"+id+"-"+i);
            ObjectNode message=Wire.object().put("bookingId",id); message.set("ticketCodes",codes);
            ArrayNode tickets=issuedTickets(b);
            message.set("tickets",tickets);
            event(next,s.account,"TICKET_ISSUED",message,now);
            // Save the receipt and the successful payment in the same database write.
            ObjectNode receipt=next.withObject("/receipts").putObject(Integer.toString(id));
            receipt.put("eventId",num(next,"eventSeq")).put("bookingId",id).put("owner",s.account).put("issuedAt",now.toString())
                    .put("cabin",str(b,"cabin")).put("totalVnd",num(b,"totalVnd")).put("method",str(d,"method"));
            receipt.set("passengers",b.get("passengers"));
            receipt.set("ticketCodes",codes);
            receipt.set("itinerary",itinerary(next,legs(b.get("legs"))));
            ObjectNode reply=Wire.object().put("bookingId",id).put("status","CONFIRMED");
            reply.set("ticketCodes",codes);
            reply.set("tickets",tickets);
            return ok(reply);
        }
        if (!(st.equals("HELD") || st.equals("CONFIRMED")) || !futureOrCancelled(b,now)) return error("STATE_CONFLICT");
        int refund=st.equals("CONFIRMED")?num(b,"totalVnd"):0;
        b.put("status","CANCELLED").put("refundVnd",refund);
        return ok(Wire.object().put("bookingId",id).put("status","CANCELLED").put("refundVnd",refund));
    }
    private boolean allDeparturesFuture(JsonNode b,Instant now) {
        return Arrays.stream(legs(b.path("legs"))).allMatch(id ->
                Instant.parse(str(flight(state,id),"departAt")).isAfter(now));
    }
    private boolean futureOrCancelled(JsonNode b,Instant now) {
        int[] ids=legs(b.path("legs"));
        return Arrays.stream(ids).allMatch(id -> usable(flight(state,id),now)) ||
                Arrays.stream(ids).anyMatch(id -> str(flight(state,id),"flightStatus").equals("CANCELLED"));
    }
    private static void event(ObjectNode doc,int owner,String type,ObjectNode data,Instant now) {
        int id=increment(doc,"eventSeq");
        ((ArrayNode)doc.get("inbox")).addObject().put("id",id).put("owner",owner)
                .put("type",type).put("createdAt",now.toString()).set("data",data);
    }
    synchronized String operator(String line) {
        if (state==null) return "Database unavailable. Restart the server.";
        String[] words=line.trim().split("\\s+");
        if (words[0].equals("flights")) {
            StringBuilder list=new StringBuilder("ID   Flight   Route     Departure (Vietnam)    Free E/B    Status");
            for(JsonNode f:state.path("flights")) {
                int id=num(f,"flightId");
                Instant now=Instant.now();
                list.append(String.format("%n%-4d %-8s %s-%s   %-21s  %d / %d      %s",id,str(f,"flightNumber"),
                        str(f,"from"),str(f,"to"),Instant.parse(str(f,"departAt")).atZone(VIETNAM).toLocalDateTime(),
                        usable(f,now)?available(new int[]{id},"ECONOMY",0,now):0,
                        usable(f,now)?available(new int[]{id},"BUSINESS",0,now):0,str(f,"flightStatus")));
            }
            return list.toString();
        }
        boolean cancel=words[0].equals("cancel"), delay=words[0].equals("delay");
        if (!(cancel || delay || words[0].equals("schedule")) || words.length!=(cancel?2:delay?3:4)) return "Use flights, delay ID MINUTES, schedule ID YYYY-MM-DD HH:mm or cancel ID.";
        try {
            int fid=Integer.parseInt(words[1]), minutes=delay?Integer.parseInt(words[2]):0;
            if (delay && (minutes==0 || Math.abs((long)minutes)>1440 || (delay && minutes<0))) return "Invalid minutes.";
            ObjectNode next=state.deepCopy(), f=flight(next,fid);
            Instant now=Instant.now();
            if(!usable(f,now)) return "Flight already departed or cancelled.";
            ObjectNode data=Wire.object().put("flightId",fid).put("flightNumber",str(f,"flightNumber"));
            String type;
            if (cancel) {
                type="FLIGHT_CANCELLED"; data.put("departAt",str(f,"departAt")); f.put("flightStatus","CANCELLED");
            } else {
                type=delay?"DELAY":"SCHEDULE_CHANGED";
                String depart=str(f,"departAt"),arrive=str(f,"arriveAt");
                Instant start=Instant.parse(depart);
                if(!delay && !(words[2]+"T"+words[3]).matches("[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}"))
                    return "Use schedule ID YYYY-MM-DD HH:mm (Vietnam time)";
                Instant target=delay?start.plusSeconds(minutes*60L):
                    LocalDateTime.parse(words[2]+"T"+words[3]).atZone(VIETNAM).toInstant();
                if(target.equals(start))return "Schedule unchanged.";
                String newDepart=target.toString();
                String newArrive=target.plus(Duration.between(start,Instant.parse(arrive))).toString();
                if (!Instant.parse(newDepart).isAfter(now)) return "New departure must be in the future.";
                data.put("oldDepartAt",depart).put("oldArriveAt",arrive)
                        .put("newDepartAt",newDepart).put("newArriveAt",newArrive);
                f.put("departAt",newDepart).put("arriveAt",newArrive).put("flightStatus",delay?"DELAYED":"RESCHEDULED");
            }
            Set<Integer> owners=new LinkedHashSet<>();
            for (JsonNode b:next.path("bookings"))
                if ((str(b,"status").equals("CONFIRMED") || status(b,now).equals("HELD")) && Arrays.stream(legs(b.path("legs"))).anyMatch(x -> x==fid))
                    owners.add(num(b,"owner"));
            for(int owner:owners) event(next,owner,type,data,now);
            commit(next);
            JsonNode events=next.path("inbox");
            for(int i=events.size()-owners.size();i<events.size();i++) publish.accept(events.get(i));
            return type+" flight="+fid+" accounts="+owners.size();
        } catch (IllegalArgumentException | IllegalStateException | DateTimeException ex) { return "Invalid flight, date, time or minutes."; }
        catch (SQLException ex) {
            state=null;
            try { state=store.load(); if(state==null) throw new IOException("Missing state"); }
            catch (IOException | SQLException fatal) { throw new IllegalStateException("Cannot read database",fatal); }
            return "Database write failed. Check current flight state before retrying.";
        }
    }
}


