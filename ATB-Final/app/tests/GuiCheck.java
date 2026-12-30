import javafx.application.*;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.stage.Stage;
import java.util.*;
import java.util.concurrent.*;
import java.nio.file.*;
import javafx.embed.swing.SwingFXUtils;
import javax.imageio.ImageIO;

public class GuiCheck extends Flights {
    static int result=1;
    void check(boolean v){if(!v)throw new AssertionError(notice.getText()+" "+page.getChildren());}
    void step(Runnable action)throws Exception{
        Thread.sleep(300);
        for(int i=0;i<150;i++){
            FutureTask<Boolean> f=new FutureTask<>(()->{
                if(busy)return false;
                action.run();return true;
            });
            Platform.runLater(f);
            if(f.get(10,TimeUnit.SECONDS))return;
            Thread.sleep(100);
        }
        throw new Exception("Timeout");
    }
    void click(String title){
        root.applyCss();root.layout();
        for(Node n:root.lookupAll(".button"))if(n instanceof Button b && title.equals(b.getText())){
            b.fire();return;
        }
        throw new AssertionError(title+" "+notice.getText());
    }
    void snap(String name){
        try{ ImageIO.write(SwingFXUtils.fromFXImage(stage.getScene().snapshot(null),null),"png",Path.of(name+".png").toFile()); }
        catch(Exception e){throw new RuntimeException(e);}
    }
    void acceptDialog(){
        Platform.runLater(()->{
            for(javafx.stage.Window w:List.copyOf(javafx.stage.Window.getWindows()))
                if(w.getScene().getRoot() instanceof DialogPane pane)
                    ((Button)pane.lookupButton(ButtonType.OK)).fire();
        });
    }
    public void start(Stage window)throws Exception{
        super.start(window);
        new Thread(()->{
            try{
                step(()->{snap("search");check(results.getChildren().size()==1);click("Sign in");});
                step(()->{
                    for(Node n:page.lookupAll(".text-field"))if(n instanceof TextField t)t.setText(t instanceof PasswordField?"DemoPass123!":"demo_b");
                    for(Node n:page.lookupAll(".text-field"))if(n instanceof TextField t && !(t instanceof PasswordField))t.setText("registrationEmail".equals(t.getId())?"gui@example.invalid":"gui_registered");
                    click("Register");
                });
                step(()->{
                    check(notice.getText().contains("Registered"));
                    click("Log in");
                });
                step(()->{check(user.equals("gui_registered")&&results.getChildren().size()==1);click("Find flights");});
                step(()->{
                    check(results.getChildren().size()==4);
                    for(int i=1;i<=3;i++)((CheckBox)results.getChildren().get(i).lookup(".check-box")).fire();
                    click("Compare (3)");
                });
                step(()->{
                    check(page.lookupAll(".label").stream().anyMatch(n->n instanceof Label l&&l.getText().contains("+200,000 VND")));
                    check(page.lookupAll(".label").stream().anyMatch(n->n instanceof Label l&&l.getText().contains("2h 10m")));
                    snap("compare");click("Back to results");
                });
                step(()->{click("Compare (3)");click("Select  VN217");});
                System.out.println("PASS idle start, manual search and three-flight compare");
                step(()->{((TextField)page.lookup(".text-field")).setText("Nguyễn An");click("Hold seats");});
                step(()->click("Pay now"));
                step(()->{snap("issued");click("Current ticket");});
                step(()->{check(page.lookupAll(".button").size()==1 && page.lookupAll(".button").stream().anyMatch(n->n instanceof Button b && b.getText().equals("Print ticket")));snap("single-print");click("Inbox");});
                step(()->{check(inbox.size()==1);click("Refresh");});
                step(()->{check(inbox.size()==1);click("My bookings");});
                step(()->{click("Change");});
                step(()->click("Find flights"));
                step(()->{check(change==4 && results.getChildren().size()==4);click("Protocol log");});
                step(()->{
                    Scene view=logStage.getScene();
                    TableView<?> table=(TableView<?>)view.lookup("#frames");
                    check(table.getItems().size()==20);
                    table.getSelectionModel().select(9);
                    TraceView.Frame frame=(TraceView.Frame)table.getItems().get(9);
                    check(frame.command().equals("PAY") && frame.result().equals("OK"));
                    check(((TextArea)view.lookup("#original")).getText().equals(frame.raw()));
                    check(frame.size()==frame.body().getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
                    try{ImageIO.write(SwingFXUtils.fromFXImage(view.snapshot(null),null),"png",Path.of("protocol-log.png").toFile());}
                    catch(Exception e){throw new RuntimeException(e);}
                    ((TabPane)view.lookup(".tab-pane")).getSelectionModel().select(1);
                });
                step(()->{
                    check(((TableView<?>)logStage.getScene().lookup("#fields")).getItems().size()>12);
                    logStage.close();
                    Stage other=new Stage();

                    new TraceView().show(other,Path.of("server.log"),"Server");
                    TableView<?> rows=(TableView<?>)other.getScene().lookup("#frames");
                    check(rows.getItems().size()==20 && ((TraceView.Frame)rows.getItems().get(9)).command().equals("PAY"));
                    check(((TabPane)other.getScene().lookup(".tab-pane")).getSelectionModel().getSelectedItem().getText().equals("Formatted JSON"));
                    other.close();
                    System.out.println("PASS client/server tables, original, PAY matching and nested fields");
                });
                step(()->{
                    acceptDialog();
                    ((Button)results.getChildren().get(2).lookup(".button")).fire();
                });
                step(()->{check(notice.getText().startsWith("CHANGE"));click("My bookings");});
                step(()->click("Change"));
                step(()->{pax.setValue("2");cabin.setValue("BUSINESS");click("Find flights");});
                step(()->((Button)results.getChildren().get(2).lookup(".button")).fire());
                step(()->{
                    int i=0;
                    for(Node n:page.lookupAll(".text-field"))if(n instanceof TextField t)t.setText("Guest "+(++i));
                    check(i==2); click("Review change");
                });
                step(()->{
                    root.applyCss();root.layout();
                    snap("pay-difference");
                    ((ComboBox<?>)page.lookup("#exchangeOutcome")).getSelectionModel().select(1);
                    click("Pay now");
                });
                step(()->{
                    check(notice.getText().contains("PAYMENT_DECLINED"));
                    ((ComboBox<?>)page.lookup("#exchangeOutcome")).getSelectionModel().select(0);
                    ((ComboBox<?>)page.lookup("#exchangeMethod")).getSelectionModel().select(1);
                    click("Pay now");
                });
                step(()->{check(notice.getText().startsWith("PAY") && notice.getText().contains("OK"));click("My bookings");});
                step(()->check(page.lookupAll(".button").stream().anyMatch(n->n instanceof Button b&&b.getText().equals("T-4-3"))));
                System.out.println("PASS GUI new class, two passengers and new ticket codes");
                Files.writeString(Path.of("ready.txt"),"push");
                for(int i=0;i<100 && !Files.exists(Path.of("pushed.txt"));i++)Thread.sleep(100);
                step(()->{check(alert.isVisible() && alert.getText().contains("VJ125"));snap("push");});
                System.out.println("PASS JavaFX live banner before Inbox refresh");
                step(()->{acceptDialog();click("Cancel");});
                step(()->{check(notice.getText().startsWith("CANCEL"));click("My bookings");});
                step(()->{click("T-4-2");});
                step(()->{check(page.lookupAll(".label").stream().anyMatch(n->n instanceof Label l&&l.getText().equals("VOID")));});
                System.out.println("PASS GUI change, cancel and VOID ticket");
                result=0; System.out.println("PASS JavaFX buttons, login, search, hold, pay, ticket, inbox refresh, bookings, change search, log");
            }catch(Throwable t){t.printStackTrace();}
            finally{Platform.exit();}
        }).start();
    }
    public static void main(String[] args){launch(args);System.exit(result);}
}
