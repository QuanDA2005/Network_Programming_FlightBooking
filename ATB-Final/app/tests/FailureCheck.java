import java.security.GeneralSecurityException;

public class FailureCheck {
    public static void main(String[] args) throws Exception {
        try(Store store=new Store(System.getenv("ATB_DB_URL"),System.getenv("ATB_DB_USER"),System.getenv("ATB_DB_PASSWORD"))) {
            Booking app=new Booking(store,null,(pwd,salt)->{throw new GeneralSecurityException("test dependency failure");});
            Booking.Session s=new Booking.Session();
            for(String op:new String[]{"REGISTER","LOGIN"}) {
                var reply=app.call(s,op,Wire.object().put("username","abc").put("password","TestPassword1"));
                if(!reply.code().equals("INTERNAL_ERROR") || !reply.data().isEmpty() || s.account!=0 ||
                   !store.load().get("accounts").isEmpty()) throw new AssertionError(op);
            }
            System.out.println("PASS INTERNAL_ERROR via simulated password service failure, no account or session created");
        }
    }
}
