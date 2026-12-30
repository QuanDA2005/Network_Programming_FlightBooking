#include <commdlg.h>
static void print_ticket(const cJSON *ticket_data){
    char utf8[8192];
    wchar_t text[8192];
    if(!ticket_text(utf8,sizeof(utf8),ticket_data) ||
       !MultiByteToWideChar(CP_UTF8,MB_ERR_INVALID_CHARS,utf8,-1,text,8192)){
        puts("Could not format ticket.");return;
    }
    PRINTDLGW dlg={0};
    dlg.lStructSize=sizeof(dlg);
    dlg.hwndOwner=GetConsoleWindow();
    dlg.Flags=PD_RETURNDC|PD_NOSELECTION|PD_NOPAGENUMS|PD_HIDEPRINTTOFILE|PD_USEDEVMODECOPIESANDCOLLATE;
    dlg.nCopies=1;
    BOOL chosen=PrintDlgW(&dlg);
    DWORD err=chosen?0:CommDlgExtendedError();
    if(dlg.hDevMode) GlobalFree(dlg.hDevMode);
    if(dlg.hDevNames) GlobalFree(dlg.hDevNames);
    HDC dc=dlg.hDC;
    if(!chosen || !dc){
        if(dc) DeleteDC(dc);
        puts(err?"Printer unavailable. Check Windows printers.":"Print cancelled.");
        return;
    }
    DOCINFOW job={0};
    job.cbSize=sizeof(job);job.lpszDocName=L"ATB ticket";
    int x=GetDeviceCaps(dc,LOGPIXELSX)/2, y=GetDeviceCaps(dc,LOGPIXELSY)/2;
    RECT area={x,y,GetDeviceCaps(dc,HORZRES)-x,GetDeviceCaps(dc,VERTRES)-y};
    HFONT font=CreateFontW(-MulDiv(12,GetDeviceCaps(dc,LOGPIXELSY),72),0,0,0,FW_NORMAL,
        0,0,0,DEFAULT_CHARSET,0,0,0,0,L"Segoe UI");
    int success=0;
    if(font && StartDocW(dc,&job)>0){
        if(StartPage(dc)>0){
            HGDIOBJ old=SelectObject(dc,font);
            SetTextColor(dc,RGB(18,46,73));
            int height=DrawTextW(dc,text,-1,&area,DT_LEFT|DT_WORDBREAK|DT_NOPREFIX);
            SelectObject(dc,old);
            if(height>0 && EndPage(dc)>0)success=EndDoc(dc)>0;
        }
        if(!success)AbortDoc(dc);
    }
    if(font)DeleteObject(font);
    DeleteDC(dc);
    puts(success?"Ticket sent to printer.":"Print failed or cancelled.");
}
