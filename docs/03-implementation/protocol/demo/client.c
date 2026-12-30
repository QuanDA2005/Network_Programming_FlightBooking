#include <winsock2.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

static int write_all(SOCKET socket, const char *bytes, int remaining) {
    while (remaining > 0) {
        int count = send(socket, bytes, remaining, 0);
        if (count <= 0) return 0;
        bytes += count;
        remaining -= count;
    }
    return 1;
}

static int read_all(SOCKET socket, char *bytes, int remaining) {
    while (remaining > 0) {
        int count = recv(socket, bytes, remaining, 0);
        if (count <= 0) return 0;
        bytes += count;
        remaining -= count;
    }
    return 1;
}

static int exchange(SOCKET socket, const char *body) {
    int size = (int) strlen(body);
    uint32_t header = htonl((uint32_t) size);
    const char *bytes = (const char *) &header;
    char reply[65536];
    if (!write_all(socket, bytes, 2) || !write_all(socket, bytes + 2, 2)
            || !write_all(socket, body, size / 2)
            || !write_all(socket, body + size / 2, size - size / 2)
            || !read_all(socket, (char *) &header, 4)) return 0;
    uint32_t length = ntohl(header);
    if (length < 1 || length > sizeof(reply) || !read_all(socket, reply, (int) length)) return 0;
    fwrite(reply, 1, length, stdout);
    puts("");
    return 1;
}

int main(int argc, char **argv) {
    int port = argc > 1 ? atoi(argv[1]) : 5050;
    WSADATA ws;
    if (port < 1 || port > 65535 || WSAStartup(MAKEWORD(2, 2), &ws)) return 1;
    SOCKET s = socket(AF_INET, SOCK_STREAM, IPPROTO_TCP);
    if (s == INVALID_SOCKET) { WSACleanup(); return 1; }
    struct sockaddr_in address = {0};
    address.sin_family = AF_INET;
    address.sin_port = htons((unsigned short) port);
    address.sin_addr.s_addr = htonl(INADDR_LOOPBACK);
    DWORD timeout = 5000;
    setsockopt(s, SOL_SOCKET, SO_RCVTIMEO, (const char *) &timeout, sizeof(timeout));
    int ok = connect(s, (struct sockaddr *) &address, sizeof(address)) == 0
            && exchange(s, "{\"v\":1,\"id\":1,\"op\":\"LOGIN\",\"data\":"
                           "{\"username\":\"demo_user\",\"password\":\"Demo-Only-1234\"}}")
            && exchange(s, "{\"data\":{\"key\":\"6f3a8cef-8326-46c4-92e6-16790b4f4af1\","
                           "\"passengers\":[{\"fullName\":\"Nguyễn An\"}],\"offerId\":\"O-17\"},"
                           "\"op\":\"HOLD\",\"id\":2,\"v\":1}");
    closesocket(s);
    WSACleanup();
    return ok ? 0 : 1;
}
