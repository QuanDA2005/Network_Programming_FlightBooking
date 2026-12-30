static cJSON *results;
static int page,group_size;
static void clear_results(void) { cJSON_Delete(results); results=NULL; page=0; }
static void page_view(void){
    int n=cJSON_GetArraySize(results);
    if(!n){puts("No results. Use 3 to search.");return;}
    int size=5;
    CONSOLE_SCREEN_BUFFER_INFO info;
    if(GetConsoleScreenBufferInfo(GetStdHandle(STD_OUTPUT_HANDLE),&info)){
        int fit=(info.srWindow.Bottom-info.srWindow.Top-10)/3;
        if(fit>0) size=fit;
    }
    if(page>=n) page=0;
    int end=page+size<n?page+size:n;
    flights(results,page,end,group_size);
    printf("Offers %d-%d of %d for %d passenger(s). 4: cycle pages  5: hold  9: change  15: compare\n",page+1,end,n,group_size);
    page=end;
}
static void search_all(Client *c,cJSON *d) {
    clear_results();
    group_size=nval(d,"pax");
    cJSON *r=call(c,"SEARCH",d);
    if(ok(r)){
        results=cJSON_DetachItemFromObjectCaseSensitive(get(r,"data"),"offers");
        page_view();
    } else show(r);
    cJSON_Delete(r);
}
static long long utc_minutes(const char *iso){
    SYSTEMTIME t={0};FILETIME ft;ULARGE_INTEGER u;
    int y,m,d,h,min;
    if(sscanf(iso,"%d-%d-%dT%d:%d",&y,&m,&d,&h,&min)!=5)return -1;
    t.wYear=y;t.wMonth=m;t.wDay=d;t.wHour=h;t.wMinute=min;
    if(!SystemTimeToFileTime(&t,&ft))return -1;
    u.LowPart=ft.dwLowDateTime;u.HighPart=ft.dwHighDateTime;
    return (long long)(u.QuadPart/600000000ULL);
}
static void compare_offers(void){
    int n=cJSON_GetArraySize(results),ids[3],low=INT_MAX;
    if(n<2){puts("Use 3 to find at least two options first.");return;}
    int count=number("Compare how many offers (2 or 3)? ");
    if(count<2||count>3||count>n){puts("Choose 2 or 3 available options.");return;}
    for(int i=0;i<count;i++){
        ids[i]=number("Offer number from latest search: ");
        if(ids[i]<1||ids[i]>n){puts("Invalid offer number.");return;}
        for(int j=0;j<i;j++)if(ids[j]==ids[i]){puts("Choose distinct offers.");return;}
        int cost=nval(cJSON_GetArrayItem(results,ids[i]-1),"totalVnd");
        if(cost<low)low=cost;
    }
    printf("\nCOMPARE   %d traveler(s)   VND   UTC+7   Last search\n",group_size);
    puts("No.   Total        Per person   Difference     Seats  Class");
    for(int i=0;i<count;i++){
        const cJSON *o=cJSON_GetArrayItem(results,ids[i]-1),*f;
        int total=nval(o,"totalVnd"),seats=nval(o,"availablePax");
        printf("%3d   %-12d %-12d %+10d     %5d  %s%s%s\n",ids[i],total,total/group_size,
            total-low,seats,str(o,"cabin"),total==low?"  LOWEST":"",seats<group_size?"  NOT ENOUGH SEATS":"");
        int leg=0;
        cJSON_ArrayForEach(f,get(o,"itinerary")){
            char start[20],end[20];
            local_time(start,str(f,"departAt"));local_time(end,str(f,"arriveAt"));
            int mins=(int)(utc_minutes(str(f,"arriveAt"))-utc_minutes(str(f,"departAt")));
            printf("  %s  %s %s  %s %s > %s %s  %dh %02dm  %s\n",leg++?"Return":"Outbound",
                str(f,"airline"),str(f,"flightNumber"),str(f,"from"),start,str(f,"to"),end,
                mins/60,mins%60,str(f,"flightStatus"));
        }
    }
    puts("5: hold or 9: change using the original offer number.");
}
static int selected_total;
static int choose(cJSON *d) {
    if(!cJSON_GetArraySize(results)) { puts("Use 3 to find flights first."); return 0; }
    int i=number("Offer number from your latest search: ");
    cJSON *o=i>0?cJSON_GetArrayItem(results,i-1):NULL;
    if(!o) { puts("Choose a number from the search results."); return 0; }
    selected_total=nval(o,"totalVnd");
    cJSON_AddStringToObject(d,"offerId",str(o,"offerId"));
    return 1;
}
static int confirm_change(Client *c,cJSON *d){
    int id=nval(d,"bookingId"),old=-1,count=0;
    cJSON *query=cJSON_CreateObject();
    cJSON *r=call(c,"LIST_BOOKINGS",query);
    cJSON_Delete(query);
    if(!ok(r)){show(r);cJSON_Delete(r);return 0;}
    cJSON *row;
    cJSON_ArrayForEach(row,get(get(r,"data"),"bookings")){
        if(nval(row,"bookingId")!=id)continue;
        old=nval(row,"totalVnd");count=cJSON_GetArraySize(get(row,"ticketCodes"));break;
    }
    cJSON_Delete(r);
    if(old<0){puts("Booking not found.");return 0;}
    int delta=selected_total-old;
    cJSON_AddNumberToObject(d,"deltaVnd",delta);
    printf("Old total: %d VND   New total: %d VND   %s: %d VND (simulated)\n",
        old,selected_total,delta<0?"Refund":"Extra payment",abs(delta));
    if(count!=group_size){
        puts("Enter the full new group. Old tickets will be void.");
        cJSON *group=cJSON_AddArrayToObject(d,"passengers");
        for(int i=0;i<group_size;i++){
            char name[330];printf("Passenger %d of %d  ",i+1,group_size);
            line("Full name: ",name,sizeof(name));
            cJSON *p=cJSON_CreateObject();cJSON_AddStringToObject(p,"fullName",name);
            cJSON_AddItemToArray(group,p);
        }
    }
    char yes[12];line("Confirm change [y/N]: ",yes,sizeof(yes));
    return !stricmp(yes,"y");
}
static void history(Client *c,int inbox) {
    cJSON *d=cJSON_CreateObject();
    cJSON *r=call(c,inbox?"GET_INBOX":"LIST_BOOKINGS",d);
    cJSON_Delete(d);
    show(r);
    cJSON_Delete(r);
}
