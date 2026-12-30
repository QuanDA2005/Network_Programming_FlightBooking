#include <winsock2.h>
#include <ws2tcpip.h>
#include <objbase.h>
#include <stdio.h>
#include <stdlib.h>
#include <stdint.h>
#include <limits.h>
#include <errno.h>
#include <process.h>
#include <fcntl.h>
#include <io.h>
#include <string.h>
#include "vendor/cJSON.h"

#define FRAME_MAX 65536
#define PENDING "pending-atb.json"
#define PENDING_TEMP "pending-atb.tmp"

typedef struct {
    SOCKET socket;
    int id;
    const char *host;
    int port;
    int trace, gui;
    char account[33];
    HANDLE reader, ready, consumed;
    cJSON *answer;
} Client;

static cJSON *get(const cJSON *node, const char *key) {
    return cJSON_GetObjectItemCaseSensitive(node, key);
}
static const char *str(const cJSON *node, const char *key) {
    const char *value = cJSON_GetStringValue(get(node, key));
    return value ? value : "";
}
static int nval(const cJSON *node, const char *key) {
    cJSON *n=get(node,key);
    return cJSON_IsNumber(n)?n->valueint:0;
}
static void disconnect(Client *c) {
    if(c->reader) {
        shutdown(c->socket,SD_BOTH);
        SetEvent(c->consumed);
        WaitForSingleObject(c->reader,INFINITE);
        CloseHandle(c->reader);
        c->reader=NULL;
    }
    if(c->ready) CloseHandle(c->ready);
    if(c->consumed) CloseHandle(c->consumed);
    c->ready=c->consumed=NULL;
    cJSON_Delete(c->answer); c->answer=NULL;
    if (c->socket != INVALID_SOCKET) closesocket(c->socket);
    c->socket = INVALID_SOCKET;
    c->account[0] = 0;
}
static unsigned __stdcall listen_frames(void *arg);
static int connect_to_server(Client *c) {
    disconnect(c);
    struct sockaddr_in addr = {0};
    addr.sin_family = AF_INET;
    addr.sin_port = htons((unsigned short)c->port);
    if (inet_pton(AF_INET, c->host, &addr.sin_addr) != 1) return 0;
    c->socket = socket(AF_INET, SOCK_STREAM, IPPROTO_TCP);
    if (c->socket == INVALID_SOCKET) return 0;
    if (connect(c->socket,(struct sockaddr *)&addr,sizeof(addr)) != 0) {
        disconnect(c);
        return 0;
    }
    DWORD timeout = 15000;
    setsockopt(c->socket,SOL_SOCKET,SO_RCVTIMEO,(const char *)&timeout,sizeof(timeout));
    setsockopt(c->socket,SOL_SOCKET,SO_SNDTIMEO,(const char *)&timeout,sizeof(timeout));
    c->id=0;
    c->ready=CreateEvent(NULL,FALSE,FALSE,NULL);
    c->consumed=CreateEvent(NULL,FALSE,FALSE,NULL);
    if(c->ready && c->consumed)c->reader=(HANDLE)_beginthreadex(NULL,0,listen_frames,c,0,NULL);
    if(!c->reader){disconnect(c);return 0;}
    return 1;
}
static int transfer(SOCKET s, char *buffer, int length, int writing, ULONGLONG deadline, int *bytes_done) {
    *bytes_done=0;
    while (length>0) {
        ULONGLONG now=GetTickCount64();
        if (now>=deadline) return 0;
        DWORD t=(DWORD)(deadline-now);
        setsockopt(s,SOL_SOCKET,writing?SO_SNDTIMEO:SO_RCVTIMEO,(const char *)&t,sizeof(t));
        int n=writing?send(s,buffer,length,0):recv(s,buffer,length,0);
        if(n<=0) return 0;
        length-=n;
        *bytes_done+=n;
        buffer+=n;
    }
    return 1;
}
static int unique_keys(const cJSON *node, int depth) {
    if(depth>32) return 0;
    const cJSON *a,*b;
    cJSON_ArrayForEach(a,node) {
        if (cJSON_IsObject(node))
            for(b=a->next;b;b=b->next)
                if(strcmp(a->string,b->string)==0) return 0;
        if(!unique_keys(a,depth+1)) return 0;
    }
    return 1;
}
static int valid_reply(cJSON *r, int id) {
    cJSON *version=get(r,"v"), *response=get(r,"id"), *ok=get(r,"ok"), *code=get(r,"code"), *data=get(r,"data");
    return cJSON_IsObject(r) && cJSON_GetArraySize(r)==5 && unique_keys(r,0)
        && cJSON_IsNumber(version) && version->valuedouble==1
        && cJSON_IsNumber(response) && response->valuedouble==id && cJSON_IsBool(ok)
        && cJSON_IsString(code) && cJSON_IsObject(data)
        && (cJSON_IsTrue(ok)==(strcmp(code->valuestring,"OK")==0))
        && (cJSON_IsTrue(ok) || !data->child);
}
static int integer_field(const cJSON *object, const char *name, int minimum) {
    cJSON *value=get(object,name);
    return cJSON_IsNumber(value) && value->valuedouble>=minimum
        && value->valuedouble<=INT_MAX && value->valuedouble==(int)value->valuedouble;
}
static int strings(const cJSON *object, const char *names[], int count) {
    for (int i=0;i<count;i++) if(!cJSON_IsString(get(object,names[i]))) return 0;
    return 1;
}
static int ticket_codes(const cJSON *list) {
    const cJSON *item;
    if(!cJSON_IsArray(list)) return 0;
    cJSON_ArrayForEach(item,list) if(!cJSON_IsString(item)) return 0;
    return 1;
}
static int itinerary(const cJSON *list) {
    const char *names[]={"airline","flightNumber","from","to","departAt","arriveAt","flightStatus"};
    const cJSON *item;
    int count=cJSON_GetArraySize(list);
    if(!cJSON_IsArray(list) || count<1 || count>2) return 0;
    cJSON_ArrayForEach(item,list)
        if(!cJSON_IsObject(item) || !integer_field(item,"flightId",1) || !strings(item,names,7)) return 0;
    return 1;
}
static int valid_success(const char *op,const cJSON *d);
static int valid_issued(const cJSON *d) {
    const cJSON *codes=get(d,"ticketCodes"),*tickets=get(d,"tickets"),*t;
    if(!ticket_codes(codes) || !codes->child || !cJSON_IsArray(tickets)
        || cJSON_GetArraySize(tickets)!=cJSON_GetArraySize(codes)) return 0;
    int i=0;
    cJSON_ArrayForEach(t,tickets) {
        if(!valid_success("GET_TICKET",t) || nval(t,"bookingId")!=nval(d,"bookingId")
            || strcmp(str(t,"code"),cJSON_GetArrayItem(codes,i++)->valuestring)) return 0;
    }
    return 1;
}
static int valid_success(const char *op,const cJSON *d) {
    if(!strcmp(op,"REGISTER") || !strcmp(op,"LOGIN"))
        return integer_field(d,"accountId",1);
    if(!strcmp(op,"LOGOUT")) return !d->child;
    if(!strcmp(op,"SEARCH")) {
        const cJSON *list=get(d,"offers"),*row;
        const char *names[]={"offerId","cabin"};
        if(!cJSON_IsArray(list)) return 0;
        cJSON_ArrayForEach(row,list)
            if(!strings(row,names,2) || !integer_field(row,"totalVnd",0)
                || !integer_field(row,"availablePax",0) || !itinerary(get(row,"itinerary"))) return 0;
        return 1;
    }
    if(!strcmp(op,"LIST_BOOKINGS")) {
        const cJSON *list=get(d,"bookings"),*row;
        const char *names[]={"status","cabin"};
        if(!cJSON_IsArray(list)) return 0;
        cJSON_ArrayForEach(row,list)
            if(!strings(row,names,2) || !integer_field(row,"bookingId",1) || !integer_field(row,"totalVnd",0)
                || !ticket_codes(get(row,"ticketCodes")) || !itinerary(get(row,"itinerary"))
                || !(cJSON_IsString(get(row,"expiresAt")) || cJSON_IsNull(get(row,"expiresAt")))) return 0;
        return 1;
    }
    if(!strcmp(op,"GET_INBOX")) {
        const cJSON *list=get(d,"items"),*row;
        const char *names[]={"type","createdAt"};
        if(!cJSON_IsArray(list)) return 0;
        cJSON_ArrayForEach(row,list) {
            const cJSON *data=get(row,"data");
            if(!strings(row,names,2) || !integer_field(row,"id",1) || !cJSON_IsObject(data)) return 0;
            const char *kind=str(row,"type");
            if(!strcmp(kind,"TICKET_ISSUED")) {
                if(!integer_field(data,"bookingId",1) || !valid_issued(data)) return 0;
            } else {
                const char *times[]={"oldDepartAt","oldArriveAt","newDepartAt","newArriveAt"};
                if(!integer_field(data,"flightId",1) || !cJSON_IsString(get(data,"flightNumber"))) return 0;
                if(!strcmp(kind,"FLIGHT_CANCELLED")) {
                    if(!cJSON_IsString(get(data,"departAt"))) return 0;
                } else if((strcmp(kind,"DELAY") && strcmp(kind,"SCHEDULE_CHANGED")) || !strings(data,times,4)) return 0;
            }
        }
        return 1;
    }
    if(!integer_field(d,"bookingId",1) || !cJSON_IsString(get(d,"status"))) return 0;
    if(!strcmp(op,"HOLD")) return integer_field(d,"totalVnd",0) && cJSON_IsString(get(d,"expiresAt"));
    if(!strcmp(op,"PAY")) return valid_issued(d);
    if(!strcmp(op,"CHANGE")) return ticket_codes(get(d,"ticketCodes")) && itinerary(get(d,"itinerary"));
    if(!strcmp(op,"CANCEL")) return integer_field(d,"refundVnd",0);
    if(!strcmp(op,"GET_TICKET")) {
        const char *names[]={"code","cabin","currency","issuedAt"};
        const cJSON *passenger=get(d,"passenger");
        return strings(d,names,4) && cJSON_IsObject(passenger) && cJSON_IsString(get(passenger,"fullName"))
            && integer_field(d,"totalVnd",0) && integer_field(d,"fareVnd",0) && itinerary(get(d,"itinerary"));
    }
    return 0;
}
static FILE *trace_file;
static SRWLOCK trace_lock=SRWLOCK_INIT;
static void print_frame(const char *direction,const uint32_t *header,int header_bytes,const char *body,size_t size) {
    AcquireSRWLockExclusive(&trace_lock);
    const unsigned char *bytes=(const unsigned char *)header;
    fprintf(trace_file,"\nATB %s conn=0 header=",direction);
    for(int i=0;i<header_bytes;i++) fprintf(trace_file,"%s%02X",i?" ":"",bytes[i]);
    fprintf(trace_file," bytes=%lu\n",(unsigned long)size);
    if(size) fwrite(body,1,size,trace_file);
    fputs("\nEND ATB\n",trace_file);
    fflush(trace_file);
    ReleaseSRWLockExclusive(&trace_lock);
}
// A single reader owns recv(). Normal replies go to the waiting call.
// Unsolicited flight events go straight to the terminal or the GUI event pipe.
static cJSON *read_frame(Client *c){
    uint32_t len;
    int transferred=0;
    cJSON *reply=NULL;
    fd_set set;
    FD_ZERO(&set); FD_SET(c->socket,&set);
    if(select(0,&set,NULL,NULL,NULL)<=0)return NULL;
        ULONGLONG read_deadline=GetTickCount64()+15000;
        if(transfer(c->socket,(char *)&len,4,0,read_deadline,&transferred)) {
            uint32_t length=ntohl(len);
            if(length>0 && length<=FRAME_MAX) {
                char bytes[FRAME_MAX+1];
                if(transfer(c->socket,bytes,(int)length,0,read_deadline,&transferred)) {
                    if(c->trace) print_frame("RX",&len,4,bytes,length);
                    if(!memchr(bytes,0,length)
                            && MultiByteToWideChar(CP_UTF8,MB_ERR_INVALID_CHARS,bytes,(int)length,NULL,0)>0) {
                        bytes[length]=0;
                        reply=cJSON_ParseWithLengthOpts(bytes,length+1,NULL,1);
                    }
                } else if(c->trace) print_frame("RX_PARTIAL",&len,4,bytes,(size_t)transferred);
            } else if(c->trace) print_frame("RX_PARTIAL",&len,4,NULL,0);
        } else if(c->trace && transferred) print_frame("RX_PARTIAL",&len,transferred,NULL,0);
    return reply;
}
static unsigned __stdcall listen_frames(void *arg){
    Client *c=arg;
    for(;;){
        cJSON *r=read_frame(c);
        if(!r)break;
        if(get(r,"event")){
            const char *kind=str(r,"event");
            cJSON *d=get(r,"data");
            int cancel=!strcmp(kind,"FLIGHT_CANCELLED");
            if(!unique_keys(r,0) || nval(r,"v")!=1 || get(r,"id") || !integer_field(r,"eventId",1)
               || !integer_field(d,"flightId",1) || !*str(d,"flightNumber")
               || (!cancel && strcmp(kind,"DELAY") && strcmp(kind,"SCHEDULE_CHANGED"))
               || (cancel?!*str(d,"departAt"):(!*str(d,"newDepartAt") || !*str(d,"oldDepartAt")))){
                cJSON_Delete(r);break;
            }
            if(c->gui){
                char *json=cJSON_PrintUnformatted(r);
                if(json){fprintf(stderr,"PUSH %s\n",json);fflush(stderr);cJSON_free(json);}
            }else{
                printf("\n[FLIGHT ALERT #%d] %s  %s  %s%s%s  (UTC)  |  Inbox: 11\n",
                    nval(r,"eventId"),str(d,"flightNumber"),kind,str(d,cancel?"departAt":"oldDepartAt"),
                    cancel?"":" -> ",cancel?"":str(d,"newDepartAt"));
                fflush(stdout);
            }
            cJSON_Delete(r);
            continue;
        }
        c->answer=r;
        SetEvent(c->ready);
        if(WaitForSingleObject(c->consumed,16000)!=WAIT_OBJECT_0)break;
    }
    SetEvent(c->ready);
    return 0;
}
static cJSON *call(Client *c,const char *op,const cJSON *data) {
    if (c->socket==INVALID_SOCKET || c->id==INT_MAX) return NULL;
    int id=++c->id;
    cJSON *message=cJSON_CreateObject();
    cJSON_AddNumberToObject(message,"v",1);
    cJSON_AddNumberToObject(message,"id",id);
    cJSON_AddStringToObject(message,"op",op);
    cJSON_AddItemToObject(message,"data",cJSON_Duplicate(data,1));
    char *json=cJSON_PrintUnformatted(message);
    cJSON_Delete(message);
    if(!json) return NULL;
    size_t size=strlen(json);
    uint32_t len=htonl((uint32_t)size);
    int transferred=0;
    int sent=0;
    if(size>0 && size<=FRAME_MAX) {
        if(c->trace) print_frame("TX",&len,4,json,size);
        ULONGLONG send_deadline=GetTickCount64()+15000;
        sent=transfer(c->socket,(char *)&len,4,1,send_deadline,&transferred)
            && transfer(c->socket,json,(int)size,1,send_deadline,&transferred);
    }
    cJSON_free(json);
    cJSON *reply=NULL;
    if(sent && WaitForSingleObject(c->ready,15500)==WAIT_OBJECT_0) {
        reply=c->answer;
        c->answer=NULL;
        SetEvent(c->consumed);
    }
    if(valid_reply(reply,id) && (!cJSON_IsTrue(get(reply,"ok")) || valid_success(op,get(reply,"data")))) return reply;
    cJSON_Delete(reply);
    disconnect(c);
    fputs("No valid reply. Reconnect and sign in. A pending write can be retried.\n",stderr);
    return NULL;
}
static int ok(const cJSON *reply) { return cJSON_IsTrue(get(reply,"ok")); }
#include "display.h"
#include "pdf.h"
static int save_pending(Client *c,const char *op,const cJSON *data) {
    cJSON *root=cJSON_CreateObject();
    cJSON_AddStringToObject(root,"host",c->host);
    cJSON_AddNumberToObject(root,"port",c->port);
    cJSON_AddStringToObject(root,"account",c->account);
    cJSON_AddStringToObject(root,"op",op);
    cJSON_AddItemToObject(root,"data",cJSON_Duplicate(data,1));
    char *json=cJSON_PrintUnformatted(root);
    cJSON_Delete(root);
    if(!json) return 0;
    FILE *f=fopen(PENDING_TEMP,"wb");
    if(!f) { cJSON_free(json); return 0; }
    int good=fputs(json,f)>=0;
    good=fclose(f)==0 && good;
    cJSON_free(json);
    if(!good) return 0;
    return MoveFileExA(PENDING_TEMP,PENDING,MOVEFILE_REPLACE_EXISTING|MOVEFILE_WRITE_THROUGH)!=0;
}
static cJSON *retry(Client *c) {
    if(!c->account[0]) { puts("Sign in with the original account first."); return NULL; }
    FILE *f=fopen(PENDING,"rb");
    if(!f) { puts("No pending write."); return NULL; }
    char bytes[FRAME_MAX+1];
    size_t n=fread(bytes,1,FRAME_MAX,f);
    int good=!ferror(f) && fgetc(f)==EOF;
    fclose(f); bytes[n]=0;
    cJSON *saved=good?cJSON_ParseWithLengthOpts(bytes,n+1,NULL,1):NULL;
    const char *op=str(saved,"op");
    cJSON *data=get(saved,"data");
    int known=!strcmp(op,"HOLD") || !strcmp(op,"PAY") || !strcmp(op,"CHANGE") || !strcmp(op,"CANCEL");
    cJSON *r=NULL;
    if(known && cJSON_IsObject(data) && !strcmp(c->host,str(saved,"host"))
            && c->port==nval(saved,"port") && !strcmp(c->account,str(saved,"account")))
        r=call(c,op,data);
    else if(!c->gui) puts("Pending write belongs to another account/server or the file is invalid.");
    if(r && strcmp(str(r,"code"),"BUSY")) remove(PENDING);
    cJSON_Delete(saved);
    return r;
}
static void key(char out[37]) {
    GUID g;
    if(CoCreateGuid(&g)!=S_OK) { fputs("Cannot create a key.\n",stderr); exit(1); }
    snprintf(out,37,"%08lx-%04x-%04x-%02x%02x-%02x%02x%02x%02x%02x%02x",
             (unsigned long)g.Data1,g.Data2,g.Data3,g.Data4[0],g.Data4[1],g.Data4[2],g.Data4[3],
             g.Data4[4],g.Data4[5],g.Data4[6],g.Data4[7]);
}
static cJSON *write_command(Client *c,const char *op,cJSON *data) {
    if(!c->account[0]) { puts("Sign in first."); return NULL; }
    if(GetFileAttributesA(PENDING)!=INVALID_FILE_ATTRIBUTES) {
        puts("Use the retry option for the existing pending write first."); return NULL;
    }
    char id[37]; key(id);
    cJSON_AddStringToObject(data,"key",id);
    if(!save_pending(c,op,data)) { if(!c->gui) puts("Cannot save the pending write. Request not sent."); return NULL; }
    cJSON *r=call(c,op,data);
    if(r && strcmp(str(r,"code"),"BUSY")) remove(PENDING);
    return r;
}

