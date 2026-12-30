/* Private stdin/stdout pipe. Only call() sends frames to the ATB server.
   Keep local diagnostics on stderr so the pipe carries one result per line. */
static void bridge(Client *c) {
    char linebuf[FRAME_MAX+2];
    puts("READY"); fflush(stdout);
    while(fgets(linebuf,sizeof linebuf,stdin)){
        cJSON *job=cJSON_Parse(linebuf),*d=get(job,"data"),*r=NULL;
        const char *op=str(job,"op");
        const char *reason="Invalid local command.";
        if(cJSON_IsObject(d)){
            if(!strcmp(op,"RETRY")){
                if(!*c->account) reason="Sign in first.";
                else if(GetFileAttributesA(PENDING)==INVALID_FILE_ATTRIBUTES) reason="No pending request.";
                else { r=retry(c); reason="Check the original account and server."; }
            } else if(!strcmp(op,"REGISTER") || !strcmp(op,"LOGIN"))
                r=auth(c,op,str(d,"username"),str(d,"password"),str(d,"email"));
            else if(!strcmp(op,"HOLD") || !strcmp(op,"PAY") || !strcmp(op,"CHANGE") || !strcmp(op,"CANCEL")){
                if(!*c->account) reason="Sign in before booking.";
                else if(GetFileAttributesA(PENDING)!=INVALID_FILE_ATTRIBUTES) reason="Retry the pending request first.";
                else { r=write_command(c,op,d); reason="Could not save pending request."; }
            } else {
                r=call(c,op,d);
                if(ok(r) && !strcmp(op,"LOGOUT")) c->account[0]=0;
            }
        }
        if(!r){
            r=cJSON_CreateObject();
            cJSON_AddStringToObject(r,"local",c->socket==INVALID_SOCKET?"Connection lost. Reconnect, sign in and check pending requests.":reason);
        }
        char *s=cJSON_PrintUnformatted(r);
        if(s) { puts(s); fflush(stdout); cJSON_free(s); }
        cJSON_Delete(r); cJSON_Delete(job);
        if(c->socket==INVALID_SOCKET) break;
    }
}
