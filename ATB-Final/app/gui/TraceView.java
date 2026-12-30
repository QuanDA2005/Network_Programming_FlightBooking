import com.fasterxml.jackson.databind.JsonNode;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.function.Function;
import java.util.regex.*;
import javafx.animation.*;
import javafx.application.Application;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.geometry.*;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Stage;
import javafx.util.Duration;
import static java.nio.charset.StandardCharsets.UTF_8;

public class TraceView extends Application {
    record Frame(long no,String conn,String dir,String id,String command,String result,String header,
                 int size,String body,String raw){}
    record Field(String path,String type,String value){}
    static final Pattern HEAD=Pattern.compile("ATB (TX|RX|RX_PARTIAL) conn=(\\d+) header=([0-9A-F ]*) bytes=(\\d+)");
    static final byte[] END="\nEND ATB\n".getBytes(UTF_8);
    final TableView<Frame> frames=new TableView<>();
    final TableView<Field> fields=new TableView<>();
    final TextArea raw=area(),pretty=area();
    final Label count=new Label(),info=new Label();
    final CheckBox follow=new CheckBox("Follow latest");
    final Map<String,String> pending=new HashMap<>();
    long pos,seq;
    Path file;
    boolean updating;
    static TextArea area(){
        TextArea a=new TextArea();a.setWrapText(true);a.setEditable(false);
        a.setStyle("-fx-font-family:Consolas;-fx-font-size:14;-fx-control-inner-background:#11233c;-fx-text-fill:#daf8ef;");
        return a;
    }
    static <T> TableColumn<T,String> column(TableView<T> table,String title,int width,Function<T,String> fn){
        TableColumn<T,String> col=new TableColumn<>(title);
        col.setCellValueFactory(e->new ReadOnlyStringWrapper(fn.apply(e.getValue())));
        col.setPrefWidth(width);col.setSortable(false);col.setReorderable(false);
        table.getColumns().add(col);return col;
    }
    void flatten(JsonNode n,String path){
        if(n.isContainerNode()&&!n.isEmpty()){
            if(n.isArray())for(int i=0;i<n.size();i++)flatten(n.get(i),path+"["+i+"]");
            else n.fields().forEachRemaining(e->flatten(e.getValue(),path.isEmpty()?e.getKey():path+"."+e.getKey()));
        }else fields.getItems().add(new Field(path,n.isIntegralNumber()?"integer":n.getNodeType().name().toLowerCase(Locale.ROOT),n.toString()));
    }
    void select(Frame f){
        raw.clear();pretty.clear();fields.getItems().clear();
        if(f==null){info.setText("Select a frame to inspect its contents.");return;}
        info.setText("#"+f.no+"    "+f.dir+"    "+f.command+"    /    "+f.header+"    /    "+f.size+" body bytes");
        raw.setText(f.raw);raw.positionCaret(0);
        try{
            JsonNode n=Atb.JSON.readTree(f.body);
            if(n!=null && !f.dir.equals("RX_PARTIAL")){
                pretty.setText(n.toPrettyString());pretty.positionCaret(0);flatten(n,"");
            }
        }catch(IOException ex){pretty.setText("Cannot decode this frame. See Original.");}
    }
    // Consume the declared byte count, not line breaks or delimiters inside a body.
    Frame next(RandomAccessFile in,Matcher m,String line)throws IOException{
        int size=Integer.parseInt(m.group(4));
        if(size>65536 || in.length()-in.getFilePointer()<size+END.length) return null;
        byte[] body=new byte[size],tail=new byte[END.length];in.readFully(body);in.readFully(tail);
        if(!Arrays.equals(tail,END))throw new IOException("Invalid trace delimiter");
        String json=new String(body,UTF_8),dir=m.group(1),conn=m.group(2);
        String id="–",op="–",code=dir.equals("RX_PARTIAL")?"Incomplete":"Invalid JSON";
        try{
            JsonNode n=Atb.JSON.readTree(json);
            if(n!=null&&!dir.equals("RX_PARTIAL")){
                id=n.path("id").asText("–");
                String key=conn+"/"+id;
                if(n.has("event")){
                    op=n.path("event").asText();id="E"+n.path("eventId").asText();code="Push";
                }else if(n.has("op")){
                    op=n.path("op").asText();pending.put(key,op);code="Request";
                }else{
                    op=pending.getOrDefault(key,"–");pending.remove(key);
                    code=n.path("code").asText("–");
                }
            }
        }catch(IOException ignored){}
        return new Frame(++seq,conn,dir,id,op,code,m.group(3),size,json,line+"\n"+json+"\nEND ATB\n");
    }
    void read(){
        if(!Files.exists(file))return;
        try(RandomAccessFile in=new RandomAccessFile(file.toFile(),"r")){
            updating=true;
            if(in.length()<pos){pos=0;seq=0;pending.clear();frames.getItems().clear();}
            in.seek(pos);
            List<Frame> batch=new ArrayList<>();
            while(in.getFilePointer()<in.length() && batch.size()<120){
                String line=in.readLine();
                if(line==null)break;
                Matcher m=HEAD.matcher(line);
                if(!m.matches()){
                    if(in.getFilePointer()==in.length()&&!line.isEmpty())break;
                    pos=in.getFilePointer();continue;
                }
                Frame f=next(in,m,line);
                if(f==null)break;
                batch.add(f);pos=in.getFilePointer();
            }
            if(!batch.isEmpty()){
                frames.getItems().addAll(batch);
                count.setText(seq+" frames");
                if(follow.isSelected())latest();
            }
        }catch(Exception e){count.setText("Trace read error");}
        finally{updating=false;}
    }
    void latest(){
        if(frames.getItems().isEmpty())return;
        frames.getSelectionModel().selectLast();frames.scrollTo(frames.getItems().size()-1);
    }
    void show(Stage win,Path source,String side){
        file=source;win.setTitle("ATB/1   /   "+side+" protocol log");
        frames.setId("frames");raw.setId("original");fields.setId("fields");pretty.setId("pretty");
        frames.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        fields.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        frames.setPlaceholder(new Label("Waiting for traffic…"));
        fields.setPlaceholder(new Label("No decoded fields"));
        column(frames,"#",48,f->""+f.no);
        if(side.equals("Server"))column(frames,"Conn",60,Frame::conn);
        var direction=column(frames,"Flow",70,Frame::dir);
        column(frames,"ID",55,Frame::id);
        column(frames,"Command",158,Frame::command);
        var result=column(frames,"Result",192,Frame::result);
        column(frames,"Header (hex)",130,Frame::header);
        column(frames,"Body (B)",80,f->""+f.size);
        for(var col:List.of(direction,result))col.setCellFactory(c->new TableCell<>(){
            protected void updateItem(String value,boolean empty){
                super.updateItem(value,empty);
                setText(empty?null:value);
                setStyle(empty?"":switch(value){
                    case "Request" -> "-fx-text-fill:#526983";
                    case "RX","OK","Push" -> "-fx-text-fill:#006955;-fx-font-weight:bold";
                    case "TX" -> "-fx-text-fill:#1b57a6;-fx-font-weight:bold";
                    default -> "-fx-text-fill:#ae311d;-fx-font-weight:bold";
                });
            }
        });
        column(fields,"JSON field",390,Field::path);
        column(fields,"Type",110,Field::type);
        column(fields,"Value",320,Field::value);
        fields.setRowFactory(t->new TableRow<>(){
            protected void updateItem(Field value,boolean empty){
                super.updateItem(value,empty);
                setTooltip(empty?null:new Tooltip(value.path+" = "+value.value));
            }
        });
        frames.getSelectionModel().selectedItemProperty().addListener((o,old,f)->{
            if(!updating && f!=null && f.no!=seq)follow.setSelected(false);
            select(f);
        });
        follow.setSelected(true);follow.setOnAction(e->{if(follow.isSelected())latest();});
        Button last=Flights.btn("Latest",()->{follow.setSelected(true);latest();});
        Label title=Flights.text(side+"   /   TCP frames","big");
        count.setText("0 frames");
        HBox bar=Flights.row(title,count,Flights.space(),follow,last);
        bar.setPadding(new Insets(12,16,12,16));
        TabPane tabs=new TabPane(new Tab("Original",raw),new Tab("Fields",fields),new Tab("Formatted JSON",pretty));
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        if(side.equals("Server")) tabs.getSelectionModel().select(2);
        info.setPadding(new Insets(7,14,7,14));info.setText("Select a frame to inspect its contents.");
        VBox detail=new VBox(info,tabs);VBox.setVgrow(tabs,Priority.ALWAYS);
        SplitPane split=new SplitPane(frames,detail);split.setOrientation(Orientation.VERTICAL);split.setDividerPositions(.46);
        Label note=Flights.label(file+"    •    Demo passwords visible. Reply commands are matched by request ID.");
        note.setPadding(new Insets(7,12,7,12));
        BorderPane view=new BorderPane(split,bar,null,note,null);
        Scene scene=new Scene(view,side.equals("Server")?935:860,680);
        scene.getStylesheets().add(Path.of("gui","theme.css").toUri().toString());
        win.setScene(scene);win.setMinWidth(660);win.setMinHeight(480);
        Timeline watch=new Timeline(new KeyFrame(Duration.millis(250),e->read()));
        watch.setCycleCount(Animation.INDEFINITE);win.setOnHidden(e->watch.stop());
        win.show();read();watch.play();
    }
    public void start(Stage win){show(win,Path.of("data","server.log"),"Server");}
    public static void main(String[] args){launch(args);}
}