static cJSON *auth(Client *c,const char *op,const char *user,const char *password,const char *email) {
    cJSON *d=cJSON_CreateObject();
    cJSON_AddStringToObject(d,"username",user);
    cJSON_AddStringToObject(d,"password",password);
    if(email && *email)cJSON_AddStringToObject(d,"email",email);
    if(!strcmp(op,"LOGIN"))cJSON_AddTrueToObject(d,"push");
    cJSON *r=call(c,op,d);
    if(ok(r) && !strcmp(op,"LOGIN")) snprintf(c->account,sizeof(c->account),"%s",user);
    cJSON_Delete(d);
    return r;
}
static cJSON *search_data(const char *from,const char *to,const char *date,const char *back,int pax,
                          const char *cabin,const char *sort) {
    cJSON *d=cJSON_CreateObject();
    cJSON_AddStringToObject(d,"from",from); cJSON_AddStringToObject(d,"to",to);
    cJSON_AddStringToObject(d,"departDate",date);
    if(*back) cJSON_AddStringToObject(d,"returnDate",back);
    cJSON_AddNumberToObject(d,"pax",pax);
    cJSON_AddStringToObject(d,"cabin",cabin); cJSON_AddStringToObject(d,"sort",sort);
    return d;
}
static void line(const char *prompt,char *out,size_t size) {
    printf("%s",prompt); fflush(stdout);
    if(!fgets(out,(int)size,stdin)) exit(0);
    if(!strchr(out,'\n') && !feof(stdin)) {
        int v; while((v=getchar())!='\n' && v!=EOF) {}
        puts("Input too long."); out[0]=0; return;
    }
    out[strcspn(out,"\r\n")]=0;
}
static int number(const char *prompt) {
    char buf[40]; line(prompt,buf,sizeof(buf));
    if(!*buf) return 0;
    char *end; errno=0;
    long value=strtol(buf,&end,10);
    if(errno || *end || value<0 || value>INT_MAX) { puts("Enter a valid number."); return -1; }
    return (int)value;
}
#include "selection.h"
static void payment_options(cJSON *d) {
    char a[64],b[64];
    line("Method [1 Card] / 2 Wallet: ",a,sizeof(a));
    if(!strcmp(a,"1")) strcpy(a,"MOCK_CARD");
    if(!strcmp(a,"2")) strcpy(a,"MOCK_WALLET");
    line("Simulation [1 Approve] / 2 Decline: ",b,sizeof(b));
    if(!strcmp(b,"1")) strcpy(b,"APPROVE");
    if(!strcmp(b,"2")) strcpy(b,"DECLINE");
    cJSON_AddStringToObject(d,"method",*a?a:"MOCK_CARD"); cJSON_AddStringToObject(d,"scenario",*b?b:"APPROVE");
}

