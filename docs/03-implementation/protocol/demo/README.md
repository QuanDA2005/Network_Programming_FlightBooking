# Run the C–Java message demo

The exercise runs on Windows, on 127.0.0.1. It uses GCC/MinGW, JDK 17, Python 3 and Jackson 2.18.2 (core, annotations and databind in the Maven cache). If the three Jackson jars are missing, use Maven to fetch com.fasterxml.jackson.core:jackson-databind:2.18.2 with its transitive dependencies first. The script prints the expected paths if it cannot find them.

From this folder in PowerShell:

```powershell
.\run.ps1 -Check
```

The check compiles both programs, chooses an available TCP port, runs the real C client, and starts additional socket cases for bad input and lost replies. To see two programs interact manually, run .\run.ps1 in one terminal and .\build\atb-client.exe in another. Restart the Java process before using the same demonstration offer again.

The C client frames two fixed sample requests and prints the reply body. It demonstrates byte I/O and UTF-8. The checker parses the returned JSON and sends the additional PAY and negative cases. The Java server validates LOGIN, HOLD and PAY. Other commands appear in the full design in the reference folder. Java uses a single demo account, one seeded offer, and memory that survives reconnects while the server is running. The failure switch drops the first approved PAY reply after storing the result in memory. The full booking service still needs persistent storage, real account handling, the remaining handlers and a C JSON parser for dynamic responses. The demo is a classroom fixture using sample credentials and simulated payment.
