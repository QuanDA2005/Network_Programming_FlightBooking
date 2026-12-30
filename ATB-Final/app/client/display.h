/* Presentation only. Network frames are recorded separately, before parsing. */
static void local_time(char out[20],const char *utc) {
    SYSTEMTIME t={0};
    int y,m,d,h,min;
    snprintf(out,20,"-");
    if(sscanf(utc,"%d-%d-%dT%d:%d",&y,&m,&d,&h,&min)!=5) return;
    t.wYear=y; t.wMonth=m; t.wDay=d; t.wHour=h; t.wMinute=min;
    FILETIME f;
    if(!SystemTimeToFileTime(&t,&f)) return;
    ULARGE_INTEGER v;
    v.LowPart=f.dwLowDateTime; v.HighPart=f.dwHighDateTime;
    v.QuadPart+=7ULL*3600*10000000;
    f.dwLowDateTime=v.LowPart; f.dwHighDateTime=v.HighPart;
    if(FileTimeToSystemTime(&f,&t))
        snprintf(out,20,"%04u-%02u-%02u %02u:%02u",t.wYear,t.wMonth,t.wDay,t.wHour,t.wMinute);
}
static int leg_text(char *out,size_t capacity,const cJSON *d) {
    size_t used=0;
    out[0]=0;
    const cJSON *f;
    cJSON_ArrayForEach(f,get(d,"itinerary")) {
        char start[20],end[20];
        local_time(start,str(f,"departAt")); local_time(end,str(f,"arriveAt"));
        int n=snprintf(out+used,capacity-used,"   %-3s %-7s %s > %s   %s - %s   %s\n",str(f,"airline"),str(f,"flightNumber"),
            str(f,"from"),str(f,"to"),start,end,str(f,"flightStatus"));
        if(n<0 || (size_t)n>=capacity-used) return 0;
        used+=(size_t)n;
    }
    return 1;
}
static void legs(FILE *out,const cJSON *d) {
    char text[4096];
    if(leg_text(text,sizeof(text),d)) fputs(text,out);
}
static int ticket_text(char *out,size_t capacity,const cJSON *d) {
    char route[4096];
    if(!leg_text(route,sizeof(route),d)) return 0;
    char issued[20]; local_time(issued,str(d,"issuedAt"));
    int n=snprintf(out,capacity,"\nATB/1 e-ticket    %s    %s\nPassenger: %s\nBooking: %d   Cabin: %s   Issued: %s (UTC+7)\n"
        "%sPassenger fare: %d VND\nBooking total: %d %s (all passengers)\nAll times UTC+7. Classroom simulation only.\n",
        str(d,"code"),str(d,"status"),str(get(d,"passenger"),"fullName"),
        nval(d,"bookingId"),str(d,"cabin"),issued,route,nval(d,"fareVnd"),
        nval(d,"totalVnd"),str(d,"currency"));
    return n>0 && (size_t)n<capacity;
}
static void ticket(FILE *out,const cJSON *d) {
    char text[8192];
    if(ticket_text(text,sizeof(text),d)) fputs(text,out);
    else puts("Could not format ticket.");
}
static void issued(const cJSON *d) {
    const cJSON *t;
    puts(cJSON_IsTrue(get(d,"currentDetails"))?"Current ticket details":"Tickets at issue - use 8 for current status.");
    cJSON_ArrayForEach(t,get(d,"tickets")) ticket(stdout,t);
}
static void codes(const cJSON *d) {
    const cJSON *v;
    cJSON_ArrayForEach(v,get(d,"ticketCodes")) printf("  %s",v->valuestring);
}
static const char *hint(const char *s) {
    static const char *messages[][2]={
        {"AUTH_REQUIRED","Sign in first (2)."},
        {"INVALID_CREDENTIALS","Check your username and password."},
        {"USER_EXISTS","Choose another username or sign in."},
        {"STATE_CONFLICT","Check login, booking status and departure time."},
        {"BAD_REQUEST","Check the fields, dates, passenger count and spelling."},
        {"SOLD_OUT","Not enough seats. Search again."},
        {"STALE_OFFER","Search again. Offers last five minutes on this connection."},
        {"PRICE_CHANGED","Check your booking and search again to confirm the latest fare."},
        {"FLIGHT_UNAVAILABLE","Check Inbox. Cancel the old hold and search again."},
        {"HOLD_EXPIRED","Your hold expired. Search and hold again."},
        {"NOT_FOUND","Check the code or booking number and account."},
        {"PAYMENT_DECLINED","No charge. Booking unchanged. Try another payment method."},
        {"KEY_REUSE","This key was already used with different details. Check My bookings."},
        {"BUSY","Wait, then retry a pending write with 14."},
        {"INTERNAL_ERROR","Check your booking and contact the operator."},
        {"UNKNOWN_OP","Check the client version."},
        {"UNSUPPORTED_VERSION","Use a compatible client and reconnect."}
    };
    for(size_t i=0;i<sizeof messages/sizeof *messages;i++)
        if(!strcmp(messages[i][0],s)) return messages[i][1];
    return "Check the server log.";
}
static void flights(const cJSON *list,int start,int end,int pax) {
    puts("\nNo.    Group fare      Cabin       Seats   |   Times in Vietnam (UTC+7)");
    for(int i=start;i<end;i++){
        cJSON *o=cJSON_GetArrayItem(list,i);
        int seats=nval(o,"availablePax");
        printf("%2d   %9d VND    %-10s   %2d   %s\n",i+1,nval(o,"totalVnd"),str(o,"cabin"),
               seats,seats<pax?"Not enough seats":"");
        legs(stdout,o);
    }
    if(!end) puts("No flights match this search.");
}
static void show(const cJSON *r) {
    if(!r) return;
    if(!ok(r)) { printf("\n%s - %s\n",str(r,"code"),hint(str(r,"code"))); return; }
    const cJSON *d=get(r,"data"),*row;
    if(get(d,"balanceVnd")) printf("Wallet after this transaction: %d VND\n",nval(d,"balanceVnd"));
    if(get(d,"accountId")) printf("OK - Account %d\n",nval(d,"accountId"));
    else if(get(d,"offers")) flights(get(d,"offers"),0,cJSON_GetArraySize(get(d,"offers")),1);
    else if(get(d,"bookings")) {
        puts("My bookings (oldest first, UTC+7)");
        cJSON_ArrayForEach(row,get(d,"bookings")){
            printf("#%d  %-10s  %-9s  %d VND",nval(row,"bookingId"),str(row,"status"),str(row,"cabin"),nval(row,"totalVnd"));
            codes(row);
            if(cJSON_IsString(get(row,"expiresAt"))) { char t[20]; local_time(t,str(row,"expiresAt")); printf("  Hold until %s",t); }
            puts(""); legs(stdout,row);
        }
        if(!get(d,"bookings")->child) puts("No bookings.");
    } else if(get(d,"items")) {
        cJSON_ArrayForEach(row,get(d,"items")){
            const cJSON *e=get(row,"data");
            char t[20],a[20],b[20],x[20],y[20]; local_time(t,str(row,"createdAt"));
            printf("#%d  %s (UTC+7)  %s  ",nval(row,"id"),t,str(row,"type"));
            if(get(e,"ticketCodes")) { printf("Booking #%d",nval(e,"bookingId")); puts(""); issued(e); }
            else if(get(e,"departAt")) { local_time(a,str(e,"departAt")); printf("%s  %s\n",str(e,"flightNumber"),a); }
            else {
                local_time(a,str(e,"oldDepartAt")); local_time(b,str(e,"newDepartAt"));
                local_time(x,str(e,"oldArriveAt")); local_time(y,str(e,"newArriveAt"));
                printf("%s\n   Was %s - %s\n   Now %s - %s\n",str(e,"flightNumber"),a,x,b,y);
            }
        }
        if(!get(d,"items")->child) puts("No messages.");
    } else if(get(d,"passenger")) ticket(stdout,d);
    else if(get(d,"bookingId")) {
        printf("\nBooking #%d   %s",nval(d,"bookingId"),str(d,"status"));
        if(get(d,"expiresAt")) { char t[20]; local_time(t,str(d,"expiresAt")); printf("   %d VND   Pay before %s (UTC+7)",nval(d,"totalVnd"),t); }
        if(get(d,"deltaVnd")) printf("\nNew total: %d VND   Simulated charge: %d VND",nval(d,"totalVnd"),nval(d,"chargedVnd"));
        if(get(d,"refundVnd")) printf("   Simulated refund: %d VND",nval(d,"refundVnd"));
        if(get(d,"ticketCodes")) { printf("   Tickets:"); codes(d); }
        puts(""); legs(stdout,d);
        if(get(d,"tickets")) issued(d);
    } else puts("OK");
}