static void interactive(Client *c) {
    puts("Search examples: HAN > SGN 2030-01-15 (return 2030-01-20)");
    puts("HAN > DAD 2030-01-17 | SGN > DAD 2030-01-18");
    for (;;) {
        printf("\nATB / %s   %s:%d   %s\n",c->account[0]?c->account:"Guest",c->host,c->port,
               c->socket==INVALID_SOCKET?"Offline":"Connected");
        puts("1 Register     2 Login           3 Search      4 Cycle offers");
        puts("5 Hold seats   6 Pay             7 My bookings 8 View/print ticket");
        puts("9 Change       10 Cancel         11 Inbox      12 Logout");
        puts("13 Reconnect   14 Retry pending write   15 Compare flights   0 Exit");
        int choice=number("> ");
        if(!choice) return;
        if(choice==13) { clear_results(); puts(connect_to_server(c)?"Connected. Sign in again.":"Could not connect."); continue; }
        if(c->socket==INVALID_SOCKET) { puts("Use 13 to reconnect."); continue; }
        if(choice==14) { cJSON *r=retry(c); show(r); cJSON_Delete(r); continue; }
        if(choice==1 || choice==2) {
            char user[64],pass[520];
            line("Username (3-32 lowercase letters, digits or _): ",user,sizeof(user));
            line("Password (12-128 characters): ",pass,sizeof(pass));
            char email[512]={0};
            if(choice==1)line("Your email for tickets and alerts (visible in trace, Enter to skip): ",email,sizeof(email));
            cJSON *r=auth(c,choice==1?"REGISTER":"LOGIN",user,pass,email);
            show(r);
            if(ok(r)) puts(choice==1?"Registered. Use 2 to sign in.":"Signed in.");
            if(!strcmp(str(r,"code"),"BAD_REQUEST"))
                puts("Check the username, password length and optional email. Use a demo password when trace is on.");
            cJSON_Delete(r);
            SecureZeroMemory(pass,sizeof(pass)); continue;
        }
        char a[80],b[80],date[32],back[32],name[330],cabin[24],sort[24];
        cJSON *d=cJSON_CreateObject(),*r=NULL;
        switch(choice) {
            case 3:
                line("From [HAN]: ",a,sizeof(a)); line("To [SGN]: ",b,sizeof(b));
                line("Departure [2030-01-15]: ",date,sizeof(date)); line("Return date (blank for one-way): ",back,sizeof(back));
                char countText[12];
                line("Passengers [1-6, default 1]: ",countText,sizeof(countText));
                int pax=!*countText?1:(strlen(countText)==1 && *countText>='1' && *countText<='6'?*countText-'0':0);
                line("Cabin [ECONOMY] or BUSINESS: ",cabin,sizeof(cabin)); line("Sort [PRICE] or DEPARTURE: ",sort,sizeof(sort));
                cJSON_Delete(d);
                d=search_data(*a?a:"HAN",*b?b:"SGN",*date?date:"2030-01-15",back,pax,
                              *cabin?cabin:"ECONOMY",*sort?sort:"PRICE");
                search_all(c,d); break;
            case 4: page_view(); break;
            case 15: compare_offers(); cJSON_Delete(d); continue;
            case 5: {
                if(!choose(d)) break;
                int count=group_size;
                cJSON *list=cJSON_AddArrayToObject(d,"passengers");
                for(int i=0;i<count;i++) {
                    printf("Passenger %d of %d  ",i+1,count); line("Full name: ",name,sizeof(name));
                    cJSON *person=cJSON_CreateObject(); cJSON_AddStringToObject(person,"fullName",name);
                    cJSON_AddItemToArray(list,person);
                }
                r=write_command(c,"HOLD",d); break;
            }
            case 6:
                cJSON_AddNumberToObject(d,"bookingId",number("Booking ID: "));
                payment_options(d);
                r=write_command(c,"PAY",d); break;
            case 7: case 11:
                history(c,choice==11); break;
            case 8:
                line("Ticket code: ",a,sizeof(a)); cJSON_AddStringToObject(d,"code",a);
                r=call(c,"GET_TICKET",d);
                if(ok(r)) {
                    show(r);
                    line("Print ticket? [y/N]: ",b,sizeof(b));
                    if(!stricmp(b,"y")) print_ticket(get(r,"data"));
                    cJSON_Delete(r); r=NULL;
                }
                break;
            case 9: case 10:
                cJSON_AddNumberToObject(d,"bookingId",number("Booking ID: "));
                if(choice==9) {
                    if(!choose(d) || !confirm_change(c,d)) break;
                    if(nval(d,"deltaVnd")>0) {
                        payment_options(d);
                        r=write_command(c,"PAY",d);
                        break;
                    }
                }
                r=write_command(c,choice==9?"CHANGE":"CANCEL",d); break;
            case 12:
                r=call(c,"LOGOUT",d);
                if(ok(r)) { c->account[0]=0; clear_results(); }
                break;
            default: puts("Choose an item from the menu.");
        }
        show(r); cJSON_Delete(r); cJSON_Delete(d);
    }
}
static cJSON *demo_call(Client *c,const char *op,cJSON *data,int write) {
    printf("\n%s\n",op);
    cJSON *r=write?write_command(c,op,data):call(c,op,data);
    cJSON_Delete(data);
    show(r);
    if(!ok(r)) { cJSON_Delete(r); fputs("Demo command failed.\n",stderr); exit(2); }
    return r;
}
static void demo(Client *c) {
    char username[33],identifier[37],offer[65],code[65];
    key(identifier); snprintf(username,sizeof(username),"demo_%.8s",identifier);
    cJSON *r=auth(c,"REGISTER",username,"ProtocolDemo123!",NULL);
    if(!ok(r)) exit(2);
    cJSON_Delete(r);
    r=auth(c,"LOGIN",username,"ProtocolDemo123!",NULL);
    if(!ok(r)) exit(2);
    cJSON_Delete(r);
    r=demo_call(c,"SEARCH",search_data("HAN","SGN","2030-01-15","",1,"ECONOMY","PRICE"),0);
    offer[0]=0;
    {
        cJSON *item;
        cJSON_ArrayForEach(item,get(get(r,"data"),"offers"))
            if(nval(item,"availablePax")>0) { snprintf(offer,sizeof(offer),"%s",str(item,"offerId")); break; }
    }
    cJSON_Delete(r);
    if(!*offer) { puts("No seats left for the demo."); exit(2); }
    cJSON *d=cJSON_CreateObject(); cJSON_AddStringToObject(d,"offerId",offer);
    cJSON *names=cJSON_AddArrayToObject(d,"passengers");
    cJSON *person=cJSON_CreateObject(); cJSON_AddStringToObject(person,"fullName","Nguyễn An");
    cJSON_AddItemToArray(names,person);
    r=demo_call(c,"HOLD",d,1); int id=nval(get(r,"data"),"bookingId"); cJSON_Delete(r);
    d=cJSON_CreateObject(); cJSON_AddNumberToObject(d,"bookingId",id);
    cJSON_AddStringToObject(d,"method","MOCK_CARD"); cJSON_AddStringToObject(d,"scenario","APPROVE");
    r=demo_call(c,"PAY",d,1);
    const char *ticket=cJSON_GetStringValue(cJSON_GetArrayItem(get(get(r,"data"),"ticketCodes"),0));
    if(!ticket) exit(2);
    snprintf(code,sizeof(code),"%s",ticket); cJSON_Delete(r);
    d=cJSON_CreateObject(); cJSON_AddStringToObject(d,"code",code);
    cJSON_Delete(demo_call(c,"GET_TICKET",d,0));
    cJSON_Delete(demo_call(c,"GET_INBOX",cJSON_CreateObject(),0));
    d=cJSON_CreateObject(); cJSON_AddNumberToObject(d,"bookingId",id);
    cJSON_Delete(demo_call(c,"CANCEL",d,1));
    cJSON_Delete(demo_call(c,"LOGOUT",cJSON_CreateObject(),0));
    puts("DEMO OK");
}
#include "bridge.h"
int main(int argc,char **argv) {

    Client c={.socket=INVALID_SOCKET,.host=argc>1?argv[1]:"127.0.0.1",.port=argc>2?atoi(argv[2]):5050};
    WSADATA w;
    if (c.port<1 || c.port>65535 || WSAStartup(MAKEWORD(2,2),&w)!=0) return 1;
    SetConsoleOutputCP(CP_UTF8);
    SetConsoleCP(CP_UTF8);

    int automatic=0,file_mode=0,gui=0;
    trace_file=stdout;
    for(int i=3;i<argc;i++) {
        if(!strcmp(argv[i],"--gui")) gui=file_mode=1;
        if(!strcmp(argv[i],"--demo")) automatic=1;
        if(!strcmp(argv[i],"--log")) file_mode=1;
        if(!strcmp(argv[i],"--trace")) c.trace=1;
    }
    if(automatic) c.trace=1;
    if(file_mode){
        trace_file=fopen("client.log","ab");
        if(!trace_file) { perror("client.log"); return 1; }
        c.trace=1;
        if(!gui) puts("Raw frames go to client.log. Use demo credentials only. Payments are simulated.");
    }
    if(c.trace && !file_mode && _setmode(_fileno(stdout),_O_BINARY)==-1) {
        disconnect(&c);
        WSACleanup();
        return 1;
    }
    c.gui=gui;
    if(!connect_to_server(&c)) { WSACleanup(); fputs("Cannot connect. Start the server first.\n",stderr); return 1; }
    if(gui) bridge(&c); else if(automatic) demo(&c); else interactive(&c);
    clear_results(); if(file_mode) fclose(trace_file);
    disconnect(&c); WSACleanup(); return 0;
}

