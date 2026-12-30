import javafx.application.*;
import javafx.geometry.*;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.*;
import javafx.print.PrinterJob;
import javafx.animation.*;
import javafx.util.Duration;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import java.io.*;
import java.nio.channels.*;
import java.nio.file.*;
import java.time.*;
import java.time.format.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;

public class Flights extends Application {
    static ObjectNode obj(Object... a){return Atb.fields(a);}
    static String s(JsonNode d,String key){return d.path(key).asText("");}
    static String money(JsonNode d,String key){return String.format(Locale.US,"%,d VND",d.path(key).asInt());}
    static String time(String iso){
        return Instant.parse(iso).atZone(ZoneId.of("Asia/Ho_Chi_Minh")).format(DateTimeFormatter.ofPattern("dd MMM yyyy   HH:mm",Locale.ENGLISH));
    }
    static <T extends Node> T style(T n,String name){n.getStyleClass().add(name);return n;}
    static Label text(String v,String name){Label l=style(new Label(v),name);l.setWrapText(true);return l;}
    static Label label(String v){return text(v,"caption");}
    static HBox row(Node... nodes){HBox h=new HBox(12,nodes);h.setAlignment(Pos.CENTER_LEFT);return h;}
    static VBox col(Node... nodes){return new VBox(8,nodes);}
    static VBox card(Node... nodes){return style(col(nodes),"card");}
    static Region space(){Region r=new Region(); HBox.setHgrow(r,Priority.ALWAYS);return r;}
    static Button btn(String t,Runnable action){
        Button b=new Button(t);b.setMinWidth(Region.USE_PREF_SIZE);b.setOnAction(e->action.run());return b;
    }
    static Button primary(String t,Runnable action){return style(btn(t,action),"primary");}
    static TextField field(String v,int width){TextField t=new TextField(v); t.setPrefWidth(width);return t;}
    static ComboBox<String> choices(String... values){
        ComboBox<String> c=new ComboBox<>();c.getItems().addAll(values);c.setValue(values[0]);return c;
    }
    static VBox labeled(String title,Control c){return col(label(title),c);}
    final ExecutorService worker=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r);t.setDaemon(true);return t;});
    final VBox page=new VBox(14);
    final BorderPane root=new BorderPane();
    final ScrollPane scroll=new ScrollPane(page);
    final Label alert=new Label();
    void alert(JsonNode event){
        JsonNode d=event.path("data");
        String kind=s(event,"event");
        String when=kind.equals("FLIGHT_CANCELLED")?time(s(d,"departAt")):
            time(s(d,"oldDepartAt"))+" → "+time(s(d,"newDepartAt"));
        alert.setText("Flight update    "+s(d,"flightNumber")+"    "+kind.replace('_',' ')+"    "+when+"   UTC+7    •    Inbox for history");
        alert.setVisible(true);
    }
    final Label notice=label(""),connection=label("Offline");
    final TextField host=field("127.0.0.1",133),port=field("5051",70);
    final Button profile=btn("Sign in",this::account);
    final ArrayNode inbox=Atb.JSON.createArrayNode();
    String user="";
    Stage stage,logStage;
    Atb atb;
    FileChannel lock;
    final Label wallet=label("");
    boolean busy;
    static String arg(List<String> args,int i,String def){return args.size()>i&&!args.get(i).isBlank()?args.get(i):def;}
    public void start(Stage window) throws Exception {
        stage=window;
        for(DatePicker picker:List.of(depart,back))picker.setConverter(new javafx.util.StringConverter<LocalDate>(){
            public String toString(LocalDate d){return d==null?"":d.toString();}
            public LocalDate fromString(String t){return t==null||t.isBlank()?null:LocalDate.parse(t.trim());}
        });
        List<String> args=getParameters().getRaw();
        host.setText(arg(args,0,host.getText())); port.setText(arg(args,1,"5051"));
        String slot=arg(args,2,"a").equalsIgnoreCase("b")?"b":"a";
        Path dir=Path.of("data","gui-"+slot);
        Files.createDirectories(dir);
        lock=FileChannel.open(dir.resolve("session.lock"),StandardOpenOption.CREATE,StandardOpenOption.WRITE);
        if(lock.tryLock()==null){new Alert(Alert.AlertType.WARNING,"This client is already open. Use the other slot.").showAndWait();Platform.exit();return;}
        atb=new Atb(dir);
        atb.onAlert=this::alert;
        alert.managedProperty().bind(alert.visibleProperty());
        alert.setVisible(false);alert.setMaxWidth(Double.MAX_VALUE);alert.setWrapText(true);
        alert.setStyle("-fx-padding:10 30;-fx-background-color:#ffedbc;-fx-text-fill:#663800;-fx-font-weight:bold;");
        alert.setOnMouseClicked(e->messages());
        HBox nav=style(row(text("ATB  /  Flights","brand"),space(),btn("Search",this::search),
            btn("My bookings",this::bookings),btn("Inbox",this::messages),btn("Ticket",this::lookup),
            wallet,style(profile,"primary")),"nav");
        HBox bar=style(row(connection,host,port,btn("Connect",this::connect),space(),
            btn("Retry pending",this::retry),btn("Protocol log",this::log)),"bar");
        notice.setMaxWidth(Double.MAX_VALUE);
        root.setTop(new VBox(nav,notice,alert));root.setCenter(scroll);root.setBottom(bar);
        scroll.setFitToWidth(true);scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        page.setPadding(new Insets(16,30,28,30));
        Scene scene=new Scene(root,1110,760);
        scene.getStylesheets().add(Path.of("gui","theme.css").toUri().toString());
        window.setTitle("ATB   /   Flight booking     •     Client "+slot.toUpperCase());
        window.setMinWidth(990);window.setMinHeight(600);window.setScene(scene);
        window.show();connect();
    }
    void status(String msg,boolean error){
        notice.setText(msg);notice.setStyle("-fx-padding:9 30;-fx-background-color:"+(error?"#fee5de;-fx-text-fill:#992c14":"#ddf4ee;-fx-text-fill:#105952"));
    }
    void page(Node... n){page.getChildren().setAll(n);scroll.setVvalue(0);}
    void reset(){
        alert.setVisible(false);user="";wallet.setText("");profile.setText("Sign in");inbox.removeAll();
    }
    <T> void task(String label,Callable<T> action,Consumer<T> done){
        if(busy)return;
        busy=true;root.setDisable(true);status(label+" …",false);
        worker.submit(()->{
            try{
                T data=action.call();
                Platform.runLater(()->{busy=false;root.setDisable(false);status(label+"   /   OK",false);if(data instanceof JsonNode n && n.has("balanceVnd") && !label.equals("RETRY"))wallet.setText("Wallet  "+money(n,"balanceVnd"));
                    done.accept(data);});
            }catch(Exception ex){
                Platform.runLater(()->{
                    busy=false;root.setDisable(false);
                    if(atb.process==null||!atb.process.isAlive()||String.valueOf(ex.getMessage()).contains("Connection lost")){
                        reset();connection.setText("Offline");search();
                    }
                    status(label+"   /   "+ex.getMessage(),true);
                });
            }
        });
    }
    void call(String op,ObjectNode data,Consumer<JsonNode> done){task(op,()->atb.call(op,data),done);}
    void connect(){
        int p;
        try{p=Integer.parseInt(port.getText());if(p<1||p>65535)throw new Exception();}
        catch(Exception e){status("Use port 1–65535.",true);return;}
        String ip=host.getText().trim();
        reset();search();connection.setText("Offline");
        task("Connect",()->{atb.connect(ip,p);return true;},v->{
            connection.setText("●  Connected");status("Connected to "+ip+":"+p+"    /    Demo credentials only. Raw traffic is logged.",false);
        });
    }
    void account(){
        if(!user.isEmpty()){
            page(text("Account","title"),card(text(user,"big"),label("Signing out clears this connection’s session."),
                    row(primary("Sign out",()->call("LOGOUT",obj(),r->{reset();search();})),btn("Back",this::search))));
            return;
        }
        TextField name=field("",260);name.setPromptText("demo_a");
        PasswordField pass=new PasswordField();
        TextField email=field("",260);email.setId("registrationEmail");email.setPromptText("Your email for tickets and flight alerts");
        Supplier<ObjectNode> credentials=()->obj("username",name.getText().trim(),"password",pass.getText());
        Button login=primary("Log in",()->call("LOGIN",credentials.get(),r->{
            user=name.getText().trim();profile.setText(user.length()>14?user.substring(0,12)+"…":user);pass.clear();search();
        }));
        pass.setOnAction(e->login.fire());
        VBox form=card(text("Welcome aboard","title"),label("Use a demo account. The protocol log includes the password."),
            labeled("Username   /   3–32 lowercase letters, digits or _",name),labeled("Password   /   12–128 characters",pass),
            labeled("Email   /   Register only, optional, visible in log",email),
            row(login,btn("Register",()->{
                ObjectNode data=credentials.get();
                String address=email.getText().trim();
                if(!address.isEmpty())data.put("email",address);
                call("REGISTER",data,r->{email.clear();status("Registered. Click Log in to continue.",false);});
            })));
        form.setMaxWidth(480);form.setSpacing(16);page(new StackPane(form));
    }
    final TextField from=field("HAN",84),to=field("SGN",84);
    final DatePicker depart=new DatePicker(LocalDate.of(2030,1,15)),back=new DatePicker();
    final ComboBox<String> cabin=choices("ECONOMY","BUSINESS"),sort=choices("PRICE","DEPARTURE"),pax=choices("1","2","3","4","5","6");
    final VBox results=new VBox(10);
    int change,originalTotal,originalCount;
    String adjustment(int delta){
        return delta==0?"No price difference":String.format(Locale.US,"%s %,d VND (simulated)",delta>0?"Pay":"Refund",Math.abs(delta));
    }
    void exchange(int id,JsonNode offer,int count){
        int delta=offer.path("totalVnd").asInt()-originalTotal;
        ObjectNode data=obj("bookingId",id,"offerId",s(offer,"offerId"),"deltaVnd",delta);
        String summary="Booking #"+id+"   /   "+s(offer,"cabin")+"   /   "+count+" traveler(s)\nNew total: "+money(offer,"totalVnd")+"\n"+adjustment(delta);
        Runnable submit=()->{
            if(delta>0) payDifference(data,offer);
            else confirm(summary,()->call("CHANGE",data,this::changed));
        };
        if(count==originalCount){submit.run();return;}
        VBox names=col();
        List<TextField> fields=new ArrayList<>();
        for(int i=1;i<=count;i++){
            TextField t=field("",360);fields.add(t);names.getChildren().add(labeled("Passenger "+i+"   /   Full name",t));
        }
        page(text("New passenger list","title"),card(route(offer),label(summary),
            label("Enter everyone traveling. Previous codes will be void and new tickets will appear in Inbox."),names,
            row(primary("Review change",()->{
                ArrayNode group=data.putArray("passengers");
                for(TextField t:fields){
                    if(t.getText().isBlank()){status("Enter every passenger name.",true);return;}
                    group.add(obj("fullName",t.getText().trim()));
                }
                submit.run();
            }),btn("Back",()->{searchFor(id);}))));
    }
    void search(){searchFor(0);}
    void searchFor(int booking){
        change=booking;
        depart.setPrefWidth(146);back.setPrefWidth(146);back.setPromptText("One way");
        results.getChildren().setAll(label("Sample routes     HAN → SGN   15 Jan 2030   •   HAN → DAD   17 Jan   •   SGN → DAD   18 Jan"));
        HBox query=row(labeled("From",from),labeled("To",to),labeled("Departure",depart),labeled("Return (optional)",back),
                labeled("Travelers",pax),labeled("Class",cabin),space(),primary("Find flights",()->find(change)));
        query.setAlignment(Pos.BOTTOM_LEFT);
        page(row(text(booking==0?"Find a flight":"Change booking #"+booking,"title"),space(),label("Vietnam time   /   UTC+7")),
            card(query,row(label("Sort by"),sort,btn("One way",()->{back.setValue(null);back.getEditor().clear();}),space(),
            label(booking==0?"Prices cover all passengers":"Choose a new trip, class or group size."))),results);
    }
    static String carrier(String code){
        return switch(code){
            case "VN" -> "Vietnam Airlines";
            case "VJ" -> "Vietjet Air";
            case "QH" -> "Bamboo Airways";
            default -> code;
        };
    }
    static String duration(JsonNode leg){
        long minutes=java.time.Duration.between(Instant.parse(s(leg,"departAt")),Instant.parse(s(leg,"arriveAt"))).toMinutes();
        return String.format("%dh %02dm",minutes/60,minutes%60);
    }
    void compare(List<JsonNode> chosen,int count,Map<JsonNode,Button> actions){
        List<Node> previous=List.copyOf(page.getChildren());
        int low=chosen.stream().mapToInt(o->o.path("totalVnd").asInt()).min().orElseThrow();
        HBox columns=row();
        columns.setAlignment(Pos.TOP_LEFT);
        for(JsonNode o:chosen){
            int total=o.path("totalVnd").asInt(),seats=o.path("availablePax").asInt();
            JsonNode legs=o.path("itinerary");
            Label difference=text(total==low?"Lowest total":String.format(Locale.US,"+%,d VND vs lowest",total-low),total==low?"accent":"caption");
            VBox panel=card(text(money(o,"totalVnd"),"fare"),difference,
                label(String.format(Locale.US,"%,d VND per traveler",total/count)),
                label(s(o,"cabin")+"   /   "+seats+(seats==1?" seat left":" seats left")));
            panel.setPrefWidth(1);panel.setMinWidth(0);panel.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(panel,Priority.ALWAYS);
            for(int i=0;i<legs.size();i++){
                JsonNode leg=legs.get(i);
                String start=time(s(leg,"departAt")),end=time(s(leg,"arriveAt"));
                panel.getChildren().addAll(new Separator(),text((i==0?"Outbound":"Return")+"   /   "+s(leg,"flightNumber"),"big"),
                    label(carrier(s(leg,"airline"))+"   ·   "+s(leg,"flightStatus")),
                    text(s(leg,"from")+"  "+start.substring(14)+"   →   "+s(leg,"to")+"  "+end.substring(14),"big"),
                    label(start.substring(0,11)+(start.substring(0,11).equals(end.substring(0,11))?"":" – "+end.substring(0,11))+"   ·   "+duration(leg)));
            }
            Button original=actions.get(o);
            Button pick=primary(original.isDisabled()?"Not enough seats":original.getText()+"  "+s(legs.get(0),"flightNumber"),original::fire);
            pick.setDisable(original.isDisabled());pick.setMaxWidth(Double.MAX_VALUE);
            panel.getChildren().add(pick);columns.getChildren().add(panel);
        }
        page(row(text("Compare flights","title"),space(),btn("Back to results",()->page(previous.toArray(Node[]::new)))),
            label("Totals for "+count+(count==1?" traveler":" travelers")+"   /   Vietnam time (UTC+7)   /   Prices and seats at last search"),columns);
    }
    void find(int booking){
        try{for(DatePicker picker:List.of(depart,back)) if(picker.getEditor().isFocused())picker.setValue(picker.getConverter().fromString(picker.getEditor().getText()));}catch(Exception e){status("Select a valid date.",true);return;}
        if(depart.getValue()==null){status("Select a departure date.",true);return;}
        int count=Integer.parseInt(pax.getValue());
        ObjectNode d=obj("from",from.getText().trim().toUpperCase(Locale.ROOT),"to",to.getText().trim().toUpperCase(Locale.ROOT),
            "departDate",depart.getValue().toString(),"pax",count,"cabin",cabin.getValue(),"sort",sort.getValue());
        if(back.getValue()!=null)d.put("returnDate",back.getValue().toString());
        results.getChildren().clear();
        task("SEARCH",()->atb.list("SEARCH",d),offers->{
            List<JsonNode> chosen=new ArrayList<>();
            List<CheckBox> checks=new ArrayList<>();
            Map<JsonNode,Button> actions=new IdentityHashMap<>();
            Button compare=btn("Compare (0)",()->compare(chosen,count,actions));
            compare.setDisable(true);
            HBox heading=row(text(offers.isEmpty()?"No flights found":offers.size()+" options   ·   "+count+(count==1?" traveler":" travelers"),"big"),space());
            if(offers.size()>1)heading.getChildren().addAll(label("Choose 2 or 3 flights"),compare);
            results.getChildren().add(heading);
            for(JsonNode o:offers){
                int seats=o.path("availablePax").asInt();
                Button select=primary(booking==0?"Select":"Change",()->{
                    if(user.isEmpty()){account();status("Sign in to book, then select your flight.",false);}
                    else if(booking==0) hold(o,count);
                    else exchange(booking,o,count);
                });
                select.setDisable(seats<count&&booking==0);
                actions.put(o,select);
                CheckBox check=new CheckBox();
                check.setVisible(offers.size()>1);check.setManaged(check.isVisible());
                check.setAccessibleText("Compare "+s(o.path("itinerary").get(0),"flightNumber"));
                checks.add(check);
                check.setOnAction(e->{
                    if(check.isSelected())chosen.add(o);else chosen.remove(o);
                    compare.setText("Compare ("+chosen.size()+")");
                    compare.setDisable(chosen.size()<2);
                    for(CheckBox box:checks)box.setDisable(!box.isSelected()&&chosen.size()>=3);
                });
                results.getChildren().add(card(row(check,route(o),space(),col(text(money(o,"totalVnd"),"fare"),
                    label(s(o,"cabin")+"   ·   "+seats+(seats==1?" seat":" seats"))),select)));
            }
        });
    }
    VBox route(JsonNode d){
        VBox list=col();
        for(JsonNode f:d.path("itinerary")){
            String a=time(s(f,"departAt")),b=time(s(f,"arriveAt"));
            list.getChildren().add(row(col(text(s(f,"flightNumber"),"big"),label(s(f,"flightStatus"))),
                col(text(s(f,"from")+"    "+a.substring(14),"big"),label(a.substring(0,11))),
                text(" ─────  → ","accent"),col(text(s(f,"to")+"    "+b.substring(14),"big"),label(b.substring(0,11)))));
        }
        return list;
    }
    void hold(JsonNode offer,int count){
        VBox names=col();
        List<TextField> fields=new ArrayList<>();
        for(int i=1;i<=count;i++){
            TextField t=field("",360); fields.add(t);names.getChildren().add(labeled("Passenger "+i+"   /   Full name",t));
        }
        page(text("Passenger details","title"),card(route(offer),text(s(offer,"cabin")+"   /   "+money(offer,"totalVnd"),"fare"),names,
            row(primary("Hold seats",()->{
                ArrayNode list=Atb.JSON.createArrayNode();
                for(TextField t:fields)list.add(obj("fullName",t.getText().trim()));
                call("HOLD",obj("offerId",s(offer,"offerId"),"passengers",list),this::payment);
            }),btn("Back",()->{search();}))));
    }
    void payDifference(ObjectNode data,JsonNode offer){
        ComboBox<String> method=choices("Card","Wallet"),outcome=choices("Approve","Decline");
        outcome.setId("exchangeOutcome");
        method.setId("exchangeMethod");
        page(text("Change booking #"+s(data,"bookingId"),"title"),card(
            route(offer),
            label("Current total   "+String.format(Locale.US,"%,d VND",originalTotal)
                +"      /      New total   "+money(offer,"totalVnd")),
            text("Amount to pay   "+money(data,"deltaVnd"),"fare"),
            row(labeled("Payment method",method),labeled("Simulated result",outcome)),
            row(primary("Pay now",()->{
                ObjectNode request=data.deepCopy();
                request.put("method",method.getValue().equals("Card")?"MOCK_CARD":"MOCK_WALLET");
                request.put("scenario",outcome.getValue().toUpperCase(Locale.ROOT));
                call("PAY",request,this::changed);
            }),btn("Keep current ticket",this::bookings)),
            label("Simulation only. Your original ticket stays unchanged until approval.")));
    }
    void payment(JsonNode b){
        int id=b.path("bookingId").asInt();
        ComboBox<String> method=choices("Card","Wallet"),outcome=choices("Approve","Decline");
        page(text("Booking #"+id,"title"),card(text(money(b,"totalVnd"),"fare"),
            label("Held until "+time(s(b,"expiresAt"))+"   UTC+7"),row(labeled("Payment method",method),labeled("Simulated result",outcome)),
            row(primary("Pay now",()->call("PAY",obj("bookingId",id,"method",method.getValue().equals("Card")?"MOCK_CARD":"MOCK_WALLET",
                "scenario",outcome.getValue().toUpperCase(Locale.ROOT)),this::receipt)),btn("My bookings",this::bookings)),
            label("Classroom simulation. No real funds are transferred.")));
    }
    void receipt(JsonNode d){
        page(text("Issued tickets   /   #"+s(d,"bookingId"),"title"),label("Open each ticket to see its current status and print."));
        for(JsonNode t:d.path("tickets")) page.getChildren().add(ticket(t,false));
    }
    void retry(){
        call("RETRY",obj(),d->{
            if(d.has("tickets") && !d.has("deltaVnd"))receipt(d);
            else if(d.has("expiresAt")) payment(d);
            else changed(d);
            status("Original result returned. Check My bookings for the current status.",false);
        });
    }
    void changed(JsonNode d){
        page(text("Booking #"+s(d,"bookingId")+"   /   "+s(d,"status"),"title"),card(route(d),
            label(d.has("deltaVnd")?"Total: "+money(d,"totalVnd")+"   /   "+(d.has("method")?"Paid   "+money(d,"chargedVnd")+" (simulated)":adjustment(d.path("deltaVnd").asInt()))+"\nTickets: "+d.path("ticketCodes").toString():d.has("refundVnd")?"Simulated refund   "+money(d,"refundVnd"):"Itinerary updated. Ticket codes stay the same."),
            btn("View bookings",this::bookings)));
    }
    void confirm(String msg,Runnable action){
        Alert a=new Alert(Alert.AlertType.CONFIRMATION,msg,ButtonType.CANCEL,ButtonType.OK);
        a.initOwner(stage);a.setHeaderText("Confirm your choice");
        if(a.showAndWait().orElse(ButtonType.CANCEL)==ButtonType.OK) action.run();
    }
    void bookings(){
        task("LIST_BOOKINGS",()->atb.list("LIST_BOOKINGS",obj()),rows->{
            page(row(text("My bookings","title"),space(),label("Newest first"),btn("Refresh",this::bookings)));
            if(rows.isEmpty())page.getChildren().add(label("No bookings yet."));
            for(int i=rows.size()-1;i>=0;i--){
                JsonNode b=rows.get(i);int id=b.path("bookingId").asInt();
                String state=s(b,"status");
                HBox actions=row(label(s(b,"cabin")),space());
                for(JsonNode code:b.path("ticketCodes"))actions.getChildren().add(btn(code.asText(),()->open(code.asText())));
                if(state.equals("HELD"))actions.getChildren().add(primary("Pay",()->payment(b)));
                if(state.equals("CONFIRMED"))actions.getChildren().add(btn("Change",()->{
                    JsonNode legs=b.get("itinerary"),first=legs.get(0);
                    from.setText(s(first,"from"));to.setText(s(first,"to"));
                    depart.setValue(day(first));back.setValue(legs.size()>1?day(legs.get(1)):null);
                    cabin.setValue(s(b,"cabin"));pax.setValue(""+b.path("ticketCodes").size());
                    originalTotal=b.path("totalVnd").asInt();originalCount=b.path("ticketCodes").size();
                    searchFor(id);
                }));
                if(state.equals("CONFIRMED")||state.equals("HELD"))actions.getChildren().add(style(btn("Cancel",()->
                    confirm("Cancel booking #"+id+" for every passenger?",()->call("CANCEL",obj("bookingId",id),this::changed))),"danger"));
                page.getChildren().add(card(row(text("#"+id+"    "+state,"accent"),space(),text(money(b,"totalVnd"),"fare")),route(b),actions));
            }
        });
    }
    LocalDate day(JsonNode f){return Instant.parse(s(f,"departAt")).atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toLocalDate();}
    void lookup(){
        TextField code=field("",220);code.setPromptText("T-1-1");
        page(text("Find your ticket","title"),card(row(code,primary("View ticket",()->open(code.getText().trim())))));
    }
    void open(String code){call("GET_TICKET",obj("code",code),t->page(text("Current ticket","title"),ticket(t,true)));}
    VBox ticket(JsonNode t,boolean current){
        String code=s(t,"code");
        VBox details=card(row(text(code,"title"),text(s(t,"status"),"accent"),space(),label("Booking #"+s(t,"bookingId"))),
            text(s(t.path("passenger"),"fullName")+"    /    "+s(t,"cabin"),"big"),route(t),
            label("Issued "+time(s(t,"issuedAt"))+"    ·    All times UTC+7"),
            row(text(money(t,"fareVnd")+" per passenger","fare"),space(),label("Group total   "+money(t,"totalVnd"))));
        Button action=current?primary("Print ticket",()->{
            PrinterJob job=PrinterJob.createPrinterJob();
            if(job==null){status("No printer available. Check Windows printer settings.",true);return;}
            if(!job.showPrintDialog(stage)){job.cancelJob();return;}
            javafx.scene.text.Text print=new javafx.scene.text.Text(ticketText(t));
            print.setWrappingWidth(job.getJobSettings().getPageLayout().getPrintableWidth()-12);
            if(!job.printPage(print)){job.cancelJob();status("Print failed.",true);return;}
            if(job.endJob())status("Ticket sent to printer.",false);
            else status("Print failed.",true);
        }):primary("Current ticket",()->open(code));
        details.getChildren().add(row(action));
        return details;
    }
    String ticketText(JsonNode t){
        StringBuilder b=new StringBuilder("ATB    /    E-TICKET    "+s(t,"code")+"    "+s(t,"status")+"\n\nBooking #"+s(t,"bookingId")+
            "\n"+s(t.path("passenger"),"fullName")+"     "+s(t,"cabin")+"\nIssued "+time(s(t,"issuedAt"))+"    UTC+7\n");
        for(JsonNode f:t.path("itinerary")) b.append("\n"+s(f,"flightNumber")+"   "+s(f,"flightStatus")+"\n"+s(f,"from")+"   "+time(s(f,"departAt"))+"   →   "+s(f,"to")+"   "+time(s(f,"arriveAt"))+"\n");
        return b+"\nPassenger fare   "+money(t,"fareVnd")+"\nGroup total   "+money(t,"totalVnd")+"\nClassroom simulation";
    }
    void messages(){
        task("GET_INBOX",()->atb.list("GET_INBOX",obj()),rows->{
            inbox.removeAll();
            inbox.addAll(rows);
            alert.setVisible(false);
            page(row(text("Inbox","title"),space(),label(rows.size()+" messages   ·   newest first"),btn("Refresh",this::messages)));
            if(inbox.isEmpty())page.getChildren().add(label("No messages yet."));
            for(int i=inbox.size()-1;i>=0;i--){
                JsonNode item=inbox.get(i),d=item.get("data");
                String kind=s(item,"type");
                page.getChildren().add(row(text(kind.replace('_',' '),"accent"),label(time(s(item,"createdAt"))+"   UTC+7")));
                if(d.has("tickets")){
                    if(d.path("currentDetails").asBoolean())page.getChildren().add(label("Earlier booking · current details"));
                    for(JsonNode t:d.get("tickets"))page.getChildren().add(ticket(t,false));
                }else page.getChildren().add(card(text(s(d,"flightNumber"),"big"),label(d.has("departAt")?
                    "Cancelled flight   "+time(s(d,"departAt")):"Before    "+time(s(d,"oldDepartAt"))+"  →  "+time(s(d,"oldArriveAt"))+
                    "\nNow        "+time(s(d,"newDepartAt"))+"  →  "+time(s(d,"newArriveAt")))));
            }
        });
    }
    void log(){
        if(logStage!=null&&logStage.isShowing()){logStage.toFront();return;}
        logStage=new Stage();
        logStage.initOwner(stage);
        new TraceView().show(logStage,atb.dir.resolve("client.log"),"Client");
    }
    public void stop()throws Exception{worker.shutdownNow();if(atb!=null)atb.close();if(lock!=null)lock.close();}
    public static void main(String[] args){launch(args);}
}
